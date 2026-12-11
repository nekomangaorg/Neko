package org.nekomanga.presentation.components.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

val SettingsOutline: ImageVector by
    lazy(LazyThreadSafetyMode.NONE) {
        ImageVector.Builder(
                name = "SettingsOutline",
                defaultWidth = 24.dp,
                defaultHeight = 24.dp,
                viewportWidth = 24f,
                viewportHeight = 24f,
            )
            .apply {
                path(fill = SolidColor(Color.White)) {
                    moveTo(12f, 9f)
                    curveToRelative(-1.7f, 0f, -3f, 1.3f, -3f, 3f)
                    reflectiveCurveToRelative(1.3f, 3f, 3f, 3f)
                    reflectiveCurveToRelative(3f, -1.3f, 3f, -3f)
                    reflectiveCurveTo(13.7f, 9f, 12f, 9f)
                    moveTo(10f, 22f)
                    curveToRelative(-0.2f, 0f, -0.5f, -0.2f, -0.5f, -0.4f)
                    lineToRelative(-0.4f, -2.6f)
                    curveToRelative(-0.6f, -0.2f, -1.2f, -0.6f, -1.7f, -1f)
                    lineToRelative(-2.5f, 1f)
                    curveToRelative(-0.2f, 0.1f, -0.5f, 0f, -0.6f, -0.2f)
                    lineToRelative(-2f, -3.5f)
                    curveToRelative(-0.1f, -0.2f, -0.1f, -0.5f, 0.1f, -0.6f)
                    lineTo(4.6f, 13f)
                    lineToRelative(-0.1f, -1f)
                    lineToRelative(0.1f, -1f)
                    lineTo(2.5f, 9.4f)
                    curveTo(2.3f, 9.2f, 2.2f, 8.9f, 2.3f, 8.7f)
                    lineToRelative(2f, -3.5f)
                    curveTo(4.5f, 5.1f, 4.7f, 5f, 4.9f, 5.1f)
                    lineToRelative(2.5f, 1f)
                    curveToRelative(0.5f, -0.4f, 1.1f, -0.7f, 1.7f, -1f)
                    lineToRelative(0.4f, -2.7f)
                    curveTo(9.5f, 2.2f, 9.8f, 2f, 10f, 2f)
                    horizontalLineToRelative(4f)
                    curveToRelative(0.2f, 0f, 0.5f, 0.2f, 0.5f, 0.4f)
                    lineToRelative(0.4f, 2.7f)
                    curveToRelative(0.6f, 0.2f, 1.2f, 0.6f, 1.7f, 1f)
                    lineToRelative(2.5f, -1f)
                    curveToRelative(0.2f, -0.1f, 0.5f, 0f, 0.6f, 0.2f)
                    lineToRelative(2f, 3.5f)
                    curveToRelative(0.1f, 0.2f, 0.1f, 0.5f, -0.1f, 0.6f)
                    lineTo(19.4f, 11f)
                    lineToRelative(0.1f, 1f)
                    lineToRelative(-0.1f, 1f)
                    lineToRelative(2.1f, 1.6f)
                    curveToRelative(0.2f, 0.1f, 0.2f, 0.4f, 0.1f, 0.6f)
                    lineToRelative(-2f, 3.5f)
                    curveTo(19.5f, 19f, 19.3f, 19f, 19f, 19f)
                    lineToRelative(-2.5f, -1f)
                    curveToRelative(-0.5f, 0.4f, -1.1f, 0.7f, -1.7f, 1f)
                    lineToRelative(-0.4f, 2.6f)
                    curveToRelative(0f, 0.2f, -0.2f, 0.4f, -0.5f, 0.4f)
                    horizontalLineTo(10f)
                    moveTo(11.2f, 4f)
                    lineToRelative(-0.4f, 2.6f)
                    curveToRelative(-1.2f, 0.2f, -2.3f, 0.9f, -3f, 1.8f)
                    lineToRelative(-2.4f, -1f)
                    lineTo(4.7f, 8.6f)
                    lineToRelative(2.1f, 1.6f)
                    curveToRelative(-0.4f, 1.2f, -0.4f, 2.4f, 0f, 3.6f)
                    lineToRelative(-2.1f, 1.6f)
                    lineToRelative(0.8f, 1.3f)
                    lineToRelative(2.4f, -1f)
                    curveToRelative(0.8f, 0.9f, 1.8f, 1.5f, 3f, 1.8f)
                    lineToRelative(0.4f, 2.6f)
                    horizontalLineToRelative(1.5f)
                    lineToRelative(0.4f, -2.6f)
                    curveToRelative(1.2f, -0.2f, 2.2f, -0.9f, 3f, -1.8f)
                    lineToRelative(2.4f, 1f)
                    lineToRelative(0.8f, -1.3f)
                    lineToRelative(-2.1f, -1.5f)
                    curveToRelative(0.4f, -1.2f, 0.4f, -2.4f, 0f, -3.6f)
                    lineToRelative(2.1f, -1.6f)
                    lineToRelative(-0.8f, -1.3f)
                    lineToRelative(-2.4f, 1f)
                    curveToRelative(-0.8f, -0.9f, -1.8f, -1.5f, -3f, -1.8f)
                    lineTo(12.8f, 4f)
                    horizontalLineTo(11.2f)
                    close()
                }
            }
            .build()
    }
