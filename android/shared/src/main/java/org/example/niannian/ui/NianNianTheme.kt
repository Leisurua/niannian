package org.example.niannian.ui

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val Paper = Color(0xFFF6F1EA)
val PaperDeep = Color(0xFFEDE4D8)
val PaperCard = Color(0xFFFFFDF9)
val Ink = Color(0xFF2A2420)
val InkSoft = Color(0xFF5C524A)
val LineColor = Color(0xFFE6DDD1)
val Persimmon50 = Color(0xFFFBEDE5)
val Persimmon100 = Color(0xFFF6D9C8)
val Persimmon300 = Color(0xFFE79B72)
val Persimmon500 = Color(0xFFC8643B)
val Persimmon600 = Color(0xFFB0532D)
val Persimmon700 = Color(0xFF8F4224)
val Sage50 = Color(0xFFEEF2EA)
val Sage100 = Color(0xFFDCE4D5)
val Sage500 = Color(0xFF6F7F62)
val Sage700 = Color(0xFF4A5940)
val Danger = Color(0xFFB84233)
val DangerBackground = Color(0xFFFCECE9)
val WarningBackground = Color(0xFFFFF5E4)
val WarningInk = Color(0xFF8C5811)

@Composable
fun NianNianTheme(elder: Boolean, scale: Float = 1f, content: @Composable () -> Unit) {
    fun type(size: Int, line: Int, serif: Boolean = false, bold: Boolean = false) = TextStyle(
        fontSize = (size * scale).sp, lineHeight = (line * scale).sp,
        fontFamily = if (serif) FontFamily.Serif else FontFamily.SansSerif,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal
    )
    val body = if (elder) 17 else 15
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = if (elder) Persimmon600 else Sage700, onPrimary = Color.White,
            secondary = Sage700, onSecondary = Color.White, background = Paper, onBackground = Ink,
            surface = PaperCard, onSurface = Ink, onSurfaceVariant = InkSoft,
            surfaceVariant = PaperDeep, surfaceContainer = PaperCard, surfaceContainerHigh = PaperCard,
            primaryContainer = Persimmon100, onPrimaryContainer = Persimmon700,
            secondaryContainer = Sage100, onSecondaryContainer = Sage700,
            outline = Sage500, outlineVariant = LineColor, error = Danger, errorContainer = DangerBackground
        ),
        typography = Typography(
            displaySmall = type(42, 52, true, true), headlineMedium = type(28, 36, true, true),
            headlineSmall = type(23, 32, true, true), titleLarge = type(20, 28, true, true),
            titleMedium = type(body + 1, body + 8, bold = true), titleSmall = type(body, body + 7, bold = true),
            bodyLarge = type(body + 1, body + 9), bodyMedium = type(body, body + 8),
            bodySmall = type(body - 2, body + 5), labelLarge = type(body, body + 7, bold = true),
            labelMedium = type(body - 2, body + 5), labelSmall = type(11, 16, bold = true)
        ), content = content
    )
}
