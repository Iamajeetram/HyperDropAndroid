package com.xtremeagapps.hyperdrop.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xtremeagapps.hyperdrop.BuildConfig
import com.xtremeagapps.hyperdrop.ui.theme.*

private enum class LegalDialogType { NONE, PRIVACY, TERMS, HELP, LICENSES }

@Composable
fun SettingsLegalTab() {
    val context = LocalContext.current
    var activeDialog by remember { mutableStateOf(LegalDialogType.NONE) }

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 16.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(Brush.linearGradient(listOf(BrandPrimary, BrandSecondary)))
                    .padding(18.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "${BrandConfig.APP_NAME} v${BuildConfig.VERSION_NAME}",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White
                    )
                    Text(
                        "Developed by ${BrandConfig.DEVELOPER_NAME}",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFE0F2FE)
                    )
                    Text(
                        "Universal Cross-Platform Turbo File Transfer (Android • Windows • macOS • iOS)",
                        fontSize = 11.sp,
                        color = Color.White.copy(alpha = 0.85f)
                    )
                }
            }
        }

        item {
            Text("Help & Support", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextPrimary)
        }

        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = CardSurface,
                border = BorderStroke(1.dp, CardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    SettingsRow(
                        icon = Icons.Default.HelpOutline,
                        title = "Help & FAQs",
                        subtitle = "Speed tips, iOS/PC connection guide & troubleshooting",
                        onClick = { activeDialog = LegalDialogType.HELP }
                    )
                    HorizontalDivider(color = CardBorder)
                    SettingsRow(
                        icon = Icons.Default.Email,
                        title = "Contact Support",
                        subtitle = BrandConfig.SUPPORT_EMAIL,
                        onClick = { launchSupportEmail(context) }
                    )
                    HorizontalDivider(color = CardBorder)
                    SettingsRow(
                        icon = Icons.Default.ContentCopy,
                        title = "Copy Support Email",
                        subtitle = "Copy ${BrandConfig.SUPPORT_EMAIL} to clipboard",
                        onClick = { copyToClipboard(context, BrandConfig.SUPPORT_EMAIL) }
                    )
                }
            }
        }

        item {
            Text("Legal & Play Store Compliance", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextPrimary)
        }

        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = CardSurface,
                border = BorderStroke(1.dp, CardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    SettingsRow(
                        icon = Icons.Default.PrivacyTip,
                        title = "Privacy Policy",
                        subtitle = "100% offline P2P — Zero cloud data collection",
                        onClick = { activeDialog = LegalDialogType.PRIVACY }
                    )
                    HorizontalDivider(color = CardBorder)
                    SettingsRow(
                        icon = Icons.Default.Gavel,
                        title = "Terms & Conditions",
                        subtitle = "Usage guidelines, disclaimer & intellectual property",
                        onClick = { activeDialog = LegalDialogType.TERMS }
                    )
                    HorizontalDivider(color = CardBorder)
                    SettingsRow(
                        icon = Icons.Default.Code,
                        title = "Open Source Licenses",
                        subtitle = "Kotlin, Jetpack Compose, Ktor, ZXing (Apache 2.0)",
                        onClick = { activeDialog = LegalDialogType.LICENSES }
                    )
                }
            }
        }

        item {
            Box(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "© 2026 ${BrandConfig.DEVELOPER_NAME} • Support: ${BrandConfig.SUPPORT_EMAIL}",
                    fontSize = 11.sp,
                    color = TextMuted
                )
            }
        }
    }

    when (activeDialog) {
        LegalDialogType.PRIVACY -> ScrollableTextDialog("Privacy Policy", LegalContent.PRIVACY_POLICY) { activeDialog = LegalDialogType.NONE }
        LegalDialogType.TERMS -> ScrollableTextDialog("Terms & Conditions", LegalContent.TERMS_AND_CONDITIONS) { activeDialog = LegalDialogType.NONE }
        LegalDialogType.LICENSES -> ScrollableTextDialog("Open Source Licenses", LegalContent.OPEN_SOURCE_LICENSES) { activeDialog = LegalDialogType.NONE }
        LegalDialogType.HELP -> HelpFaqDialog(
            onContactSupport = {
                activeDialog = LegalDialogType.NONE
                launchSupportEmail(context)
            },
            onDismiss = { activeDialog = LegalDialogType.NONE }
        )
        LegalDialogType.NONE -> Unit
    }
}

