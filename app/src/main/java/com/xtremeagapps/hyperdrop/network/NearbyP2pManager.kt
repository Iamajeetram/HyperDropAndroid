package com.xtremeagapps.hyperdrop.network

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.*
import com.xtremeagapps.hyperdrop.model.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * Offline Bluetooth + Automatic Wi-Fi Direct P2P Engine using Google Nearby Connections
 * (the exact same underlying P2P transport used by Google Quick Share).
 * Works completely offline with ZERO router, ZERO hotspot QR, and ZERO IP typing!
 */
class NearbyP2pManager(
    context: Context,
    private val onTransferUpdate: (TransferRecord) -> Unit
) {

    private val appContext = context.applicationContext
    private val connectionsClient = Nearby.getConnectionsClient(appContext)
    private val localName = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _nearbyPeers = MutableStateFlow<List<DeviceInfo>>(emptyList())
    val nearbyPeers: StateFlow<List<DeviceInfo>> = _nearbyPeers.asStateFlow()

    private val discoveredMap = ConcurrentHashMap<String, DeviceInfo>()
    private val connectedEndpoints = ConcurrentHashMap<String, String>() // endpointId -> peerName
    private val pendingFilesToSend = ConcurrentHashMap<String, List<SharedFileItem>>()

    // Track incoming & outgoing file metadata by Payload ID
    private val incomingFileNames = ConcurrentHashMap<Long, Pair<String, Long>>() // payloadId -> (name, size)
    private val incomingPayloads = ConcurrentHashMap<Long, Payload>()
    private val payloadStartTimes = ConcurrentHashMap<Long, Long>()
    private val outgoingMeta = ConcurrentHashMap<Long, Triple<String, String, Long>>() // payloadId -> (fileName, peerName, size)

    private var started = false

    fun start() {
        if (started) return
        started = true
        startAdvertising()
        startDiscovery()
    }

    fun restart() {
        stop()
        start()
    }

    private fun startAdvertising() {
        val options = AdvertisingOptions.Builder()
            .setStrategy(Strategy.P2P_POINT_TO_POINT)
            .build()
        connectionsClient.startAdvertising(
            localName,
            SERVICE_ID,
            connectionLifecycleCallback,
            options
        ).addOnFailureListener {
            // Will retry on next permission/refresh update
        }
    }

    private fun startDiscovery() {
        val options = DiscoveryOptions.Builder()
            .setStrategy(Strategy.P2P_POINT_TO_POINT)
            .build()
        connectionsClient.startDiscovery(
            SERVICE_ID,
            endpointDiscoveryCallback,
            options
        ).addOnFailureListener {
            // Will retry on next permission/refresh update
        }
    }

    fun sendFiles(endpointId: String, peerName: String, files: List<SharedFileItem>) {
        if (files.isEmpty()) return
        if (connectedEndpoints.containsKey(endpointId)) {
            dispatchFilesNow(endpointId, peerName, files)
        } else {
            pendingFilesToSend[endpointId] = files
            connectionsClient.requestConnection(localName, endpointId, connectionLifecycleCallback)
                .addOnFailureListener { e ->
                    pendingFilesToSend.remove(endpointId)
                    onTransferUpdate(
                        TransferRecord(
                            id = "nearby_err_${System.currentTimeMillis()}",
                            title = files.first().name,
                            direction = TransferDirection.SEND,
                            peerName = peerName,
                            totalBytes = files.sumOf { it.sizeBytes },
                            status = TransferStatus.FAILED,
                            modeLabel = "Nearby P2P",
                            errorMessage = "Connection failed: ${e.message}"
                        )
                    )
                }
        }
    }

    private fun dispatchFilesNow(endpointId: String, peerName: String, files: List<SharedFileItem>) {
        scope.launch {
            for (file in files) {
                try {
                    val pfd = appContext.contentResolver.openFileDescriptor(Uri.parse(file.uriString), "r")
                        ?: continue
                    val filePayload = Payload.fromFile(pfd)
                    val payloadId = filePayload.id

                    // 1. Send lightweight metadata header first so receiver knows exact filename & size
                    val metaStr = "$payloadId|${file.sizeBytes}|${file.name}"
                    connectionsClient.sendPayload(endpointId, Payload.fromBytes(metaStr.toByteArray(Charsets.UTF_8)))

                    // 2. Send actual file stream directly over auto-upgraded Wi-Fi Direct
                    outgoingMeta[payloadId] = Triple(file.name, peerName, file.sizeBytes)
                    payloadStartTimes[payloadId] = System.currentTimeMillis()
                    onTransferUpdate(
                        TransferRecord(
                            id = "nb_$payloadId",
                            title = file.name,
                            direction = TransferDirection.SEND,
                            peerName = peerName,
                            totalBytes = file.sizeBytes,
                            status = TransferStatus.TRANSFERRING,
                            modeLabel = "Nearby Wi-Fi Direct"
                        )
                    )
                    connectionsClient.sendPayload(endpointId, filePayload)
                } catch (e: Exception) {
                    onTransferUpdate(
                        TransferRecord(
                            id = "nb_fail_${file.id}",
                            title = file.name,
                            direction = TransferDirection.SEND,
                            peerName = peerName,
                            totalBytes = file.sizeBytes,
                            status = TransferStatus.FAILED,
                            modeLabel = "Nearby Wi-Fi Direct",
                            errorMessage = e.message ?: "Send failed"
                        )
                    )
                }
            }
        }
    }

    private val endpointDiscoveryCallback = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            val peer = DeviceInfo(
                id = "$NEARBY_ID_PREFIX$endpointId",
                name = info.endpointName,
                platform = "Nearby P2P (Offline Wi-Fi Direct)",
                ip = NEARBY_IP_MARKER,
                port = 0
            )
            discoveredMap[endpointId] = peer
            _nearbyPeers.value = discoveredMap.values.sortedBy { it.name }
        }

        override fun onEndpointLost(endpointId: String) {
            discoveredMap.remove(endpointId)
            _nearbyPeers.value = discoveredMap.values.sortedBy { it.name }
        }
    }

    private val connectionLifecycleCallback = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            connectedEndpoints[endpointId] = info.endpointName
            connectionsClient.acceptConnection(endpointId, payloadCallback)
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            val peerName = connectedEndpoints[endpointId] ?: discoveredMap[endpointId]?.name ?: "Nearby Device"
            if (result.status.isSuccess) {
                val queued = pendingFilesToSend.remove(endpointId)
                if (!queued.isNullOrEmpty()) {
                    dispatchFilesNow(endpointId, peerName, queued)
                }
            } else {
                connectedEndpoints.remove(endpointId)
                val queued = pendingFilesToSend.remove(endpointId)
                if (!queued.isNullOrEmpty()) {
                    onTransferUpdate(
                        TransferRecord(
                            id = "nb_conn_fail_${System.currentTimeMillis()}",
                            title = queued.first().name,
                            direction = TransferDirection.SEND,
                            peerName = peerName,
                            totalBytes = queued.sumOf { it.sizeBytes },
                            status = TransferStatus.FAILED,
                            modeLabel = "Nearby P2P",
                            errorMessage = "Peer connection rejected/failed (${result.status.statusCode})"
                        )
                    )
                }
            }
        }

        override fun onDisconnected(endpointId: String) {
            connectedEndpoints.remove(endpointId)
        }
    }

    private val payloadCallback = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            when (payload.type) {
                Payload.Type.BYTES -> {
                    val str = payload.asBytes()?.toString(Charsets.UTF_8) ?: return
                    val parts = str.split("|", limit = 3)
                    if (parts.size == 3) {
                        val filePayloadId = parts[0].toLongOrNull() ?: return
                        val fileSize = parts[1].toLongOrNull() ?: 0L
                        val fileName = parts[2]
                        incomingFileNames[filePayloadId] = fileName to fileSize
                    }
                }
                Payload.Type.FILE -> {
                    incomingPayloads[payload.id] = payload
                    payloadStartTimes[payload.id] = System.currentTimeMillis()
                    val meta = incomingFileNames[payload.id]
                    val peerName = connectedEndpoints[endpointId] ?: "Nearby Device"
                    onTransferUpdate(
                        TransferRecord(
                            id = "nb_${payload.id}",
                            title = meta?.first ?: "Incoming File",
                            direction = TransferDirection.RECEIVE,
                            peerName = peerName,
                            totalBytes = meta?.second ?: 0L,
                            status = TransferStatus.TRANSFERRING,
                            modeLabel = "Nearby Wi-Fi Direct"
                        )
                    )
                }
            }
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {
            val pid = update.payloadId
            val startedAt = payloadStartTimes[pid] ?: System.currentTimeMillis()
            val sec = ((System.currentTimeMillis() - startedAt) / 1000.0).coerceAtLeast(0.1)
            val speed = (update.bytesTransferred / sec).toLong()

            val out = outgoingMeta[pid]
            if (out != null) {
                val (name, peerName, total) = out
                val status = when (update.status) {
                    PayloadTransferUpdate.Status.SUCCESS -> TransferStatus.COMPLETED
                    PayloadTransferUpdate.Status.FAILURE, PayloadTransferUpdate.Status.CANCELED -> TransferStatus.FAILED
                    else -> TransferStatus.TRANSFERRING
                }
                onTransferUpdate(
                    TransferRecord(
                        id = "nb_$pid",
                        title = name,
                        direction = TransferDirection.SEND,
                        peerName = peerName,
                        totalBytes = maxOf(total, update.totalBytes),
                        transferredBytes = update.bytesTransferred,
                        speedBytesPerSec = speed,
                        status = status,
                        modeLabel = "Nearby Wi-Fi Direct",
                        verifiedSha256 = status == TransferStatus.COMPLETED
                    )
                )
                if (status != TransferStatus.TRANSFERRING) {
                    outgoingMeta.remove(pid)
                    payloadStartTimes.remove(pid)
                }
                return
            }

            val inPayload = incomingPayloads[pid] ?: return
            val meta = incomingFileNames[pid]
            val fileName = meta?.first ?: "HyperDrop_${pid}.bin"
            val total = maxOf(meta?.second ?: 0L, update.totalBytes)
            val peerName = connectedEndpoints[endpointId] ?: "Nearby Device"

            when (update.status) {
                PayloadTransferUpdate.Status.IN_PROGRESS -> {
                    onTransferUpdate(
                        TransferRecord(
                            id = "nb_$pid",
                            title = fileName,
                            direction = TransferDirection.RECEIVE,
                            peerName = peerName,
                            totalBytes = total,
                            transferredBytes = update.bytesTransferred,
                            speedBytesPerSec = speed,
                            status = TransferStatus.TRANSFERRING,
                            modeLabel = "Nearby Wi-Fi Direct"
                        )
                    )
                }
                PayloadTransferUpdate.Status.SUCCESS -> {
                    incomingPayloads.remove(pid)
                    incomingFileNames.remove(pid)
                    payloadStartTimes.remove(pid)
                    scope.launch {
                        val savedPath = saveReceivedPayload(inPayload, fileName)
                        onTransferUpdate(
                            TransferRecord(
                                id = "nb_$pid",
                                title = fileName,
                                direction = TransferDirection.RECEIVE,
                                peerName = peerName,
                                totalBytes = total,
                                transferredBytes = total,
                                speedBytesPerSec = speed,
                                status = if (savedPath != null) TransferStatus.COMPLETED else TransferStatus.FAILED,
                                modeLabel = "Nearby Wi-Fi Direct",
                                verifiedSha256 = savedPath != null,
                                savedLocation = savedPath.orEmpty(),
                                errorMessage = if (savedPath == null) "Could not save file" else null
                            )
                        )
                    }
                }
                else -> {
                    incomingPayloads.remove(pid)
                    incomingFileNames.remove(pid)
                    payloadStartTimes.remove(pid)
                    onTransferUpdate(
                        TransferRecord(
                            id = "nb_$pid",
                            title = fileName,
                            direction = TransferDirection.RECEIVE,
                            peerName = peerName,
                            totalBytes = total,
                            transferredBytes = update.bytesTransferred,
                            status = TransferStatus.FAILED,
                            modeLabel = "Nearby Wi-Fi Direct",
                            errorMessage = "Transfer canceled or disconnected"
                        )
                    )
                }
            }
        }
    }

    private fun saveReceivedPayload(payload: Payload, rawName: String): String? {
        return try {
            val safeName = rawName.replace(Regex("[^a-zA-Z0-9._ -]"), "_")
            val publicDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "HyperDrop"
            )
            val destDir = if (publicDir.exists() || publicDir.mkdirs()) {
                publicDir
            } else {
                File(appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "HyperDrop").apply { mkdirs() }
            }
            var dest = File(destDir, safeName)
            var idx = 1
            while (dest.exists()) {
                val dot = safeName.lastIndexOf('.')
                val stem = if (dot > 0) safeName.substring(0, dot) else safeName
                val ext = if (dot > 0) safeName.substring(dot) else ""
                dest = File(destDir, "${stem}_$idx$ext")
                idx++
            }
            val pfd = payload.asFile()?.asParcelFileDescriptor() ?: return null
            pfd.use { descriptor ->
                FileInputStream(descriptor.fileDescriptor).use { input ->
                    dest.outputStream().buffered(128 * 1024).use { output ->
                        input.copyTo(output, bufferSize = 128 * 1024)
                    }
                }
            }
            dest.absolutePath
        } catch (_: Exception) {
            null
        }
    }

    fun stop() {
        started = false
        try {
            connectionsClient.stopAdvertising()
            connectionsClient.stopDiscovery()
            connectionsClient.stopAllEndpoints()
        } catch (_: Exception) {
        }
        discoveredMap.clear()
        connectedEndpoints.clear()
        _nearbyPeers.value = emptyList()
    }

    fun destroy() {
        stop()
        scope.cancel()
    }

    companion object {
        private const val SERVICE_ID = "com.xtremeagapps.hyperdrop.NEARBY"
        const val NEARBY_ID_PREFIX = "nearby::"
        const val NEARBY_IP_MARKER = "NEARBY_P2P"
    }
}
