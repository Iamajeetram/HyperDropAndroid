package com.xtremeagapps.hyperdrop.ui

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xtremeagapps.hyperdrop.model.*
import com.xtremeagapps.hyperdrop.util.FormatUtils
import com.xtremeagapps.hyperdrop.util.QrCodeGenerator

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    viewModel: MainViewModel,
    onConsentAccepted: () -> Unit = {}
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("hyperdrop_prefs", Context.MODE_PRIVATE) }
    var hasAcceptedLegal by remember { mutableStateOf(prefs.getBoolean("legal_accepted_v1", false)) }

    val diagnostics by viewModel.diagnostics.collectAsState()
    val peers by viewModel.discoveredPeers.collectAsState()
    val selectedFiles by viewModel.selectedFiles.collectAsState()
    val transfers by viewModel.transfers.collectAsState()
    val serverRunning by viewModel.serverRunning.collectAsState()
    val hotspotError by viewModel.hotspotError.collectAsState()

    var selectedTab by remember { mutableIntStateOf(0) }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.addSelectedUris(uris)
    }

    if (!hasAcceptedLegal) {
        FirstLaunchConsentDialog(
            onAccept = {
                prefs.edit().putBoolean("legal_accepted_v1", true).apply()
                hasAcceptedLegal = true
                onConsentAccepted()
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("HyperDrop", fontWeight = FontWeight.Bold)
                            Text(
                                "by ${BrandConfig.DEVELOPER_NAME}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            "${diagnostics.wifiBandLabel} • ${diagnostics.localIp}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.refreshDiagnostics() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh Network")
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.Send, contentDescription = null) },
                    label = { Text("Send") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.QrCode2, contentDescription = null) },
                    label = { Text("Web/QR") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.SwapVert, contentDescription = null) },
                    label = { Text("Transfers") }
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = { Icon(Icons.Default.Info, contentDescription = null) },
                    label = { Text("Support") }
                )
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            if (diagnostics.warnings.isNotEmpty() && selectedTab != 3) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF422006)),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
                ) {
                    Column(Modifier.padding(12.dp)) {
                        diagnostics.warnings.forEach { warn ->
                            Text(
                                text = "⚠️ $warn",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFFDE68A)
                            )
                        }
                    }
                }
            }

            when (selectedTab) {
                0 -> SendTab(
                    selectedFiles = selectedFiles,
                    peers = peers,
                    onPickFiles = { filePicker.launch(arrayOf("*/*")) },
                    onRemoveFile = viewModel::removeSelectedFile,
                    onClearFiles = viewModel::clearSelectedFiles,
                    onSendPeer = { peer ->
                        viewModel.sendToPeer(peer)
                        selectedTab = 2
                    },
                    onSendManualIp = { ip ->
                        viewModel.sendToManualIp(ip)
                        selectedTab = 2
                    }
                )
                1 -> ReceiveWebHotspotTab(
                    diagnostics = diagnostics,
                    serverRunning = serverRunning,
                    hotspotError = hotspotError,
                    onToggleServer = viewModel::toggleServer,
                    onToggleHotspot = viewModel::toggleHotspot
                )
                2 -> TransfersTab(transfers = transfers)
                3 -> SettingsLegalTab()
            }
        }
    }
}

