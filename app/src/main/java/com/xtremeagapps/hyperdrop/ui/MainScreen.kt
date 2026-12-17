package com.xtremeagapps.hyperdrop.ui

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xtremeagapps.hyperdrop.model.*
import com.xtremeagapps.hyperdrop.ui.theme.*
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

    val activeTransfer = transfers.firstOrNull { it.status == TransferStatus.TRANSFERRING }

    Scaffold(
        containerColor = SurfaceCanvas,
        topBar = {
            Surface(color = SurfaceCanvas) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                Brush.linearGradient(listOf(BrandCyan, BrandPrimary, BrandSecondary))
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.Bolt,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                "HyperDrop",
                                fontSize = 20.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = TextPrimary
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "by ${BrandConfig.DEVELOPER_NAME}",
                                fontSize = 11.sp,
                                color = TextMuted,
                                modifier = Modifier.padding(bottom = 2.dp)
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (diagnostics.localIp != "0.0.0.0") SuccessGreen else Color(0xFFF59E0B))
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "${diagnostics.wifiBandLabel}  •  ${diagnostics.localIp}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = BrandPrimary
                            )
                        }
                    }
                    FilledTonalIconButton(
                        onClick = { viewModel.refreshDiagnostics() },
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = CardSurface,
                            contentColor = TextPrimary
                        )
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh Network")
                    }
                }
            }
        },
        bottomBar = {
            NavigationBar(
                containerColor = CardSurface,
                tonalElevation = 0.dp,
                modifier = Modifier.border(width = 1.dp, color = CardBorder)
            ) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.WifiTethering, contentDescription = null) },
                    label = { Text("Send", fontWeight = if (selectedTab == 0) FontWeight.Bold else FontWeight.Medium) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = BrandPrimary,
                        selectedTextColor = BrandPrimary,
                        indicatorColor = Color(0xFFDBEAFE)
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.QrCode2, contentDescription = null) },
                    label = { Text("Web/QR", fontWeight = if (selectedTab == 1) FontWeight.Bold else FontWeight.Medium) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = BrandPrimary,
                        selectedTextColor = BrandPrimary,
                        indicatorColor = Color(0xFFDBEAFE)
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = {
                        BadgedBox(
                            badge = {
                                if (transfers.isNotEmpty()) {
                                    Badge(containerColor = BrandPrimary, contentColor = Color.White) {
                                        Text("${transfers.size}")
                                    }
                                }
                            }
                        ) {
                            Icon(Icons.Default.SwapVert, contentDescription = null)
                        }
                    },
                    label = { Text("Transfers", fontWeight = if (selectedTab == 2) FontWeight.Bold else FontWeight.Medium) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = BrandPrimary,
                        selectedTextColor = BrandPrimary,
                        indicatorColor = Color(0xFFDBEAFE)
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = { Icon(Icons.Default.Info, contentDescription = null) },
                    label = { Text("Support", fontWeight = if (selectedTab == 3) FontWeight.Bold else FontWeight.Medium) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = BrandPrimary,
                        selectedTextColor = BrandPrimary,
                        indicatorColor = Color(0xFFDBEAFE)
                    )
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
            // Compact Live Transfer Floating Speed Bar (visible on any tab while sharing!)
            if (activeTransfer != null && selectedTab != 2) {
                LiveMiniSpeedBanner(
                    transfer = activeTransfer,
                    onClick = { selectedTab = 2 }
                )
                Spacer(Modifier.height(10.dp))
            }

            // Soft Light-Theme Network Warning Banner
            if (diagnostics.warnings.isNotEmpty() && selectedTab != 3) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = WarningAmberBg,
                    border = BorderStroke(1.dp, Color(0xFFFDE68A)),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        diagnostics.warnings.forEach { warn ->
                            Text(
                                text = "⚠️ $warn",
                                fontSize = 12.sp,
                                color = WarningAmberText,
                                fontWeight = FontWeight.Medium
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

/**
 * Animated Premium Radio-Wave Radar Search Visual (Light Theme).
 * Displays expanding concentric ripples + smooth radar sweep + glowing central device hub.
 */
@Composable
private fun RadioWaveRadarCard(
    peersCount: Int,
    selectedFilesCount: Int,
    onPickFiles: () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "radar_wave")

    val pulse1 by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse1"
    )
    val pulse2 by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2400, delayMillis = 800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse2"
    )
    val pulse3 by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2400, delayMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse3"
    )
    val sweepAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(3600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "sweep"
    )

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = CardSurface,
        border = BorderStroke(1.dp, CardBorder),
        shadowElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.size(204.dp)) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val maxRadius = size.minDimension / 2f

                    // Static faint reference rings
                    listOf(0.38f, 0.68f, 0.96f).forEach { factor ->
                        drawCircle(
                            color = BrandPrimary.copy(alpha = 0.10f),
                            radius = maxRadius * factor,
                            center = center,
                            style = Stroke(width = 1.2.dp.toPx())
                        )
                    }

                    // Smooth rotating radar sweep beam
                    rotate(degrees = sweepAngle, pivot = center) {
                        drawArc(
                            brush = Brush.sweepGradient(
                                0.0f to Color.Transparent,
                                0.72f to Color.Transparent,
                                0.92f to BrandCyan.copy(alpha = 0.16f),
                                1.0f to BrandPrimary.copy(alpha = 0.34f),
                                center = center
                            ),
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = true,
                            topLeft = Offset(center.x - maxRadius * 0.96f, center.y - maxRadius * 0.96f),
                            size = Size(maxRadius * 1.92f, maxRadius * 1.92f)
                        )
                    }

                    // 3 expanding concentric radio waves
                    listOf(pulse1, pulse2, pulse3).forEach { p ->
                        val radius = maxRadius * (0.22f + 0.76f * p)
                        val alpha = (1f - p).coerceIn(0f, 1f) * 0.55f
                        drawCircle(
                            color = BrandPrimary.copy(alpha = alpha * 0.25f),
                            radius = radius,
                            center = center
                        )
                        drawCircle(
                            color = BrandPrimary.copy(alpha = alpha),
                            radius = radius,
                            center = center,
                            style = Stroke(width = 2.dp.toPx())
                        )
                    }
                }

                // Glowing Center Device Hub
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .shadow(10.dp, CircleShape, ambientColor = BrandPrimary, spotColor = BrandPrimary)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(BrandCyan, BrandPrimary, BrandSecondary)))
                        .clickable { onPickFiles() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.WifiTethering,
                        contentDescription = "Radar",
                        tint = Color.White,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }

            Text(
                text = if (peersCount > 0) "$peersCount Nearby Device Found" else "Scanning Nearby Devices...",
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                color = TextPrimary
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Android • Windows • macOS • iOS on Local Wi-Fi",
                fontSize = 12.sp,
                color = TextMuted
            )
            Spacer(Modifier.height(14.dp))

            // Premium Gradient CTA Button
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Brush.horizontalGradient(listOf(BrandPrimary, BrandSecondary)))
                    .clickable { onPickFiles() },
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Add, contentDescription = null, tint = Color.White)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (selectedFilesCount > 0) "Add More Files ($selectedFilesCount Selected)" else "Select Files / Photos to Share",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveMiniSpeedBanner(
    transfer: TransferRecord,
    onClick: () -> Unit
) {
    val animatedProgress by animateFloatAsState(
        targetValue = transfer.progress,
        animationSpec = tween(250, easing = FastOutSlowInEasing),
        label = "mini_prog"
    )

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = CardSurface,
        border = BorderStroke(1.dp, Color(0xFFBFDBFE)),
        shadowElevation = 3.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Bolt, contentDescription = null, tint = BrandPrimary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = transfer.title,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = FormatUtils.formatSpeed(transfer.speedBytesPerSec),
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 13.sp,
                    color = BrandPrimary
                )
            }
            PremiumGradientProgressBar(progress = animatedProgress, heightDp = 7)
        }
    }
}

