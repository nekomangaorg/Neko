package org.nekomanga.presentation.components.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

val FormatListNumbered: ImageVector by
    lazy(LazyThreadSafetyMode.NONE) {
        ImageVector.Builder(
                name = "FormatListNumbered",
                defaultWidth = 24.dp,
                defaultHeight = 24.dp,
                viewportWidth = 24f,
                viewportHeight = 24f,
            )
            .apply {
                path(fill = SolidColor(Color.Black)) {
                    moveTo(2f, 17f)
                    horizontalLineToRelative(2f)
                    verticalLineToRelative(0.5f)
                    lineTo(3f, 17.5f)
                    verticalLineToRelative(1f)
                    horizontalLineToRelative(1f)
                    verticalLineToRelative(0.5f)
                    lineTo(2f, 19f)
                    verticalLineToRelative(1f)
                    horizontalLineToRelative(3f)
                    verticalLineToRelative(-4f)
                    lineTo(2f, 16f)
                    verticalLineToRelative(1f)
                    close()
                    moveTo(3f, 8f)
                    horizontalLineToRelative(1f)
                    lineTo(4f, 4f)
                    lineTo(2f, 4f)
                    verticalLineToRelative(1f)
                    horizontalLineToRelative(1f)
                    verticalLineToRelative(3f)
                    close()
                    moveTo(2f, 11f)
                    horizontalLineToRelative(1.8f)
                    lineTo(2f, 13.1f)
                    verticalLineToRelative(0.9f)
                    horizontalLineToRelative(3f)
                    verticalLineToRelative(-1f)
                    lineTo(3.2f, 13f)
                    lineTo(5f, 10.9f)
                    lineTo(5f, 10f)
                    lineTo(2f, 10f)
                    verticalLineToRelative(1f)
                    close()
                    moveTo(7f, 5f)
                    verticalLineToRelative(2f)
                    horizontalLineToRelative(14f)
                    lineTo(21f, 5f)
                    lineTo(7f, 5f)
                    close()
                    moveTo(7f, 19f)
                    horizontalLineToRelative(14f)
                    verticalLineToRelative(-2f)
                    lineTo(7f, 17f)
                    verticalLineToRelative(2f)
                    close()
                    moveTo(7f, 13f)
                    horizontalLineToRelative(14f)
                    verticalLineToRelative(-2f)
                    lineTo(7f, 11f)
                    verticalLineToRelative(2f)
                    close()
                }
            }
            .build()
    }
