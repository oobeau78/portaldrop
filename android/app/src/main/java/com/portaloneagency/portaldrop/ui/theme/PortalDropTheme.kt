package com.portaloneagency.portaldrop.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Studio Light-Table design tokens
object StudioColors {
    val ObsidianRail = Color(0xFF141923)
    val ObsidianCard = Color(0xFF212836)
    val MatLight = Color(0xFFF6F7F9)
    val MatDark = Color(0xFF111318)
    val SurfaceDark = Color(0xFF1B1F28)
    val StudioTeal = Color(0xFF0D9488)
    val LocalEmerald = Color(0xFF059669)
    val LocalEmeraldBright = Color(0xFF34D399)
    val RelayAmber = Color(0xFFD97706)
    val RelayAmberBright = Color(0xFFF59E0B)
    val SlateMuted = Color(0xFF64748B)
    val SlateOnDark = Color(0xFF94A3B8)
    val HairlineLight = Color(0xFFE2E7EE)
    val HairlineDark = Color(0xFF2D3646)
    val TagTealBg = Color(0xFFE6F7F5)
    val TagTealText = Color(0xFF0F766E)
    val TagAmberBg = Color(0xFFFEF3C7)
    val TagAmberText = Color(0xFFB45309)
}

private val LightColors = lightColorScheme(
    primary = StudioColors.StudioTeal,
    onPrimary = Color.White,
    background = StudioColors.MatLight,
    onBackground = StudioColors.ObsidianRail,
    surface = Color.White,
    onSurface = StudioColors.ObsidianRail,
    surfaceVariant = Color(0xFFEAEFF5),
    onSurfaceVariant = StudioColors.SlateMuted,
    outline = StudioColors.HairlineLight
)

private val DarkColors = darkColorScheme(
    primary = StudioColors.StudioTeal,
    onPrimary = Color.White,
    background = StudioColors.MatDark,
    onBackground = Color(0xFFF8FAFC),
    surface = StudioColors.SurfaceDark,
    onSurface = Color(0xFFF8FAFC),
    surfaceVariant = StudioColors.ObsidianCard,
    onSurfaceVariant = StudioColors.SlateOnDark,
    outline = StudioColors.HairlineDark
)

@Composable
fun PortalDropTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content
    )
}
