package org.example.niannian.feature.family

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

object NianNianIcons {
    val Volume = strokeIcon("Volume") {
        strokePath {
            moveTo(3f, 9f); horizontalLineTo(7f); lineTo(12f, 5f)
            verticalLineTo(19f); lineTo(7f, 15f); horizontalLineTo(3f); close()
            moveTo(16f, 9f); quadTo(19f, 12f, 16f, 15f)
            moveTo(19f, 6f); quadTo(25f, 12f, 19f, 18f)
        }
    }
    val Plus = strokeIcon("Plus") {
        strokePath {
            moveTo(12f, 5f); verticalLineTo(19f)
            moveTo(5f, 12f); horizontalLineTo(19f)
        }
    }
    val User = strokeIcon("User") {
        strokePath {
            moveTo(16f, 8f); arcTo(4f, 4f, 0f, true, true, 8f, 8f)
            arcTo(4f, 4f, 0f, true, true, 16f, 8f)
            moveTo(4f, 21f); curveTo(5.5f, 12f, 18.5f, 12f, 20f, 21f)
        }
    }
    val Home = strokeIcon("Home") {
        strokePath {
            moveTo(3f, 11f); lineTo(12f, 3f); lineTo(21f, 11f)
            moveTo(5f, 10f); verticalLineTo(21f); horizontalLineTo(19f); verticalLineTo(10f)
        }
    }
    val Bell = strokeIcon("Bell") {
        strokePath {
            moveTo(18f, 8f); curveTo(18f, 0f, 6f, 0f, 6f, 8f)
            curveTo(6f, 15f, 3f, 16f, 3f, 18f); horizontalLineTo(21f)
            curveTo(21f, 16f, 18f, 15f, 18f, 8f)
            moveTo(10f, 21f); curveTo(11f, 22.5f, 13f, 22.5f, 14f, 21f)
        }
    }
    val Phone = strokeIcon("Phone") {
        strokePath {
            moveTo(8f, 3f); lineTo(10f, 8f); lineTo(7.5f, 10f)
            curveTo(9f, 13f, 11f, 15f, 14f, 16.5f)
            lineTo(16f, 14f); lineTo(21f, 16f); verticalLineTo(20f)
            curveTo(21f, 24f, 10f, 20f, 6f, 15f)
            curveTo(2f, 11f, 0f, 3f, 4f, 3f); close()
        }
    }
    val Mail = strokeIcon("Mail") {
        strokePath {
            moveTo(2f, 5f); horizontalLineTo(22f); verticalLineTo(19f); horizontalLineTo(2f); close()
            moveTo(2f, 7f); lineTo(12f, 13f); lineTo(22f, 7f)
        }
    }
    val Chart = strokeIcon("Chart") {
        strokePath {
            moveTo(3f, 3f); verticalLineTo(21f); horizontalLineTo(22f)
            moveTo(7f, 15f); lineTo(11f, 10f); lineTo(14f, 13f); lineTo(20f, 7f)
        }
    }
    val Camera = strokeIcon("Camera") {
        strokePath {
            moveTo(2f, 7f); horizontalLineTo(7f); lineTo(9f, 4f); horizontalLineTo(15f)
            lineTo(17f, 7f); horizontalLineTo(22f); verticalLineTo(20f); horizontalLineTo(2f); close()
            moveTo(16f, 13f); arcTo(4f, 4f, 0f, true, true, 8f, 13f)
            arcTo(4f, 4f, 0f, true, true, 16f, 13f)
        }
    }
    private fun strokeIcon(
        name: String,
        strokeWidth: Float = 2.1f,
        block: ImageVector.Builder.() -> Unit
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply(block).build()

    private fun ImageVector.Builder.strokePath(
        strokeWidth: Float = 2.1f,
        builder: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit
    ) {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = strokeWidth,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathFillType = PathFillType.NonZero,
            pathBuilder = builder
        )
    }

    val Type: ImageVector = strokeIcon("Type") {
        strokePath {
            moveTo(4f, 7f)
            verticalLineTo(4f)
            horizontalLineTo(20f)
            verticalLineTo(7f)
            moveTo(9f, 20f)
            horizontalLineTo(15f)
            moveTo(12f, 4f)
            verticalLineTo(20f)
        }
    }

