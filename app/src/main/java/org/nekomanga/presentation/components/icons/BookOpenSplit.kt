package org.nekomanga.presentation.components.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

val BookOpenSplit: ImageVector by
    lazy(LazyThreadSafetyMode.NONE) {
        ImageVector.Builder(
                name = "BookOpenSplit",
                defaultWidth = 24.dp,
                defaultHeight = 24.dp,
                viewportWidth = 24f,
                viewportHeight = 24f,
            )
            .apply {
                path(fill = SolidColor(Color.Black)) {
                    moveTo(13.9f, 12f)
                    horizontalLineToRelative(6.5f)
                    verticalLineToRelative(1.4f)
                    horizontalLineToRelative(-6.5f)
                    moveTo(13.9f, 9.7f)
                    horizontalLineToRelative(6.5f)
                    verticalLineToRelative(1.4f)
                    horizontalLineToRelative(-6.5f)
                    moveTo(13.9f, 14.4f)
                    horizontalLineToRelative(6.5f)
                    verticalLineToRelative(1.4f)
                    horizontalLineToRelative(-6.5f)
                    moveTo(21.3f, 4.6f)
                    horizontalLineTo(13f)
                    lineToRelative(0.6f, 1f)
                    lineTo(13f, 6.5f)
                    verticalLineToRelative(12.1f)
                    lineToRelative(0.6f, 0.9f)
                    lineTo(13f, 20.4f)
                    horizontalLineToRelative(8.4f)
                    curveToRelative(1f, 0f, 1.9f, -0.8f, 1.9f, -1.9f)
                    verticalLineTo(6.5f)
                    curveTo(23.2f, 5.4f, 22.3f, 4.6f, 21.3f, 4.6f)
                    moveTo(21.3f, 18.5f)
                    horizontalLineTo(13f)
                    verticalLineTo(6.5f)
                    horizontalLineToRelative(8.4f)
                    moveTo(7.3f, 4.6f)
                    horizontalLineTo(3f)
                    curveToRelative(-1f, 0f, -1.9f, 0.8f, -1.9f, 1.9f)
                    verticalLineToRelative(12.1f)
                    curveToRelative(0f, 1f, 0.8f, 1.9f, 1.9f, 1.9f)
                    horizontalLineToRelative(8.4f)
                    lineToRelative(-1.1f, -1.9f)
                    lineToRelative(1.1f, -2.2f)
                    lineToRelative(-1f, -1.8f)
                    lineToRelative(1f, -2f)
                    lineToRelative(-0.9f, -2.2f)
                    lineToRelative(0.9f, -1.8f)
                    lineToRelative(-0.9f, -2f)
                    lineToRelative(0.9f, -1.9f)
                }
            }
            .build()
    }
