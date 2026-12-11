package org.nekomanga.presentation.components.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

val ScreenLockPortrait: ImageVector by
    lazy(LazyThreadSafetyMode.PUBLICATION) {
        ImageVector.Builder(
                name = "ScreenLockPortrait",
                defaultWidth = 24.dp,
                defaultHeight = 24.dp,
                viewportWidth = 24f,
                viewportHeight = 24f,
            )
            .apply {
                path(fill = SolidColor(Color.Black)) {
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
                    moveTo(17f, 1f)
                    lineTo(7f, 1f)
                    curveToRelative(-1.1f, 0f, -2f, 0.9f, -2f, 2f)
                    verticalLineToRelative(18f)
                    curveToRelative(0f, 1.1f, 0.9f, 2f, 2f, 2f)
                    horizontalLineToRelative(10f)
                    curveToRelative(1.1f, 0f, 2f, -0.9f, 2f, -2f)
                    lineTo(19f, 3f)
                    curveToRelative(0f, -1.1f, -0.9f, -2f, -2f, -2f)
                    close()
                    moveTo(17f, 19f)
                    lineTo(7f, 19f)
                    lineTo(7f, 5f)
                    horizontalLineToRelative(10f)
                    verticalLineToRelative(14f)
                    close()
                }
            }
            .build()
    }
