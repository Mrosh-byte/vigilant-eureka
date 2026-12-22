package com.inboxsort.sms.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import com.inboxsort.sms.data.AppThemeMode
import com.inboxsort.sms.data.ThemeConfig

val LocalThemeConfig = staticCompositionLocalOf { ThemeConfig() }
val LocalIsLiquidGlass = staticCompositionLocalOf { false }

private fun onColorFor(bg: Color): Color {
    return if (bg.luminance() > 0.48f) Color(0xFF0D1412) else Color.White
}

@Composable
fun InboxSortTheme(
    config: ThemeConfig,
    content: @Composable () -> Unit
) {
    val accent = Color(config.activeAccentArgb)
    val isDark = when (config.mode) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.LIQUID_GLASS -> isSystemInDarkTheme()
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val isGlass = config.mode == AppThemeMode.LIQUID_GLASS

    val colorScheme = if (isDark) {
        val primary = lerp(accent, Color.White, 0.28f)
        val container = lerp(accent, Color(0xFF0A0E12), 0.65f)
        darkColorScheme(
            primary = primary,
            onPrimary = onColorFor(primary),
            primaryContainer = container,
            onPrimaryContainer = lerp(accent, Color.White, 0.72f),
            secondary = lerp(accent, Color(0xFFB8C4C8), 0.55f),
            secondaryContainer = Color(0xFF1E262B),
            onSecondaryContainer = Color(0xFFE3ECF0),
            tertiary = lerp(accent, Color(0xFF64B5F6), 0.45f),
            background = if (isGlass) Color(0xFF070C12) else Color(0xFF0E1214),
            surface = if (isGlass) Color(0xFF131B24).copy(alpha = 0.62f) else Color(0xFF161B1E),
            surfaceVariant = if (isGlass) Color(0xFF1B2530).copy(alpha = 0.58f) else Color(0xFF20272B),
            onSurface = Color(0xFFEDF3F5),
            onSurfaceVariant = Color(0xFFB6C3C9),
            outlineVariant = if (isGlass) Color.White.copy(alpha = 0.16f) else Color(0xFF2F3A40)
        )
    } else {
        val container = lerp(accent, Color.White, 0.78f)
        lightColorScheme(
            primary = accent,
            onPrimary = onColorFor(accent),
            primaryContainer = container,
            onPrimaryContainer = lerp(accent, Color.Black, 0.62f),
            secondary = lerp(accent, Color(0xFF4F5D66), 0.55f),
            secondaryContainer = if (isGlass) Color.White.copy(alpha = 0.68f) else lerp(accent, Color.White, 0.88f),
            onSecondaryContainer = Color(0xFF182228),
            tertiary = lerp(accent, Color(0xFF2B6CB0), 0.4f),
            background = if (isGlass) Color(0xFFEAF2F6) else Color(0xFFF6F9F8),
            surface = if (isGlass) Color.White.copy(alpha = 0.62f) else Color.White,
            surfaceVariant = if (isGlass) Color.White.copy(alpha = 0.50f) else Color(0xFFEDF2F1),
            onSurface = Color(0xFF12181B),
            onSurfaceVariant = Color(0xFF465359),
            outlineVariant = if (isGlass) Color.White.copy(alpha = 0.65f) else Color(0xFFD5DFDC)
        )
    }

    CompositionLocalProvider(
        LocalThemeConfig provides config,
        LocalIsLiquidGlass provides isGlass
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content
        )
    }
}

@Composable
fun ThemeBackdrop(content: @Composable BoxScope.() -> Unit) {
    val isGlass = LocalIsLiquidGlass.current
    val config = LocalThemeConfig.current
    val accent = Color(config.activeAccentArgb)
    val dark = isSystemInDarkTheme() || config.mode == AppThemeMode.DARK

    val modifier = if (isGlass) {
        val c1 = if (dark) lerp(accent, Color(0xFF060B12), 0.68f) else lerp(accent, Color(0xFFE7F4F8), 0.72f)
        val c2 = if (dark) Color(0xFF0A1019) else Color(0xFFF4F7FB)
        val c3 = if (dark) lerp(Color(0xFF1C2B45), accent, 0.25f) else lerp(accent, Color(0xFFFDF2F8), 0.80f)
        Modifier
            .fillMaxSize()
            .background(Brush.linearGradient(colors = listOf(c1, c2, c3)))
    } else {
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    }

    Box(modifier = modifier, content = content)
}

@Composable
fun AdaptiveCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(18.dp),
    containerColor: Color? = null,
    content: @Composable () -> Unit
) {
    val isGlass = LocalIsLiquidGlass.current
    val fill = containerColor ?: if (isGlass) {
        MaterialTheme.colorScheme.surface
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    }
    val border = if (isGlass) {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    } else null

    Surface(
        modifier = modifier,
        shape = shape,
        color = fill,
        border = border,
        tonalElevation = if (isGlass) 0.dp else 1.dp,
        content = content
    )
}
