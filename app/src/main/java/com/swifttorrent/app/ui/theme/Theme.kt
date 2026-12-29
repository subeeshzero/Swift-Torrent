package com.swifttorrent.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object SwiftColors {
    val BgDeep = Color(0xFF0A1114)
    val SurfaceDark = Color(0xFF101B20)
    val CardBg = Color(0xFF132228)
    val CardBorder = Color(0xFF1E3640)
    val ChipUnselected = Color(0xFF162830)
    val MintPrimary = Color(0xFF00E5A0)
    val CyanAccent = Color(0xFF00C2FF)
    val MintGlow = Color(0x2600E5A0)
    val CyanGlow = Color(0x2600C2FF)
    val TextPrimary = Color(0xFFF0F8FA)
    val TextSecondary = Color(0xFF8FAAB5)
    val TextMuted = Color(0xFF5D7884)
    val WarningAmber = Color(0xFFFFB74D)
    val ErrorRed = Color(0xFFFF5C72)
    val PieceEmpty = Color(0xFF1B2E36)
}

private val SwiftDarkScheme = darkColorScheme(
    primary = SwiftColors.MintPrimary,
    onPrimary = Color(0xFF032319),
    secondary = SwiftColors.CyanAccent,
    onSecondary = Color(0xFF031E29),
    background = SwiftColors.BgDeep,
    onBackground = SwiftColors.TextPrimary,
    surface = SwiftColors.SurfaceDark,
    onSurface = SwiftColors.TextPrimary,
    surfaceVariant = SwiftColors.CardBg,
    onSurfaceVariant = SwiftColors.TextSecondary,
    outline = SwiftColors.CardBorder,
    error = SwiftColors.ErrorRed,
    onError = Color.White
)

@Composable
fun SwiftTorrentTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SwiftDarkScheme,
        content = content
    )
}
