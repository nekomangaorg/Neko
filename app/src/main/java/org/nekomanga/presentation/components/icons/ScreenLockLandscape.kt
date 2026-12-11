package org.nekomanga.presentation.components.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

val ScreenLockLandscape: ImageVector by
    lazy(LazyThreadSafetyMode.PUBLICATION) {
        ImageVector.Builder(
                name = "ScreenLockLandscape",
                defaultWidth = 24.dp,
                defaultHeight = 24.dp,
                viewportWidth = 24f,
                viewportHeight = 24f,
            )
            .apply {
                path(fill = SolidColor(Color.Black)) {
                    moveTo(21f, 5f)
                    lineTo(3f, 5f)
                    curveToRelative(-1.1f, 0f, -2f, 0.9f, -2f, 2f)
                    verticalLineToRelative(10f)
                    curveToRelative(0f, 1.1f, 0.9f, 2f, 2f, 2f)
                    horizontalLineToRelative(18f)
                    curveToRelative(1.1f, 0f, 2f, -0.9f, 2f, -2f)
                    lineTo(23f, 7f)
                    curveToRelative(0f, -1.1f, -0.9f, -2f, -2f, -2f)
                    close()
                    moveTo(19f, 17f)
                    lineTo(5f, 17f)
                    lineTo(5f, 7f)
                    horizontalLineToRelative(14f)
                    verticalLineToRelative(10f)
                    close()
                    moveTo(10f, 16f)
                    horizontalLineToRelative(4f)
                    curveToRelative(0.55f, 0f, 1f, -0.45f, 1f, -1f)
                    verticalLineToRelative(-3f)
                    curveToRelative(0f, -0.55f, -0.45f, -1f, -1f, -1f)
                    verticalLineToRelative(-1f)
                    curveToRelative(0f, -1.11f, -0.9f, -2f, -2f, -2f)
                    curveToRelative(-1.11f, 0f, -2f, 0.9f, -2f, 2f)
                    verticalLineToRelative(1f)
                    curveToRelative(-0.55f, 0f, -1f, 0.45f, -1f, 1f)
                    verticalLineToRelative(3f)
                    curveToRelative(0f, 0.55f, 0.45f, 1f, 1f, 1f)
                    close()
                    moveTo(10.8f, 10f)
                    curveToRelative(0f, -0.66f, 0.54f, -1.2f, 1.2f, -1.2f)
                    curveToRelative(0.66f, 0f, 1.2f, 0.54f, 1.2f, 1.2f)
                    verticalLineToRelative(1f)
                    horizontalLineToRelative(-2.4f)
                    verticalLineToRelative(-1f)
                    close()
                }
            }
            .build()
    }
