package org.example.niannian.ui

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp

val Paper = Color(0xFFF7F6F2)
val PaperDeep = Color(0xFFEEEDE7)
val PaperCard = Color(0xFFFFFFFF)
val Ink = Color(0xFF1C1C1E)
val InkSoft = Color(0xFF55524E)
val InkMute = Color(0xFF7A7670)
val LineColor = Color(0xFFE8E6E0)

val Persimmon50 = Color(0xFFFFF3EC)
val Persimmon100 = Color(0xFFFFE3D2)
val Persimmon200 = Color(0xFFFFC8AA)
val Persimmon300 = Color(0xFFF7A174)
val Persimmon500 = Color(0xFFE8642C)
val Persimmon600 = Color(0xFFD95520)
val Persimmon700 = Color(0xFFB54014)

val Sage50 = Color(0xFFEDF7F1)
val Sage100 = Color(0xFFD5EEDF)
val Sage500 = Color(0xFF3CA36A)
val Sage700 = Color(0xFF267A4B)

val Danger = Color(0xFFD93829)
val DangerBackground = Color(0xFFFDECEB)
val WarningBackground = Color(0xFFFFF6E6)
val WarningInk = Color(0xFF8C5811)

@Composable
fun NianNianTheme(elder: Boolean, scale: Float = 1f, content: @Composable () -> Unit) {
    fun type(
        size: Int,
        line: Int,
        weight: FontWeight = FontWeight.Normal,
        tracking: Float = 0f
    ) = TextStyle(
        fontSize = size.sp,
        lineHeight = line.sp,
        fontFamily = FontFamily.SansSerif,
        fontWeight = weight,
        letterSpacing = tracking.sp
    )

    val body = if (elder) 17 else 15
    val deviceDensity = LocalDensity.current
    val density = if (scale == 1f) deviceDensity else Density(deviceDensity.density, deviceDensity.fontScale * scale)
    CompositionLocalProvider(
        LocalDensity provides density,
        LocalSlatePalette provides if (elder) ElderSlatePalette else FamilySlatePalette,
    ) {
        MaterialTheme(
            colorScheme = lightColorScheme(
                primary = if (elder) Persimmon500 else Sage700,
                onPrimary = Color.White,
                secondary = Sage700,
                onSecondary = Color.White,
                background = Paper,
                onBackground = Ink,
                surface = PaperCard,
                onSurface = Ink,
                onSurfaceVariant = InkSoft,
                surfaceVariant = PaperDeep,
                surfaceContainer = PaperCard,
                surfaceContainerHigh = PaperCard,
                surfaceContainerHighest = PaperCard,
                primaryContainer = if (elder) Persimmon100 else Sage100,
                onPrimaryContainer = if (elder) Persimmon700 else Sage700,
                secondaryContainer = Sage100,
                onSecondaryContainer = Sage700,
                outline = Sage500,
                outlineVariant = LineColor,
                error = Danger,
                errorContainer = DangerBackground
            ),
            typography = Typography(
                displayLarge = type(57, 64, FontWeight.Bold, -0.7f),
                displayMedium = type(45, 52, FontWeight.Bold, -0.6f),
                displaySmall = type(31, 38, FontWeight.Bold, -0.6f),
                headlineLarge = type(32, 40, FontWeight.Bold, -0.5f),
                headlineMedium = type(27, 34, FontWeight.Bold, -0.5f),
                headlineSmall = type(21, 28, FontWeight.Bold, -0.3f),
                titleLarge = type(19, 26, FontWeight.Bold, -0.2f),
                titleMedium = type(body + 1, body + 8, FontWeight.SemiBold),
                titleSmall = type(body, body + 7, FontWeight.SemiBold),
                bodyLarge = type(body + 1, body + 10),
                bodyMedium = type(body, body + 9),
                bodySmall = type(14, 20),
                labelLarge = type(body, body + 6, FontWeight.Bold),
                labelMedium = type(body - 2, body + 4, FontWeight.SemiBold),
                labelSmall = type(12, 17, FontWeight.SemiBold)
            ),
            content = content
        )
    }
}
