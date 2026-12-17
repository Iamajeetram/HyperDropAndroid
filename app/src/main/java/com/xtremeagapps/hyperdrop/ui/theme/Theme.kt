package com.xtremeagapps.hyperdrop.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

val BrandPrimary = Color(0xFF2563EB)      // Royal Electric Blue
val BrandSecondary = Color(0xFF7C3AED)    // Vibrant Violet
val BrandCyan = Color(0xFF0EA5E9)         // Sky Cyan
val SurfaceCanvas = Color(0xFFF6F8FC)     // Crisp Ice-White Canvas
val CardSurface = Color(0xFFFFFFFF)       // Pure White Card
val CardBorder = Color(0xFFE2E8F0)        // Soft Slate Hairline
val TextPrimary = Color(0xFF0F172A)       // Deep Ink Slate
val TextMuted = Color(0xFF64748B)         // Cool Slate Gray
val SuccessGreen = Color(0xFF10B981)      // Emerald Verified
val WarningAmberBg = Color(0xFFFFFBEB)    // Soft Warm Amber
val WarningAmberText = Color(0xFFB45309)  // Deep Amber Text

private val HyperDropLightScheme = lightColorScheme(
    primary = BrandPrimary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDBEAFE),
    onPrimaryContainer = Color(0xFF1E3A8A),
    secondary = BrandSecondary,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEDE9FE),
    onSecondaryContainer = Color(0xFF4C1D95),
    background = SurfaceCanvas,
    onBackground = TextPrimary,
    surface = CardSurface,
    onSurface = TextPrimary,
    surfaceVariant = Color(0xFFEEF2F8),
    onSurfaceVariant = TextMuted,
    outline = CardBorder,
    error = Color(0xFFDC2626),
    onError = Color.White
)

@Composable
fun HyperDropTheme(content: @Composable () -> Unit) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                @Suppress("DEPRECATION")
                window.statusBarColor = SurfaceCanvas.toArgb()
                @Suppress("DEPRECATION")
                window.navigationBarColor = CardSurface.toArgb()
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = true
                controller.isAppearanceLightNavigationBars = true
            }
        }
    }

    MaterialTheme(
        colorScheme = HyperDropLightScheme,
        content = content
    )
}
