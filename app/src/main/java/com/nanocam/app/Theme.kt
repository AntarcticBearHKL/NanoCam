package com.nanocam.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val Ink = Color(0xFF09090B)
val StageBg = Color(0xFF101013)
val Panel = Color(0xFF17171B)
val PanelRaised = Color(0xFF222228)
val PanelStroke = Color(0xFF2D2D35)
val TextPrimary = Color(0xFFF8F6F0)
val TextMuted = Color(0xFFA3A1AA)
val TextFaint = Color(0xFF6F6D77)

val Banana = Color(0xFFFFD84D)
val BananaBright = Color(0xFFFFE680)
val BananaDeep = Color(0xFFF0C12C)
val BananaInk = Color(0xFF1C1704)
val BananaSoft = Color(0x26FFD84D)

val Success = Color(0xFF62E2A2)
val Danger = Color(0xFFFF7278)
val Warning = Color(0xFFFFB65C)

private val NanoColors = darkColorScheme(
    primary = Banana,
    onPrimary = BananaInk,
    primaryContainer = BananaSoft,
    onPrimaryContainer = Banana,
    secondary = Banana,
    onSecondary = BananaInk,
    background = Ink,
    onBackground = TextPrimary,
    surface = Panel,
    onSurface = TextPrimary,
    surfaceVariant = PanelRaised,
    onSurfaceVariant = TextMuted,
    outline = PanelStroke,
    outlineVariant = PanelStroke,
    error = Danger,
    onError = Color(0xFF2A0608),
)

private val NanoTypography = Typography().let { base ->
    base.copy(
        bodyLarge = base.bodyLarge.copy(
            fontFamily = FontFamily.SansSerif,
            color = TextPrimary,
            fontSize = 15.sp,
            lineHeight = 23.sp,
        ),
        bodyMedium = base.bodyMedium.copy(
            fontFamily = FontFamily.SansSerif,
            color = TextPrimary,
            fontSize = 14.sp,
            lineHeight = 21.sp,
        ),
        bodySmall = base.bodySmall.copy(
            fontFamily = FontFamily.SansSerif,
            color = TextMuted,
            fontSize = 12.sp,
            lineHeight = 18.sp,
        ),
    )
}

@Composable
fun NanoCamTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = NanoColors,
        typography = NanoTypography,
        content = content,
    )
}

val MonoStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontWeight = FontWeight.Medium,
    fontSize = 13.sp,
    letterSpacing = 0.2.sp,
)
