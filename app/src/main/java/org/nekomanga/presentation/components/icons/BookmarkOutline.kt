package org.nekomanga.presentation.components.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

val BookmarkOutline: ImageVector by
    lazy(LazyThreadSafetyMode.NONE) {
        ImageVector.Builder(
                name = "BookmarkOutline",
                defaultWidth = 24.dp,
                defaultHeight = 24.dp,
                viewportWidth = 24f,
                viewportHeight = 24f,
            )
            .apply {
                path(fill = SolidColor(Color.Black)) {
                    moveTo(17f, 3f)
                    lineTo(7f, 3f)
                    curveToRelative(-1.1f, 0f, -1.99f, 0.9f, -1.99f, 2f)
                    lineTo(5f, 21f)
                    lineToRelative(7f, -3f)
                    lineToRelative(7f, 3f)
                    lineTo(19f, 5f)
                    curveToRelative(0f, -1.1f, -0.9f, -2f, -2f, -2f)
                    close()
                    moveTo(17f, 18f)
                    lineToRelative(-5f, -2.18f)
                    lineTo(7f, 18f)
                    lineTo(7f, 5f)
                    horizontalLineToRelative(10f)
                    verticalLineToRelative(13f)
                    close()
                }
            }
            .build()
    }