@Composable
private fun SettingsRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFFEFF6FF)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = BrandPrimary, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, color = TextPrimary, fontSize = 14.sp)
            Text(subtitle, fontSize = 12.sp, color = TextMuted)
        }
        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = TextMuted)
    }
}

@Composable
private fun ScrollableTextDialog(
    title: String,
    body: String,
    onDismiss: () -> Unit
) {
    AlertDialog(
        containerColor = CardSurface,
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold, color = TextPrimary) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(body, style = MaterialTheme.typography.bodySmall, color = TextPrimary)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
private fun HelpFaqDialog(
    onContactSupport: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        containerColor = CardSurface,
        onDismissRequest = onDismiss,
        title = { Text("Help & Support — ${BrandConfig.DEVELOPER_NAME}", fontWeight = FontWeight.Bold, color = TextPrimary) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                LegalContent.HELP_FAQS.forEach { (q, a) ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(q, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = TextPrimary)
                        Text(a, fontSize = 12.sp, color = TextMuted)
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onContactSupport) { Text("Email Support") }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
fun FirstLaunchConsentDialog(
    onAccept: () -> Unit
) {
    var showPolicy by remember { mutableStateOf(false) }
    var showTerms by remember { mutableStateOf(false) }

    AlertDialog(
        containerColor = CardSurface,
        onDismissRequest = {},
        title = { Text("Welcome to ${BrandConfig.APP_NAME}", fontWeight = FontWeight.Bold, color = TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Developed by ${BrandConfig.DEVELOPER_NAME}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = BrandPrimary
                )
                Text(
                    "Permission Disclosure: HyperDrop uses Nearby Wi-Fi Devices (or Location on Android 12 and below) solely to create an offline local hotspot and discover nearby devices on your Wi-Fi. All transfers stay 100% local and zero personal data or location is collected.",
                    fontSize = 12.sp,
                    color = TextMuted
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextButton(onClick = { showPolicy = true }) { Text("Privacy Policy") }
                    TextButton(onClick = { showTerms = true }) { Text("Terms") }
                }
            }
        },
        confirmButton = {
            Button(onClick = onAccept) {
                Text("Agree & Continue")
            }
        }
    )

    if (showPolicy) {
        ScrollableTextDialog("Privacy Policy", LegalContent.PRIVACY_POLICY) { showPolicy = false }
    }
    if (showTerms) {
        ScrollableTextDialog("Terms & Conditions", LegalContent.TERMS_AND_CONDITIONS) { showTerms = false }
    }
}

fun launchSupportEmail(context: Context) {
    val deviceSummary = "App: ${BrandConfig.APP_NAME} v${BuildConfig.VERSION_NAME}\n" +
        "Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE})\n\n" +
        "Describe your issue or feedback below:\n"
    val uri = Uri.parse(
        "mailto:${BrandConfig.SUPPORT_EMAIL}" +
            "?subject=${Uri.encode("${BrandConfig.APP_NAME} Support — ${BrandConfig.DEVELOPER_NAME}")}" +
            "&body=${Uri.encode(deviceSummary)}"
    )
    val intent = Intent(Intent.ACTION_SENDTO, uri).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        context.startActivity(intent)
    } catch (_: Exception) {
        copyToClipboard(context, BrandConfig.SUPPORT_EMAIL)
        Toast.makeText(context, "Email app nahi mila. Support email copy kar diya gaya hai.", Toast.LENGTH_LONG).show()
    }
}

private fun copyToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("Support Email", text))
    Toast.makeText(context, "Copied: $text", Toast.LENGTH_SHORT).show()
}
