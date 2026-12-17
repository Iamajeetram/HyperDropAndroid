package com.xtremeagapps.hyperdrop.ui

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.xtremeagapps.hyperdrop.engine.TurboHttpServer
import com.xtremeagapps.hyperdrop.engine.TurboTransferClient
import com.xtremeagapps.hyperdrop.model.*
import com.xtremeagapps.hyperdrop.network.LocalHotspotManager
import com.xtremeagapps.hyperdrop.network.NetworkDiagnosticsManager
import com.xtremeagapps.hyperdrop.network.NsdDiscoveryManager
import com.xtremeagapps.hyperdrop.service.TransferForegroundService
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val ctx = application.applicationContext
    private val diagnosticsManager = NetworkDiagnosticsManager(ctx)
    private val nsdManager = NsdDiscoveryManager(ctx)
    private val hotspotManager = LocalHotspotManager(ctx)

    private val _diagnostics = MutableStateFlow(NetworkDiagnostics())
    val diagnostics: StateFlow<NetworkDiagnostics> = _diagnostics.asStateFlow()

    val discoveredPeers: StateFlow<List<DeviceInfo>> = nsdManager.peers

    private val _selectedFiles = MutableStateFlow<List<SharedFileItem>>(emptyList())
    val selectedFiles: StateFlow<List<SharedFileItem>> = _selectedFiles.asStateFlow()

    private val _transfers = MutableStateFlow<List<TransferRecord>>(emptyList())
    val transfers: StateFlow<List<TransferRecord>> = _transfers.asStateFlow()

    private val _serverRunning = MutableStateFlow(false)
    val serverRunning: StateFlow<Boolean> = _serverRunning.asStateFlow()

    private val _hotspotError = MutableStateFlow<String?>(null)
    val hotspotError: StateFlow<String?> = _hotspotError.asStateFlow()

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

    fun startServerAndDiscovery() {
        refreshDiagnostics()
        httpServer.start(HYPERDROP_PORT)
        _serverRunning.value = httpServer.isRunning
        nsdManager.updateLocalIp(_diagnostics.value.localIp)
        nsdManager.startAdvertising(HYPERDROP_PORT)
        nsdManager.startDiscovery()
        TransferForegroundService.start(ctx, "Ready at ${_diagnostics.value.serverUrl}")
    }

    fun toggleServer() {
        if (_serverRunning.value) {
            httpServer.stop()
            nsdManager.stopAll()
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
        viewModelScope.launch {
            transferClient.sendFiles(peer, files)
        }
    }

    fun sendToManualIp(ip: String) {
        val cleanIp = ip.trim()
        if (cleanIp.isBlank()) return
        sendToPeer(
            DeviceInfo(
                id = "manual_$cleanIp",
                name = cleanIp,
                platform = "Direct IP",
                ip = cleanIp,
                port = HYPERDROP_PORT
            )
        )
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
        hotspotManager.stopHotspot()
        transferClient.close()
        TransferForegroundService.stop(ctx)
        super.onCleared()
    }
}