@Composable
private fun PremiumGradientProgressBar(
    progress: Float,
    heightDp: Int = 10,
    isCompleted: Boolean = false
) {
    val clamped = progress.coerceIn(0f, 1f)
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(heightDp.dp)
    ) {
        val radius = CornerRadius(size.height / 2f, size.height / 2f)
        // Soft track
        drawRoundRect(
            color = Color(0xFFE2E8F0),
            cornerRadius = radius
        )
        // Glowing gradient fill
        if (clamped > 0.005f) {
            val fillWidth = (size.width * clamped).coerceAtLeast(size.height)
            val brush = if (isCompleted) {
                Brush.horizontalGradient(listOf(Color(0xFF10B981), Color(0xFF059669)))
            } else {
                Brush.horizontalGradient(listOf(BrandCyan, BrandPrimary, BrandSecondary))
            }
            drawRoundRect(
                brush = brush,
                size = Size(fillWidth, size.height),
                cornerRadius = radius
            )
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
        contentPadding = PaddingValues(bottom = 16.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            RadioWaveRadarCard(
                peersCount = peers.size,
                selectedFilesCount = selectedFiles.size,
                onPickFiles = onPickFiles
            )
        }

        if (selectedFiles.isNotEmpty()) {
            item {
                val totalSize = selectedFiles.sumOf { it.sizeBytes }
                val modeHint = if (smallCount >= 3) {
                    "Tar-Stream Batch ($smallCount small) + 4x Parallel"
                } else {
                    "4x Parallel Chunked + Auto-Resume"
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "${selectedFiles.size} Selected (${FormatUtils.formatBytes(totalSize)})",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            color = TextPrimary
                        )
                        Text(modeHint, fontSize = 11.sp, color = BrandPrimary, fontWeight = FontWeight.Medium)
                    }
                    TextButton(onClick = onClearFiles) {
                        Text("Clear All", color = Color(0xFFDC2626))
                    }
                }
            }
            items(selectedFiles, key = { it.id }) { file ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = CardSurface,
                    border = BorderStroke(1.dp, CardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFFEFF6FF)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.UploadFile, contentDescription = null, tint = BrandPrimary, modifier = Modifier.size(20.dp))
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(file.name, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(FormatUtils.formatBytes(file.sizeBytes), fontSize = 11.sp, color = TextMuted)
                        }
                        IconButton(onClick = { onRemoveFile(file.id) }) {
                            Icon(Icons.Default.Close, contentDescription = "Remove", tint = TextMuted, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }

        if (peers.isNotEmpty()) {
            item {
                Text(
                    "Detected Nearby Devices",
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    color = TextPrimary
                )
            }
            items(peers, key = { it.id }) { peer ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = CardSurface,
                    border = BorderStroke(1.dp, Color(0xFFBFDBFE)),
                    shadowElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFDBEAFE)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Devices, contentDescription = null, tint = BrandPrimary)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(peer.name, fontWeight = FontWeight.Bold, color = TextPrimary)
                            Text("${peer.platform} • ${peer.ip}", fontSize = 12.sp, color = TextMuted)
                        }
                        Button(
                            enabled = selectedFiles.isNotEmpty(),
                            onClick = { onSendPeer(peer) },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Send")
                        }
                    }
                }
            }
        } else {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xFFEFF6FF),
                    border = BorderStroke(1.dp, Color(0xFFBFDBFE)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.QrCode2, contentDescription = null, tint = BrandPrimary)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "iPhone, Mac ya Windows par bina app install kiye file bhejne ke liye 'Web/QR' tab kholein.",
                            fontSize = 12.sp,
                            color = Color(0xFF1E3A8A)
                        )
                    }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = CardSurface,
                border = BorderStroke(1.dp, CardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Direct IP Send (LAN / Hotspot)", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextPrimary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = manualIp,
                            onValueChange = { manualIp = it },
                            placeholder = { Text("e.g. 192.168.1.24", color = TextMuted) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            enabled = selectedFiles.isNotEmpty() && manualIp.isNotBlank(),
                            onClick = { onSendManualIp(manualIp) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.height(52.dp)
                        ) {
                            Text("Send")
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
        contentPadding = PaddingValues(bottom = 16.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = CardSurface,
                border = BorderStroke(1.dp, CardBorder),
                shadowElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Zero-Install Web Transfer", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = TextPrimary, modifier = Modifier.weight(1f))
                        Surface(
                            shape = RoundedCornerShape(99.dp),
                            color = if (serverRunning) Color(0xFFD1FAE5) else Color(0xFFF1F5F9)
                        ) {
                            Text(
                                if (serverRunning) "ONLINE" else "OFFLINE",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (serverRunning) Color(0xFF047857) else TextMuted,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Text(
                        "Windows, macOS ya iPhone browser mein yeh URL kholein ya QR scan karein — bina app install kiye full Wi-Fi speed par files share karein.",
                        fontSize = 12.sp,
                        color = TextMuted
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFFEFF6FF),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            diagnostics.serverUrl,
                            fontSize = 16.sp,
                            color = BrandPrimary,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                    if (webQr != null && serverRunning) {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = Color.White,
                                border = BorderStroke(1.dp, CardBorder),
                                shadowElevation = 2.dp
                            ) {
                                Image(
                                    bitmap = webQr.asImageBitmap(),
                                    contentDescription = "Web Transfer QR",
                                    modifier = Modifier.size(200.dp).padding(12.dp)
                                )
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onToggleServer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f).height(46.dp)
                        ) {
                            Text(if (serverRunning) "Stop Server" else "Start Server", fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = onToggleHotspot,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f).height(46.dp)
                        ) {
                            Text(if (diagnostics.isHotspotActive) "Stop Hotspot" else "Offline Hotspot", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        if (hotspotError != null) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFFFEF2F2),
                    border = BorderStroke(1.dp, Color(0xFFFECACA)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(hotspotError, modifier = Modifier.padding(12.dp), color = Color(0xFFB91C1C), fontSize = 12.sp)
                }
            }
        }

        if (diagnostics.isHotspotActive && wifiQr != null) {
            item {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = CardSurface,
                    border = BorderStroke(1.dp, Color(0xFFBFDBFE)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Step 1: Join Offline Wi-Fi Hotspot", fontWeight = FontWeight.Bold, color = TextPrimary)
                        Text("SSID: ${diagnostics.hotspotSsid}  •  Pass: ${diagnostics.hotspotPassword}", fontSize = 12.sp, color = TextMuted)
                        Image(
                            bitmap = wifiQr.asImageBitmap(),
                            contentDescription = "Hotspot Wi-Fi QR",
                            modifier = Modifier.size(190.dp).clip(RoundedCornerShape(12.dp)).padding(8.dp)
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
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFEFF6FF)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.SwapVert, contentDescription = null, tint = BrandPrimary, modifier = Modifier.size(32.dp))
                }
                Text("No Active Transfers", fontWeight = FontWeight.Bold, color = TextPrimary)
                Text("Live speed meter aur progress bar yahan dikhenge.", fontSize = 12.sp, color = TextMuted)
            }
        }
        return
    }

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 16.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        items(transfers, key = { it.id }) { t ->
            PremiumTransferSpeedCard(transfer = t)
        }
    }
}