    val Cloud = strokeIcon("Cloud") {
        strokePath {
            moveTo(7f, 18f)
            curveTo(4.2f, 18f, 3f, 16.2f, 3f, 14f)
            curveTo(3f, 11.7f, 5f, 10f, 7.3f, 10.1f)
            curveTo(8.1f, 6.9f, 11f, 5f, 14.2f, 6f)
            curveTo(16.6f, 6.7f, 18f, 8.5f, 18.2f, 10.7f)
            curveTo(20f, 10.9f, 21f, 12.5f, 21f, 14.4f)
            curveTo(21f, 16.5f, 19.4f, 18f, 17.2f, 18f)
            close()
        }
    }

    val Sun: ImageVector = strokeIcon("Sun") {
        strokePath {
            moveTo(16f, 12f)
            arcTo(4f, 4f, 0f, true, true, 8f, 12f)
            arcTo(4f, 4f, 0f, true, true, 16f, 12f)
            moveTo(12f, 2f); verticalLineTo(4f)
            moveTo(12f, 20f); verticalLineTo(22f)
            moveTo(4.93f, 4.93f); lineTo(6.34f, 6.34f)
            moveTo(17.66f, 17.66f); lineTo(19.07f, 19.07f)
            moveTo(2f, 12f); horizontalLineTo(4f)
            moveTo(20f, 12f); horizontalLineTo(22f)
            moveTo(6.34f, 17.66f); lineTo(4.93f, 19.07f)
            moveTo(19.07f, 4.93f); lineTo(17.66f, 6.34f)
        }
    }

    val Mic: ImageVector = strokeIcon("Mic", 2.3f) {
        strokePath(2.3f) {
            moveTo(12f, 2f)
            arcTo(3f, 3f, 0f, false, false, 9f, 5f)
            verticalLineTo(12f)
            arcTo(3f, 3f, 0f, false, false, 15f, 12f)
            verticalLineTo(5f)
            arcTo(3f, 3f, 0f, false, false, 12f, 2f)
            close()
            moveTo(19f, 10f)
            verticalLineTo(12f)
            arcTo(7f, 7f, 0f, false, true, 5f, 12f)
            verticalLineTo(10f)
            moveTo(12f, 19f)
            verticalLineTo(22f)
        }
    }

    val ShieldCheck: ImageVector = strokeIcon("ShieldCheck") {
        strokePath {
            moveTo(12f, 22f)
            curveTo(12f, 22f, 20f, 18f, 20f, 12f)
            verticalLineTo(5f)
            lineTo(12f, 2f)
            lineTo(4f, 5f)
            verticalLineTo(12f)
            curveTo(4f, 18f, 12f, 22f, 12f, 22f)
            close()
            moveTo(9f, 12f)
            lineTo(11f, 14f)
            lineTo(15f, 10f)
        }
    }

    val Check: ImageVector = strokeIcon("Check", 2.8f) {
        strokePath(2.8f) {
            moveTo(20f, 6f)
            lineTo(9f, 17f)
            lineTo(4f, 12f)
        }
    }

    val Pill: ImageVector = strokeIcon("Pill") {
        strokePath {
            moveTo(10.5f, 20.5f)
            lineTo(3.5f, 13.5f)
            arcTo(4.95f, 4.95f, 0f, true, true, 10.5f, 6.5f)
            lineTo(17.5f, 13.5f)
            arcTo(4.95f, 4.95f, 0f, true, true, 10.5f, 20.5f)
            close()
            moveTo(8.5f, 8.5f)
            lineTo(15.5f, 15.5f)
        }
    }

    val Footprints: ImageVector = strokeIcon("Footprints") {
        strokePath {
            moveTo(4f, 16f)
            verticalLineTo(13.5f)
            arcTo(2.5f, 2.5f, 0f, false, true, 9f, 13.5f)
            verticalLineTo(16f)
            close()
            moveTo(8f, 10f)
            arcTo(2.5f, 3.5f, 0f, true, true, 5f, 6f)
            arcTo(2.5f, 3.5f, 0f, true, true, 8f, 10f)
            moveTo(15f, 20f)
            verticalLineTo(17.5f)
            arcTo(2.5f, 2.5f, 0f, false, true, 20f, 17.5f)
            verticalLineTo(20f)
            close()
            moveTo(19f, 14f)
            arcTo(2.5f, 3.5f, 0f, true, true, 16f, 10f)
            arcTo(2.5f, 3.5f, 0f, true, true, 19f, 14f)
        }
    }

