package com.xtremeagapps.hyperdrop.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.xtremeagapps.hyperdrop.engine.TurboHttpServer
import com.xtremeagapps.hyperdrop.engine.TurboTransferClient
import com.xtremeagapps.hyperdrop.model.*
import com.xtremeagapps.hyperdrop.network.LocalHotspotManager
import com.xtremeagapps.hyperdrop.network.NearbyP2pManager
import com.xtremeagapps.hyperdrop.network.NetworkDiagnosticsManager
import com.xtremeagapps.hyperdrop.network.NsdDiscoveryManager
import com.xtremeagapps.hyperdrop.service.TransferForegroundService
import com.xtremeagapps.hyperdrop.util.AppUpdateManager
import com.xtremeagapps.hyperdrop.util.UpdateUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.util.UUID

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val ctx = application.applicationContext
    private val diagnosticsManager = NetworkDiagnosticsManager(ctx)
    private val nsdManager = NsdDiscoveryManager(ctx)
    private val hotspotManager = LocalHotspotManager(ctx)
    private val nearbyManager = NearbyP2pManager(ctx) { upsertTransfer(it) }

    private val _diagnostics = MutableStateFlow(NetworkDiagnostics())
    val diagnostics: StateFlow<NetworkDiagnostics> = _diagnostics.asStateFlow()

    /** Unified peer list: Offline Nearby P2P (Bluetooth+Wi-Fi Direct) + Same-Wi-Fi LAN peers */
    val discoveredPeers: StateFlow<List<DeviceInfo>> = combine(
        nearbyManager.nearbyPeers,
        nsdManager.peers
    ) { nearby, lan ->
        nearby + lan
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _selectedFiles = MutableStateFlow<List<SharedFileItem>>(emptyList())
    val selectedFiles: StateFlow<List<SharedFileItem>> = _selectedFiles.asStateFlow()

    private val _transfers = MutableStateFlow<List<TransferRecord>>(emptyList())
    val transfers: StateFlow<List<TransferRecord>> = _transfers.asStateFlow()

    private val _serverRunning = MutableStateFlow(false)
    val serverRunning: StateFlow<Boolean> = _serverRunning.asStateFlow()

    private val _hotspotError = MutableStateFlow<String?>(null)
    val hotspotError: StateFlow<String?> = _hotspotError.asStateFlow()

    private val _updateState = MutableStateFlow<UpdateUiState>(UpdateUiState.Hidden)
    val updateState: StateFlow<UpdateUiState> = _updateState.asStateFlow()

    fun checkForUpdates() {
        _updateState.value = UpdateUiState.Checking
        viewModelScope.launch {
            val res = AppUpdateManager.checkLatestRelease()
            _updateState.value = res.fold(
                onSuccess = { UpdateUiState.Result(it) },
                onFailure = {
                    UpdateUiState.Error(
                        message = it.message ?: "Internet connection check karein.",
                        fallbackUrl = AppUpdateManager.ACTIONS_WEB_URL
                    )
                }
            )
        }
    }

    fun downloadAndInstallUpdate(version: String, apkUrl: String) {
        _updateState.value = UpdateUiState.Downloading(version = version, progress = 0f)
        viewModelScope.launch {
            val res = AppUpdateManager.downloadAndInstallApk(ctx, apkUrl) { prog ->
                _updateState.value = UpdateUiState.Downloading(version = version, progress = prog)
            }
            _updateState.value = res.fold(
                onSuccess = { UpdateUiState.Hidden },
                onFailure = {
                    UpdateUiState.Error(
                        message = "Download failed: ${it.message}",
                        fallbackUrl = AppUpdateManager.RELEASES_WEB_URL
                    )
                }
            )
        }
    }

    fun dismissUpdateDialog() {
        _updateState.value = UpdateUiState.Hidden
    }

    private var hotspotCreds: LocalHotspotManager.HotspotCredentials? = null

    private val httpServer = TurboHttpServer(
        appContext = ctx,
        getSharedFiles = { _selectedFiles.value },
        getLocalIp = { _diagnostics.value.localIp },
        is5Ghz = { _diagnostics.value.is5Ghz },
        onTransferUpdate = { upsertTransfer(it) }
    )

    private val transferClient = TurboTransferClient(
        context = ctx,
        onTransferUpdate = { upsertTransfer(it) }
    )

    init {
        startServerAndDiscovery()
        viewModelScope.launch {
            while (true) {
                refreshDiagnostics()
                delay(2500)
            }
        }
    }

    fun onPermissionsUpdated() {
        refreshDiagnostics()
        nearbyManager.restart()
    }

    fun startServerAndDiscovery() {
        refreshDiagnostics()
        httpServer.start(HYPERDROP_PORT)
        _serverRunning.value = httpServer.isRunning
        nsdManager.updateLocalIp(_diagnostics.value.localIp)
        nsdManager.startAdvertising(HYPERDROP_PORT)
        nsdManager.startDiscovery()
        nearbyManager.start()
        TransferForegroundService.start(ctx, "HyperDrop Nearby & LAN Ready")
    }

    fun toggleServer() {
        if (_serverRunning.value) {
            httpServer.stop()
            nsdManager.stopAll()
            nearbyManager.stop()
            _serverRunning.value = false
            TransferForegroundService.stop(ctx)
        } else {
            startServerAndDiscovery()
        }
    }

    fun ensureOfflineHotspotStarted() {
        if (!_serverRunning.value) startServerAndDiscovery()
        if (!hotspotManager.isActive) {
            toggleHotspot()
        }
    }

    fun toggleHotspot() {
        _hotspotError.value = null
        if (hotspotManager.isActive) {
            hotspotManager.stopHotspot()
            hotspotCreds = null
            refreshDiagnostics()
        } else {
            hotspotManager.startHotspot(
                onStarted = { creds ->
                    hotspotCreds = creds
                    if (!_serverRunning.value) startServerAndDiscovery()
                    viewModelScope.launch {
                        delay(900)
                        refreshDiagnostics()
                    }
                },
                onError = { err ->
                    _hotspotError.value = err
                    refreshDiagnostics()
                }
            )
        }
    }

    fun refreshDiagnostics() {
        val creds = hotspotCreds
        val diag = diagnosticsManager.inspect(
            isHotspotActive = hotspotManager.isActive,
            hotspotSsid = creds?.ssid.orEmpty(),
            hotspotPassword = creds?.password.orEmpty()
        )
        _diagnostics.value = diag
        nsdManager.updateLocalIp(diag.localIp)
    }

    fun addSelectedUris(uris: List<Uri>) {
        val items = uris.mapNotNull { uri -> queryFileMeta(uri) }
        _selectedFiles.update { current ->
            val existingUris = current.map { it.uriString }.toSet()
            current + items.filterNot { it.uriString in existingUris }
        }
    }

    fun removeSelectedFile(id: String) {
        _selectedFiles.update { it.filterNot { f -> f.id == id } }
    }

    fun clearSelectedFiles() {
        _selectedFiles.value = emptyList()
    }

    fun sendToPeer(peer: DeviceInfo) {
        val files = _selectedFiles.value
        if (files.isEmpty()) return

        if (peer.ip == NearbyP2pManager.NEARBY_IP_MARKER && peer.id.startsWith(NearbyP2pManager.NEARBY_ID_PREFIX)) {
            val endpointId = peer.id.removePrefix(NearbyP2pManager.NEARBY_ID_PREFIX)
            nearbyManager.sendFiles(endpointId, peer.name, files)
            return
        }

        viewModelScope.launch {
            transferClient.sendFiles(peer, files)
        }
    }

    /**
     * Safely parses raw IP, IP:port, or http://IP:port/ — fixes double-port (:53317:53317) errors!
     */
    fun sendToManualIp(rawInput: String) {
        val cleaned = rawInput.trim()
            .removePrefix("http://")
            .removePrefix("https://")
            .substringBefore("/")
            .trim()
        if (cleaned.isBlank()) return

        val host = cleaned.substringBefore(":").trim()
        val port = cleaned.substringAfter(":", "").toIntOrNull() ?: HYPERDROP_PORT
        if (host.isBlank()) return

        sendToPeer(
            DeviceInfo(
                id = "manual_$host",
                name = host,
                platform = "Direct LAN IP",
                ip = host,
                port = port
            )
        )
    }

    /**
     * Opens Android's built-in Quick Share / Nearby Share sheet for receivers without HyperDrop installed.
     */
    fun shareViaSystemQuickShare() {
        val uris = ArrayList(_selectedFiles.value.map { Uri.parse(it.uriString) })
        if (uris.isEmpty()) return

        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = "*/*"
                putExtra(Intent.EXTRA_STREAM, uris.first())
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        val chooser = Intent.createChooser(intent, "Send via Quick Share / Nearby").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(chooser)
    }

    private fun upsertTransfer(record: TransferRecord) {
        _transfers.update { list ->
            val idx = list.indexOfFirst { it.id == record.id }
            if (idx >= 0) {
                list.toMutableList().apply { set(idx, record) }
            } else {
                listOf(record) + list
            }
        }
    }

    private fun queryFileMeta(uri: Uri): SharedFileItem? {
        var name = "file_${System.currentTimeMillis()}"
        var size = 0L
        ctx.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) name = cursor.getString(nameIdx) ?: name
                if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
            }
        }
        val mime = ctx.contentResolver.getType(uri) ?: "application/octet-stream"
        return SharedFileItem(
            id = UUID.randomUUID().toString().take(8),
            uriString = uri.toString(),
            name = name,
            sizeBytes = size,
            mimeType = mime
        )
    }

    override fun onCleared() {
        httpServer.stop()
        nsdManager.stopAll()
        nearbyManager.destroy()
        hotspotManager.stopHotspot()
        transferClient.close()
        TransferForegroundService.stop(ctx)
        super.onCleared()
    }
}