@Composable
private fun SendTab(
    selectedFiles: List<SharedFileItem>,
    peers: List<DeviceInfo>,
    onPickFiles: () -> Unit,
    onRemoveFile: (String) -> Unit,
    onClearFiles: () -> Unit,
    onSendPeer: (DeviceInfo) -> Unit,
    onSendManualIp: (String) -> Unit
) {
    var manualIp by remember { mutableStateOf("") }
    val smallCount = selectedFiles.count { it.sizeBytes < SMALL_FILE_THRESHOLD_BYTES }

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(onClick = onPickFiles, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Select Files / Photos")
                }
                if (selectedFiles.isNotEmpty()) {
                    OutlinedButton(onClick = onClearFiles) {
                        Text("Clear")
                    }
                }
            }
        }

        if (selectedFiles.isNotEmpty()) {
            item {
                val totalSize = selectedFiles.sumOf { it.sizeBytes }
                val modeHint = if (smallCount >= 3) {
                    "Auto Mode: Tar-Stream Batch ($smallCount small files) + 4x Parallel Chunks"
                } else {
                    "Auto Mode: 4x Parallel Chunked Streams + Auto-Resume"
                }
                Text(
                    "${selectedFiles.size} files (${FormatUtils.formatBytes(totalSize)}) • $modeHint",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            items(selectedFiles, key = { it.id }) { file ->
                Card(Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(file.name, fontWeight = FontWeight.Medium, maxLines = 1)
                            Text(
                                FormatUtils.formatBytes(file.sizeBytes),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { onRemoveFile(file.id) }) {
                            Icon(Icons.Default.Close, contentDescription = "Remove")
                        }
                    }
                }
            }
        }

        item {
            Text(
                "Nearby Devices (Android / Windows / macOS / iOS)",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
        }

        if (peers.isEmpty()) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Text(
                        "Same Wi-Fi par koi HyperDrop device nahi mila.\nTip: iPhone/Mac/Windows bina app ke connect karne ke liye 'Web/QR' tab ka QR scan karein.",
                        modifier = Modifier.padding(14.dp),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        } else {
            items(peers, key = { it.id }) { peer ->
                Card(Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(peer.name, fontWeight = FontWeight.SemiBold)
                            Text("${peer.platform} • ${peer.ip}", style = MaterialTheme.typography.bodySmall)
                        }
                        Button(
                            enabled = selectedFiles.isNotEmpty(),
                            onClick = { onSendPeer(peer) }
                        ) {
                            Text("Send")
                        }
                    }
                }
            }
        }

        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Direct IP Send (LAN / Hotspot)", fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = manualIp,
                            onValueChange = { manualIp = it },
                            placeholder = { Text("e.g. 192.168.1.24") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            enabled = selectedFiles.isNotEmpty() && manualIp.isNotBlank(),
                            onClick = { onSendManualIp(manualIp) }
                        ) {
                            Text("Go")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReceiveWebHotspotTab(
    diagnostics: NetworkDiagnostics,
    serverRunning: Boolean,
    hotspotError: String?,
    onToggleServer: () -> Unit,
    onToggleHotspot: () -> Unit
) {
    val webQr = remember(diagnostics.serverUrl) { QrCodeGenerator.generate(diagnostics.serverUrl, 420) }
    val wifiQr = remember(diagnostics.hotspotSsid, diagnostics.hotspotPassword) {
        if (diagnostics.isHotspotActive && diagnostics.hotspotSsid.isNotBlank()) {
            QrCodeGenerator.generate("WIFI:T:WPA;S:${diagnostics.hotspotSsid};P:${diagnostics.hotspotPassword};;", 420)
        } else null
    }

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Zero-Install Mode (Windows • macOS • iOS)", fontWeight = FontWeight.Bold)
                    Text(
                        "Kisi bhi browser mein yeh URL kholein ya QR scan karein — bina app install kiye full Wi-Fi speed par files bhejein aur lein:",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        diagnostics.serverUrl,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                    if (webQr != null && serverRunning) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                bitmap = webQr.asImageBitmap(),
                                contentDescription = "Web Transfer QR",
                                modifier = Modifier
                                    .size(200.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color.White)
                                    .padding(8.dp)
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onToggleServer, modifier = Modifier.weight(1f)) {
                            Text(if (serverRunning) "Stop Server" else "Start Server")
                        }
                        OutlinedButton(onClick = onToggleHotspot, modifier = Modifier.weight(1f)) {
                            Text(if (diagnostics.isHotspotActive) "Stop Hotspot" else "Offline Hotspot")
                        }
                    }
                }
            }
        }

        if (hotspotError != null) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF450A0A))) {
                    Text(hotspotError, modifier = Modifier.padding(12.dp), color = Color(0xFFFECACA))
                }
            }
        }

        if (diagnostics.isHotspotActive && wifiQr != null) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Step 1: Scan Wi-Fi QR (iPhone / Mac / Win / Android)", fontWeight = FontWeight.Bold)
                        Text("SSID: ${diagnostics.hotspotSsid}  •  Pass: ${diagnostics.hotspotPassword}", style = MaterialTheme.typography.bodySmall)
                        Image(
                            bitmap = wifiQr.asImageBitmap(),
                            contentDescription = "Hotspot Wi-Fi QR",
                            modifier = Modifier
                                .size(190.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White)
                                .padding(8.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TransfersTab(transfers: List<TransferRecord>) {
    if (transfers.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Abhi koi active ya completed transfer nahi hai.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
        items(transfers, key = { it.id }) { t ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (t.direction == TransferDirection.SEND) "📤 ${t.title}" else "📥 ${t.title}",
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                            maxLines = 1
                        )
                        Text(
                            text = t.modeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    LinearProgressIndicator(
                        progress = { t.progress },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(99.dp))
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            "${FormatUtils.formatBytes(t.transferredBytes)} / ${FormatUtils.formatBytes(t.totalBytes)}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            when (t.status) {
                                TransferStatus.TRANSFERRING -> FormatUtils.formatSpeed(t.speedBytesPerSec)
                                TransferStatus.COMPLETED -> if (t.verifiedSha256) "✅ SHA-256 Verified" else "✅ Done"
                                TransferStatus.VERIFYING -> "Verifying SHA-256..."
                                TransferStatus.FAILED -> "❌ Failed"
                                else -> t.status.name
                            },
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    if (t.savedLocation.isNotBlank()) {
                        Text("Saved: ${t.savedLocation}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (!t.errorMessage.isNullOrBlank()) {
                        Text(t.errorMessage, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}