    val Droplet: ImageVector = strokeIcon("Droplet") {
        strokePath {
            moveTo(12f, 2.69f)
            lineTo(17.66f, 8.35f)
            arcTo(8f, 8f, 0f, true, true, 6.34f, 8.35f)
            close()
        }
    }

    val Video: ImageVector = strokeIcon("Video") {
        strokePath {
            moveTo(23f, 7f)
            lineTo(16f, 12f)
            lineTo(23f, 17f)
            verticalLineTo(7f)
            close()
            moveTo(4f, 5f)
            horizontalLineTo(14f)
            arcTo(2f, 2f, 0f, false, true, 16f, 7f)
            verticalLineTo(17f)
            arcTo(2f, 2f, 0f, false, true, 14f, 19f)
            horizontalLineTo(4f)
            arcTo(2f, 2f, 0f, false, true, 2f, 17f)
            verticalLineTo(7f)
            arcTo(2f, 2f, 0f, false, true, 4f, 5f)
            close()
        }
    }

    val Play: ImageVector = ImageVector.Builder(
        name = "Play",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(7f, 4.5f)
            lineTo(19.5f, 12f)
            lineTo(7f, 19.5f)
            close()
        }
    }.build()

    val Pause: ImageVector = ImageVector.Builder(
        name = "Pause",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(6f, 4f)
            horizontalLineTo(10f)
            verticalLineTo(20f)
            horizontalLineTo(6f)
            close()
            moveTo(14f, 4f)
            horizontalLineTo(18f)
            verticalLineTo(20f)
            horizontalLineTo(14f)
            close()
        }
    }.build()

    val HeartOutline: ImageVector = strokeIcon("HeartOutline") {
        strokePath {
            moveTo(19f, 14f)
            curveTo(20.49f, 12.54f, 22f, 10.79f, 22f, 8.5f)
            arcTo(5.5f, 5.5f, 0f, false, false, 16.5f, 3f)
            curveTo(14.74f, 3f, 13.5f, 3.5f, 12f, 5f)
            curveTo(10.5f, 3.5f, 9.26f, 3f, 7.5f, 3f)
            arcTo(5.5f, 5.5f, 0f, false, false, 2f, 8.5f)
            curveTo(2f, 10.8f, 3.5f, 12.55f, 5f, 14f)
            lineTo(12f, 21f)
            close()
        }
    }

    val HeartFilled: ImageVector = ImageVector.Builder(
        name = "HeartFilled",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(19f, 14f)
            curveTo(20.49f, 12.54f, 22f, 10.79f, 22f, 8.5f)
            arcTo(5.5f, 5.5f, 0f, false, false, 16.5f, 3f)
            curveTo(14.74f, 3f, 13.5f, 3.5f, 12f, 5f)
            curveTo(10.5f, 3.5f, 9.26f, 3f, 7.5f, 3f)
            arcTo(5.5f, 5.5f, 0f, false, false, 2f, 8.5f)
            curveTo(2f, 10.8f, 3.5f, 12.55f, 5f, 14f)
            lineTo(12f, 21f)
            close()
        }
    }.build()

    val ChevronRight: ImageVector = strokeIcon("ChevronRight") {
        strokePath {
            moveTo(9f, 18f)
            lineTo(15f, 12f)
            lineTo(9f, 6f)
        }
    }

    val MessageCircle: ImageVector = strokeIcon("MessageCircle") {
        strokePath {
            moveTo(7.9f, 20f)
            arcTo(9f, 9f, 0f, true, false, 4f, 16.1f)
            lineTo(2f, 22f)
            close()
        }
    }

    val HeartHandshake: ImageVector = strokeIcon("HeartHandshake") {
        strokePath {
            moveTo(19f, 14f)
            curveTo(20.49f, 12.54f, 22f, 10.79f, 22f, 8.5f)
            arcTo(5.5f, 5.5f, 0f, false, false, 16.5f, 3f)
            curveTo(14.74f, 3f, 13.5f, 3.5f, 12f, 5f)
            curveTo(10.5f, 3.5f, 9.26f, 3f, 7.5f, 3f)
            arcTo(5.5f, 5.5f, 0f, false, false, 2f, 8.5f)
            curveTo(2f, 10.8f, 3.5f, 12.55f, 5f, 14f)
            lineTo(12f, 21f)
            close()
            moveTo(12f, 5f)
            lineTo(9.04f, 7.96f)
            arcTo(2.17f, 2.17f, 0f, false, false, 9.04f, 11.04f)
            curveTo(9.86f, 11.86f, 11.17f, 11.89f, 12.04f, 11.12f)
            lineTo(14.1f, 9.2f)
        }
    }

    val Settings: ImageVector = strokeIcon("Settings") {
        strokePath {
            moveTo(15f, 12f)
            arcTo(3f, 3f, 0f, true, true, 9f, 12f)
            arcTo(3f, 3f, 0f, true, true, 15f, 12f)
            moveTo(12f, 2f); verticalLineTo(4f)
            moveTo(12f, 20f); verticalLineTo(22f)
            moveTo(4.93f, 4.93f); lineTo(6.34f, 6.34f)
            moveTo(17.66f, 17.66f); lineTo(19.07f, 19.07f)
            moveTo(2f, 12f); horizontalLineTo(4f)
            moveTo(20f, 12f); horizontalLineTo(22f)
            moveTo(4.93f, 19.07f); lineTo(6.34f, 17.66f)
            moveTo(17.66f, 6.34f); lineTo(19.07f, 4.93f)
        }
    }

    val Keyboard: ImageVector = strokeIcon("Keyboard") {
        strokePath {
            moveTo(4f, 5f)
            horizontalLineTo(20f)
            arcTo(2f, 2f, 0f, false, true, 22f, 7f)
            verticalLineTo(17f)
            arcTo(2f, 2f, 0f, false, true, 20f, 19f)
            horizontalLineTo(4f)
            arcTo(2f, 2f, 0f, false, true, 2f, 17f)
            verticalLineTo(7f)
            arcTo(2f, 2f, 0f, false, true, 4f, 5f)
            close()
            moveTo(8f, 15f)
            horizontalLineTo(16f)
            moveTo(7f, 10f); horizontalLineTo(7.01f)
            moveTo(12f, 10f); horizontalLineTo(12.01f)
            moveTo(17f, 10f); horizontalLineTo(17.01f)
        }
    }

    val Eye = strokeIcon("Eye") {
        strokePath {
            moveTo(2f, 12f)
            curveTo(7f, 4f, 17f, 4f, 22f, 12f)
            curveTo(17f, 20f, 7f, 20f, 2f, 12f)
            close()
            moveTo(15f, 12f)
            curveTo(15f, 16f, 9f, 16f, 9f, 12f)
            curveTo(9f, 8f, 15f, 8f, 15f, 12f)
        }
    }

    val EyeOff = strokeIcon("EyeOff") {
        strokePath {
            moveTo(3f, 3f)
            lineTo(21f, 21f)
            moveTo(9f, 6.5f)
            curveTo(14f, 5f, 19f, 7.5f, 22f, 12f)
            curveTo(21f, 13.5f, 20f, 14.5f, 19f, 15.5f)
            moveTo(6f, 8f)
            curveTo(4.5f, 9f, 3f, 10.5f, 2f, 12f)
            curveTo(6f, 18f, 12f, 19f, 16.5f, 17.5f)
        }
    }

    val Close: ImageVector = strokeIcon("Close", 2.6f) {
        strokePath(2.6f) {
            moveTo(18f, 6f)
            lineTo(6f, 18f)
            moveTo(6f, 6f)
            lineTo(18f, 18f)
        }
    }

    val Bot: ImageVector = strokeIcon("Bot") {
        strokePath {
            moveTo(12f, 8f)
            verticalLineTo(4f)
            horizontalLineTo(8f)
            moveTo(6f, 8f)
            horizontalLineTo(18f)
            arcTo(2f, 2f, 0f, false, true, 20f, 10f)
            verticalLineTo(18f)
            arcTo(2f, 2f, 0f, false, true, 18f, 20f)
            horizontalLineTo(6f)
            arcTo(2f, 2f, 0f, false, true, 4f, 18f)
            verticalLineTo(10f)
            arcTo(2f, 2f, 0f, false, true, 6f, 8f)
            close()
            moveTo(9f, 14f); verticalLineTo(14.01f)
            moveTo(15f, 14f); verticalLineTo(14.01f)
        }
    }

    val Send: ImageVector = strokeIcon("Send", 2.1f) {
        strokePath(2.1f) {
            moveTo(22f, 2f)
            lineTo(11f, 13f)
            moveTo(22f, 2f)
            lineTo(15f, 22f)
            lineTo(11f, 13f)
            lineTo(2f, 9f)
            close()
        }
    }

    val Sparkles: ImageVector = strokeIcon("Sparkles", 2f) {
        strokePath(2f) {
            moveTo(12f, 3f)
            lineTo(13.8f, 8.2f)
            lineTo(19f, 10f)
            lineTo(13.8f, 11.8f)
            lineTo(12f, 17f)
            lineTo(10.2f, 11.8f)
            lineTo(5f, 10f)
            lineTo(10.2f, 8.2f)
            close()
            moveTo(19f, 16f); verticalLineTo(20f)
            moveTo(17f, 18f); horizontalLineTo(21f)
        }
    }

    val Copy: ImageVector = strokeIcon("Copy", 2f) {
        strokePath(2f) {
            moveTo(9f, 9f)
            horizontalLineTo(19f)
            arcTo(2f, 2f, 0f, false, true, 21f, 11f)
            verticalLineTo(20f)
            arcTo(2f, 2f, 0f, false, true, 19f, 22f)
            horizontalLineTo(9f)
            arcTo(2f, 2f, 0f, false, true, 7f, 20f)
            verticalLineTo(11f)
            arcTo(2f, 2f, 0f, false, true, 9f, 9f)
            close()
            moveTo(5f, 15f)
            horizontalLineTo(4f)
            arcTo(2f, 2f, 0f, false, true, 2f, 13f)
            verticalLineTo(4f)
            arcTo(2f, 2f, 0f, false, true, 4f, 2f)
            horizontalLineTo(13f)
            arcTo(2f, 2f, 0f, false, true, 15f, 4f)
            verticalLineTo(5f)
        }
    }

    val CheckCheck: ImageVector = strokeIcon("CheckCheck", 2.2f) {
        strokePath(2.2f) {
            moveTo(18f, 6f)
            lineTo(7f, 17f)
            lineTo(2f, 12f)
            moveTo(22f, 10f)
            lineTo(14.5f, 17.5f)
            lineTo(13f, 16f)
        }
    }

    val Shield: ImageVector = strokeIcon("Shield", 2f) {
        strokePath(2f) {
            moveTo(12f, 22f)
            curveTo(12f, 22f, 20f, 18f, 20f, 12f)
            verticalLineTo(5f)
            lineTo(12f, 2f)
            lineTo(4f, 5f)
            verticalLineTo(12f)
            curveTo(4f, 18f, 12f, 22f, 12f, 22f)
            close()
        }
    }

    val ShieldAlert: ImageVector = strokeIcon("ShieldAlert", 2.1f) {
        strokePath(2.1f) {
            moveTo(12f, 22f)
            curveTo(12f, 22f, 20f, 18f, 20f, 12f)
            verticalLineTo(5f)
            lineTo(12f, 2f)
            lineTo(4f, 5f)
            verticalLineTo(12f)
            curveTo(4f, 18f, 12f, 22f, 12f, 22f)
            close()
            moveTo(12f, 8f); verticalLineTo(12f)
            moveTo(12f, 16f); verticalLineTo(16.01f)
        }
    }

    val ChevronLeft: ImageVector = strokeIcon("ChevronLeft", 2.2f) {
        strokePath(2.2f) {
            moveTo(15f, 18f)
            lineTo(9f, 12f)
            lineTo(15f, 6f)
        }
    }

    val Clock: ImageVector = strokeIcon("Clock", 2f) {
        strokePath(2f) {
            moveTo(22f, 12f)
            arcTo(10f, 10f, 0f, true, true, 2f, 12f)
            arcTo(10f, 10f, 0f, true, true, 22f, 12f)
            moveTo(12f, 6f); verticalLineTo(12f); lineTo(16f, 14f)
        }
    }

    val Calendar: ImageVector = strokeIcon("Calendar", 2f) {
        strokePath(2f) {
            moveTo(5f, 4f); horizontalLineTo(19f)
            arcTo(2f, 2f, 0f, false, true, 21f, 6f)
            verticalLineTo(20f)
            arcTo(2f, 2f, 0f, false, true, 19f, 22f)
            horizontalLineTo(5f)
            arcTo(2f, 2f, 0f, false, true, 3f, 20f)
            verticalLineTo(6f)
            arcTo(2f, 2f, 0f, false, true, 5f, 4f)
            close()
            moveTo(16f, 2f); verticalLineTo(6f)
            moveTo(8f, 2f); verticalLineTo(6f)
            moveTo(3f, 10f); horizontalLineTo(21f)
        }
    }

    val MapPin: ImageVector = strokeIcon("MapPin", 2f) {
        strokePath(2f) {
            moveTo(20f, 10f)
            curveTo(20f, 16f, 12f, 22f, 12f, 22f)
            curveTo(12f, 22f, 4f, 16f, 4f, 10f)
            arcTo(8f, 8f, 0f, true, true, 20f, 10f)
            close()
            moveTo(15f, 10f)
            arcTo(3f, 3f, 0f, true, true, 9f, 10f)
            arcTo(3f, 3f, 0f, true, true, 15f, 10f)
        }
    }

    val Wind: ImageVector = strokeIcon("Wind", 2f) {
        strokePath(2f) {
            moveTo(17.7f, 7.7f)
            arcTo(2.5f, 2.5f, 0f, true, true, 19.5f, 12f)
            horizontalLineTo(2f)
            moveTo(9.6f, 4.6f)
            arcTo(2f, 2f, 0f, true, true, 11f, 8f)
            horizontalLineTo(2f)
            moveTo(12.6f, 19.4f)
            arcTo(2f, 2f, 0f, true, false, 14f, 16f)
            horizontalLineTo(2f)
        }
    }

    val Thermometer: ImageVector = strokeIcon("Thermometer", 2f) {
        strokePath(2f) {
            moveTo(14f, 14.76f)
            verticalLineTo(3.5f)
            arcTo(2f, 2f, 0f, false, false, 10f, 3.5f)
            verticalLineTo(14.76f)
            arcTo(4f, 4f, 0f, true, false, 14f, 14.76f)
            close()
        }
    }

    val RefreshCw: ImageVector = strokeIcon("RefreshCw", 2f) {
        strokePath(2f) {
            moveTo(21f, 3f); verticalLineTo(8f); horizontalLineTo(16f)
            moveTo(3f, 21f); verticalLineTo(16f); horizontalLineTo(8f)
            moveTo(21f, 8f)
            arcTo(9f, 9f, 0f, false, false, 5.6f, 5.6f)
            lineTo(3f, 8f)
            moveTo(3f, 16f)
            arcTo(9f, 9f, 0f, false, false, 18.4f, 18.4f)
            lineTo(21f, 16f)
        }
    }

    val LogOut: ImageVector = strokeIcon("LogOut", 2f) {
        strokePath(2f) {
            moveTo(9f, 21f); horizontalLineTo(5f)
            arcTo(2f, 2f, 0f, false, true, 3f, 19f)
            verticalLineTo(5f)
            arcTo(2f, 2f, 0f, false, true, 5f, 3f)
            horizontalLineTo(9f)
            moveTo(16f, 17f); lineTo(21f, 12f); lineTo(16f, 7f)
            moveTo(21f, 12f); horizontalLineTo(9f)
        }
    }

    val RotateCcw: ImageVector = strokeIcon("RotateCcw", 2f) {
        strokePath(2f) {
            moveTo(3f, 12f)
            arcTo(9f, 9f, 0f, true, false, 9f, 3.3f)
            lineTo(3f, 8f)
            moveTo(3f, 3f); verticalLineTo(8f); horizontalLineTo(8f)
        }
    }

    val VolumeOff: ImageVector = strokeIcon("VolumeOff", 2f) {
        strokePath(2f) {
            moveTo(11f, 5f); lineTo(6f, 9f); horizontalLineTo(2f); verticalLineTo(15f); horizontalLineTo(6f); lineTo(11f, 19f); close()
            moveTo(22f, 9f); lineTo(16f, 15f)
            moveTo(16f, 9f); lineTo(22f, 15f)
        }
    }

    val StopSquare: ImageVector = ImageVector.Builder(
        name = "StopSquare",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(7f, 7f); horizontalLineTo(17f); verticalLineTo(17f); horizontalLineTo(7f); close()
        }
    }.build()
}