/**
 * Premium Live Speedometer + Gradient Progress Bar Card for active & completed transfers.
 */
@Composable
private fun PremiumTransferSpeedCard(transfer: TransferRecord) {
    val animatedProgress by animateFloatAsState(
        targetValue = transfer.progress,
        animationSpec = tween(250, easing = FastOutSlowInEasing),
        label = "card_prog"
    )
    val pct = (animatedProgress * 100).toInt()
    val isActive = transfer.status == TransferStatus.TRANSFERRING
    val isDone = transfer.status == TransferStatus.COMPLETED

    val etaLabel = remember(transfer.transferredBytes, transfer.totalBytes, transfer.speedBytesPerSec) {
        if (isActive && transfer.speedBytesPerSec > 0 && transfer.totalBytes > transfer.transferredBytes) {
            val secs = ((transfer.totalBytes - transfer.transferredBytes) / transfer.speedBytesPerSec).coerceAtLeast(1L)
            if (secs < 60) "${secs}s left" else "${secs / 60}m ${secs % 60}s left"
        } else ""
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = CardSurface,
        border = BorderStroke(1.dp, if (isActive) Color(0xFF93C5FD) else CardBorder),
        shadowElevation = if (isActive) 4.dp else 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (isDone) Color(0xFFD1FAE5)
                            else if (transfer.direction == TransferDirection.SEND) Color(0xFFDBEAFE)
                            else Color(0xFFEDE9FE)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = when {
                            isDone -> Icons.Default.CheckCircle
                            transfer.direction == TransferDirection.SEND -> Icons.Default.UploadFile
                            else -> Icons.Default.Download
                        },
                        contentDescription = null,
                        tint = when {
                            isDone -> SuccessGreen
                            transfer.direction == TransferDirection.SEND -> BrandPrimary
                            else -> BrandSecondary
                        }
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = transfer.title,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${if (transfer.direction == TransferDirection.SEND) "To" else "From"} ${transfer.peerName} • ${transfer.modeLabel}",
                        fontSize = 11.sp,
                        color = TextMuted
                    )
                }
                Surface(
                    shape = RoundedCornerShape(99.dp),
                    color = if (isDone) Color(0xFFD1FAE5) else Color(0xFFEFF6FF)
                ) {
                    Text(
                        text = "$pct%",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (isDone) Color(0xFF047857) else BrandPrimary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            // Live Speedometer Highlight Row
            if (isActive) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFFF8FAFC))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Bolt, contentDescription = null, tint = BrandPrimary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = FormatUtils.formatSpeed(transfer.speedBytesPerSec),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = BrandPrimary
                        )
                    }
                    if (etaLabel.isNotBlank()) {
                        Text(etaLabel, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextMuted)
                    }
                }
            }

            // Premium Gradient Speed Progress Bar
            PremiumGradientProgressBar(
                progress = animatedProgress,
                heightDp = 10,
                isCompleted = isDone
            )

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${FormatUtils.formatBytes(transfer.transferredBytes)} / ${FormatUtils.formatBytes(transfer.totalBytes)}",
                    fontSize = 12.sp,
                    color = TextMuted,
                    fontWeight = FontWeight.Medium
                )
                when (transfer.status) {
                    TransferStatus.COMPLETED -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Verified, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                if (transfer.verifiedSha256) "SHA-256 Verified" else "Completed",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF047857)
                            )
                        }
                    }
                    TransferStatus.VERIFYING -> Text("Verifying SHA-256...", fontSize = 12.sp, color = BrandSecondary, fontWeight = FontWeight.SemiBold)
                    TransferStatus.FAILED -> Text("Failed", fontSize = 12.sp, color = Color(0xFFDC2626), fontWeight = FontWeight.Bold)
                    else -> Text(transfer.status.name, fontSize = 11.sp, color = TextMuted)
                }
            }

            if (transfer.savedLocation.isNotBlank()) {
                Text("Saved: ${transfer.savedLocation}", fontSize = 11.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!transfer.errorMessage.isNullOrBlank()) {
                Text(transfer.errorMessage, fontSize = 11.sp, color = Color(0xFFDC2626))
            }
        }
    }
}
