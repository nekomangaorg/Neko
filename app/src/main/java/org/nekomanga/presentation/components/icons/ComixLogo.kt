package org.nekomanga.presentation.components.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

val ComixLogo: ImageVector by
    lazy(LazyThreadSafetyMode.NONE) {
        ImageVector.Builder(
                name = "ComixLogo",
                defaultWidth = 61.99.dp,
                defaultHeight = 64.dp,
                viewportWidth = 133.97f,
                viewportHeight = 138.31f,
            )
            .apply {
                path(fill = SolidColor(Color(0xFF292F31))) {
                    moveTo(4.61f, 1.57f)
                    horizontalLineToRelative(124.74f)
                    verticalLineToRelative(135.18f)
                    horizontalLineToRelative(-124.74f)
                    close()
                }
                path(fill = SolidColor(Color(0xFF292F31))) {
                    moveTo(0f, 0f)
                    horizontalLineToRelative(133.97f)
                    verticalLineToRelative(138.31f)
                    horizontalLineToRelative(-133.97f)
                    close()
                }
                path(fill = SolidColor(Color(0xFF63E9FD))) {
                    moveToRelative(84.16f, 69.4f)
                    lineToRelative(29.59f, 34.03f)
                    lineToRelative(-29.48f, 5f)
                    lineToRelative(-17.4f, -20.82f)
                    lineToRelative(-38.8f, 27.3f)
                    lineToRelative(39.49f, -38.51f)
                    lineToRelative(20.8f, 23.99f)
                    lineToRelative(9.9f, -2.23f)
                    lineToRelative(-24.65f, -28.77f)
                    lineToRelative(56.22f, -58.25f)
                    lineToRelative(-45.68f, 58.26f)
                    close()
                    moveTo(60.37f, 68.9f)
                    lineTo(37.19f, 41.67f)
                    horizontalLineToRelative(11.25f)
                    lineToRelative(17.99f, 20.22f)
                    lineToRelative(30.28f, -32.03f)
                    lineToRelative(-29.58f, 20.82f)
                    lineToRelative(-13.67f, -15.82f)
                    horizontalLineToRelative(-33.23f)
                    lineToRelative(29.58f, 34.03f)
                    lineToRelative(-45.67f, 58.27f)
                    close()
                }
            }
            .build()
    }
