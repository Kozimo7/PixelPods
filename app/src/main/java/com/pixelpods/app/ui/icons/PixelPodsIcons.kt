package com.pixelpods.app.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Compact hand-authored 24dp Material-style vector icon set so PixelPods avoids
 * bundling the multi-megabyte material-icons-extended artifact.
 */
object PixelPodsIcons {

    private fun icon(name: String, block: ImageVector.Builder.() -> Unit): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply(block).build()

    private fun ImageVector.Builder.strokePath(
        strokeWidth: Float = 1.8f,
        block: PathBuilder.() -> Unit,
    ) {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = strokeWidth,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = block,
        )
    }

    val EarbudLeft: ImageVector by lazy {
        icon("EarbudLeft") {
            strokePath {
                moveTo(9f, 4f)
                curveTo(6.2f, 4f, 4.5f, 6f, 4.5f, 8.5f)
                curveTo(4.5f, 11f, 6.2f, 12.6f, 8.8f, 12.6f)
                horizontalLineTo(10.5f)
                verticalLineTo(19.5f)
                curveTo(10.5f, 20.3f, 11.2f, 21f, 12f, 21f)
                curveTo(12.8f, 21f, 13.5f, 20.3f, 13.5f, 19.5f)
                verticalLineTo(8.5f)
                curveTo(13.5f, 5.9f, 11.6f, 4f, 9f, 4f)
                close()
            }
        }
    }

    val EarbudRight: ImageVector by lazy {
        icon("EarbudRight") {
            strokePath {
                moveTo(15f, 4f)
                curveTo(17.8f, 4f, 19.5f, 6f, 19.5f, 8.5f)
                curveTo(19.5f, 11f, 17.8f, 12.6f, 15.2f, 12.6f)
                horizontalLineTo(13.5f)
                verticalLineTo(19.5f)
                curveTo(13.5f, 20.3f, 12.8f, 21f, 12f, 21f)
                curveTo(11.2f, 21f, 10.5f, 20.3f, 10.5f, 19.5f)
                verticalLineTo(8.5f)
                curveTo(10.5f, 5.9f, 12.4f, 4f, 15f, 4f)
                close()
            }
        }
    }

    val ChargingCase: ImageVector by lazy {
        icon("ChargingCase") {
            strokePath {
                moveTo(4f, 8f)
                curveTo(4f, 5.8f, 5.8f, 4f, 8f, 4f)
                horizontalLineTo(16f)
                curveTo(18.2f, 4f, 20f, 5.8f, 20f, 8f)
                verticalLineTo(16f)
                curveTo(20f, 18.2f, 18.2f, 20f, 16f, 20f)
                horizontalLineTo(8f)
                curveTo(5.8f, 20f, 4f, 18.2f, 4f, 16f)
                close()
                moveTo(4f, 10f)
                horizontalLineTo(20f)
                moveTo(10f, 14f)
                horizontalLineTo(14f)
            }
        }
    }

    val ChargingCaseOpen: ImageVector by lazy {
        icon("ChargingCaseOpen") {
            strokePath {
                // Lower charging case body
                moveTo(4f, 12f)
                horizontalLineTo(20f)
                verticalLineTo(16.5f)
                curveTo(20f, 18.7f, 18.2f, 20.5f, 16f, 20.5f)
                horizontalLineTo(8f)
                curveTo(5.8f, 20.5f, 4f, 18.7f, 4f, 16.5f)
                close()
                moveTo(10f, 16.2f)
                horizontalLineTo(14f)

                // Popped-open lid hinged on the left
                moveTo(4.5f, 11.1f)
                lineTo(4.0f, 9.3f)
                curveTo(3.6f, 7.9f, 4.5f, 6.6f, 5.8f, 6.2f)
                lineTo(15.5f, 3.6f)
                curveTo(16.8f, 3.3f, 18.1f, 4.1f, 18.5f, 5.4f)
                lineTo(19.0f, 7.2f)
                close()
            }
        }
    }

    val AncOn: ImageVector by lazy {
        icon("AncOn") {
            strokePath {
                moveTo(12f, 4f)
                arcTo(8f, 8f, 0f, false, false, 4f, 12f)
                arcTo(8f, 8f, 0f, false, false, 12f, 20f)
                arcTo(8f, 8f, 0f, false, false, 20f, 12f)
                arcTo(8f, 8f, 0f, false, false, 12f, 4f)
                close()
                moveTo(12f, 8.5f)
                verticalLineTo(15.5f)
                moveTo(8.5f, 12f)
                horizontalLineTo(15.5f)
            }
        }
    }

    val Transparency: ImageVector by lazy {
        icon("Transparency") {
            strokePath {
                moveTo(12f, 9f)
                arcTo(3f, 3f, 0f, false, false, 9f, 12f)
                arcTo(3f, 3f, 0f, false, false, 12f, 15f)
                arcTo(3f, 3f, 0f, false, false, 15f, 12f)
                arcTo(3f, 3f, 0f, false, false, 12f, 9f)
                close()
                moveTo(5.5f, 7.5f)
                curveTo(3.8f, 9.8f, 3.8f, 14.2f, 5.5f, 16.5f)
                moveTo(18.5f, 7.5f)
                curveTo(20.2f, 9.8f, 20.2f, 14.2f, 18.5f, 16.5f)
            }
        }
    }

    val AdaptiveAudio: ImageVector by lazy {
        icon("AdaptiveAudio") {
            strokePath {
                moveTo(4f, 13f)
                verticalLineTo(11f)
                moveTo(8f, 16f)
                verticalLineTo(8f)
                moveTo(12f, 19f)
                verticalLineTo(5f)
                moveTo(16f, 16f)
                verticalLineTo(8f)
                moveTo(20f, 13f)
                verticalLineTo(11f)
            }
        }
    }

    val NoiseOff: ImageVector by lazy {
        icon("NoiseOff") {
            strokePath {
                moveTo(12f, 4f)
                arcTo(8f, 8f, 0f, false, false, 4f, 12f)
                arcTo(8f, 8f, 0f, false, false, 12f, 20f)
                arcTo(8f, 8f, 0f, false, false, 20f, 12f)
                arcTo(8f, 8f, 0f, false, false, 12f, 4f)
                close()
                moveTo(7f, 17f)
                lineTo(17f, 7f)
            }
        }
    }

    val Bolt: ImageVector by lazy {
        icon("Bolt") {
            path(fill = SolidColor(Color.Black)) {
                moveTo(13f, 2f)
                lineTo(5f, 13.5f)
                horizontalLineTo(11f)
                lineTo(10f, 22f)
                lineTo(19f, 10.5f)
                horizontalLineTo(13f)
                close()
            }
        }
    }

    val Bluetooth: ImageVector by lazy {
        icon("Bluetooth") {
            strokePath {
                moveTo(7f, 7f)
                lineTo(17f, 17f)
                lineTo(12f, 21f)
                verticalLineTo(3f)
                lineTo(17f, 7f)
                lineTo(7f, 17f)
            }
        }
    }

    val Terminal: ImageVector by lazy {
        icon("Terminal") {
            strokePath {
                moveTo(4f, 6f)
                horizontalLineTo(20f)
                verticalLineTo(18f)
                horizontalLineTo(4f)
                close()
                moveTo(8f, 10f)
                lineTo(11f, 12.5f)
                lineTo(8f, 15f)
                moveTo(13f, 15f)
                horizontalLineTo(16f)
            }
        }
    }

    val Tune: ImageVector by lazy {
        icon("Tune") {
            strokePath {
                moveTo(4f, 7f)
                horizontalLineTo(11f)
                moveTo(15f, 7f)
                horizontalLineTo(20f)
                moveTo(13f, 5f)
                verticalLineTo(9f)
                moveTo(4f, 17f)
                horizontalLineTo(9f)
                moveTo(13f, 17f)
                horizontalLineTo(20f)
                moveTo(11f, 15f)
                verticalLineTo(19f)
                moveTo(4f, 12f)
                horizontalLineTo(14f)
                moveTo(18f, 12f)
                horizontalLineTo(20f)
                moveTo(16f, 10f)
                verticalLineTo(14f)
            }
        }
    }

    val ArrowBack: ImageVector by lazy {
        icon("ArrowBack") {
            strokePath(strokeWidth = 2f) {
                moveTo(19f, 12f)
                horizontalLineTo(5f)
                moveTo(11f, 18f)
                lineTo(5f, 12f)
                lineTo(11f, 6f)
            }
        }
    }

    val ChevronRight: ImageVector by lazy {
        icon("ChevronRight") {
            strokePath(strokeWidth = 2f) {
                moveTo(9f, 6f)
                lineTo(15f, 12f)
                lineTo(9f, 18f)
            }
        }
    }

    val Copy: ImageVector by lazy {
        icon("Copy") {
            strokePath {
                moveTo(9f, 9f)
                horizontalLineTo(19f)
                verticalLineTo(19f)
                horizontalLineTo(9f)
                close()
                moveTo(5f, 15f)
                verticalLineTo(5f)
                horizontalLineTo(15f)
            }
        }
    }

    val Refresh: ImageVector by lazy {
        icon("Refresh") {
            strokePath {
                moveTo(19f, 12f)
                arcTo(7f, 7f, 0f, true, true, 17f, 7f)
                moveTo(19f, 4f)
                verticalLineTo(8f)
                horizontalLineTo(15f)
            }
        }
    }

    val ShieldCheck: ImageVector by lazy {
        icon("ShieldCheck") {
            strokePath {
                moveTo(12f, 3f)
                lineTo(19f, 6f)
                verticalLineTo(11.5f)
                curveTo(19f, 16f, 16f, 19.5f, 12f, 21f)
                curveTo(8f, 19.5f, 5f, 16f, 5f, 11.5f)
                verticalLineTo(6f)
                close()
                moveTo(9.5f, 12f)
                lineTo(11.3f, 13.8f)
                lineTo(14.8f, 10.3f)
            }
        }
    }

    val TouchApp: ImageVector by lazy {
        icon("TouchApp") {
            strokePath {
                moveTo(12f, 11f)
                verticalLineTo(5.5f)
                curveTo(12f, 4.4f, 12.9f, 3.5f, 14f, 3.5f)
                curveTo(15.1f, 3.5f, 16f, 4.4f, 16f, 5.5f)
                verticalLineTo(12f)
                moveTo(16f, 10.5f)
                curveTo(16f, 9.7f, 16.7f, 9f, 17.5f, 9f)
                curveTo(18.3f, 9f, 19f, 9.7f, 19f, 10.5f)
                verticalLineTo(16f)
                curveTo(19f, 18.8f, 16.8f, 21f, 14f, 21f)
                horizontalLineTo(11.5f)
                curveTo(9.8f, 21f, 8.2f, 20f, 7.4f, 18.5f)
                lineTo(5.5f, 14.8f)
                curveTo(5.1f, 14f, 5.5f, 13.1f, 6.3f, 12.8f)
                curveTo(7f, 12.5f, 7.8f, 12.9f, 8.2f, 13.6f)
                lineTo(9.5f, 15.5f)
                verticalLineTo(11f)
            }
        }
    }

    val VolumeUp: ImageVector by lazy {
        icon("VolumeUp") {
            strokePath {
                moveTo(4f, 10f)
                horizontalLineTo(8f)
                lineTo(13f, 5.5f)
                verticalLineTo(18.5f)
                lineTo(8f, 14f)
                horizontalLineTo(4f)
                close()
                moveTo(16.5f, 9f)
                curveTo(17.8f, 10.5f, 17.8f, 13.5f, 16.5f, 15f)
                moveTo(19f, 6.5f)
                curveTo(21.2f, 9.5f, 21.2f, 14.5f, 19f, 17.5f)
            }
        }
    }

    val Mic: ImageVector by lazy {
        icon("Mic") {
            strokePath {
                moveTo(12f, 4f)
                curveTo(10.3f, 4f, 9f, 5.3f, 9f, 7f)
                verticalLineTo(11f)
                curveTo(9f, 12.7f, 10.3f, 14f, 12f, 14f)
                curveTo(13.7f, 14f, 15f, 12.7f, 15f, 11f)
                verticalLineTo(7f)
                curveTo(15f, 5.3f, 13.7f, 4f, 12f, 4f)
                close()
                moveTo(6f, 11f)
                curveTo(6f, 14.3f, 8.7f, 17f, 12f, 17f)
                curveTo(15.3f, 17f, 18f, 14.3f, 18f, 11f)
                moveTo(12f, 17f)
                verticalLineTo(20.5f)
                moveTo(9f, 20.5f)
                horizontalLineTo(15f)
            }
        }
    }

    val Edit: ImageVector by lazy {
        icon("Edit") {
            strokePath {
                moveTo(4f, 16.5f)
                verticalLineTo(20f)
                horizontalLineTo(7.5f)
                lineTo(18.5f, 9f)
                lineTo(15f, 5.5f)
                close()
                moveTo(13.2f, 7.3f)
                lineTo(16.7f, 10.8f)
            }
        }
    }

    val Close: ImageVector by lazy {
        icon("Close") {
            strokePath(strokeWidth = 2f) {
                moveTo(6f, 6f)
                lineTo(18f, 18f)
                moveTo(18f, 6f)
                lineTo(6f, 18f)
            }
        }
    }
}
