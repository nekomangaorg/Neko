package org.nekomanga.presentation.components.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

val Toonily: ImageVector by
    lazy(LazyThreadSafetyMode.NONE) {
        ImageVector.Builder(
                name = "Toonily",
                defaultWidth = 64.dp,
                defaultHeight = 64.dp,
                viewportWidth = 512f,
                viewportHeight = 512f,
            )
            .apply {
                path(fill = SolidColor(Color(0xFFF8FAF9))) {
                    moveTo(-0f, 257.53f)
                    lineTo(-0f, 1.53f)
                    lineToRelative(256f, 0f)
                    lineToRelative(256f, 0f)
                    lineToRelative(0f, 256f)
                    lineToRelative(0f, 256f)
                    lineToRelative(-256f, 0f)
                    lineToRelative(-256f, 0f)
                    lineToRelative(0f, -256f)
                    close()
                }
                path(fill = SolidColor(Color(0xFF438760))) {
                    moveTo(-0f, 257.53f)
                    lineTo(-0f, 1.53f)
                    lineToRelative(256f, 0f)
                    lineToRelative(256f, 0f)
                    lineToRelative(0f, 256f)
                    lineToRelative(0f, 256f)
                    lineToRelative(-256f, 0f)
                    lineTo(-0f, 513.53f)
                    lineTo(-0f, 257.53f)
                    close()
                    moveTo(289.25f, 289.28f)
                    lineTo(289.5f, 143.03f)
                    lineTo(326f, 142.49f)
                    curveToRelative(35.12f, -0.52f, 36.72f, -0.63f, 42.32f, -2.85f)
                    curveToRelative(11.98f, -4.75f, 23.04f, -15.8f, 27.01f, -26.97f)
                    curveToRelative(2.23f, -6.29f, 3.48f, -29.46f, 1.7f, -31.6f)
                    curveTo(395.9f, 79.7f, 382.21f, 79.53f, 274.09f, 79.53f)
                    curveTo(141.23f, 79.53f, 146.7f, 79.31f, 135.75f, 85.27f)
                    curveToRelative(-6.85f, 3.73f, -15.08f, 12.93f, -17.86f, 19.98f)
                    curveToRelative(-1.93f, 4.9f, -2.34f, 8.11f, -2.67f, 21.03f)
                    curveToRelative(-0.22f, 8.39f, -0.24f, 15.35f, -0.05f, 15.48f)
                    curveToRelative(0.19f, 0.12f, 23.29f, 0.46f, 51.34f, 0.75f)
                    lineToRelative(51f, 0.52f)
                    lineToRelative(0.5f, 130f)
                    lineToRelative(0.5f, 130f)
                    lineToRelative(2.19f, 5.73f)
                    curveToRelative(4.23f, 11.08f, 11.06f, 18.54f, 20.98f, 22.96f)
                    curveToRelative(7.49f, 3.33f, 9.59f, 3.6f, 29.08f, 3.71f)
                    lineTo(288.99f, 435.53f)
                    lineTo(289.25f, 289.28f)
                    close()
                }
            }
            .build()
    }
