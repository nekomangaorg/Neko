package org.nekomanga.presentation.components.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

val SinglePage: ImageVector by
    lazy(LazyThreadSafetyMode.NONE) {
        ImageVector.Builder(
                name = "SinglePage",
                defaultWidth = 24.dp,
                defaultHeight = 24.dp,
                viewportWidth = 24f,
                viewportHeight = 24f,
                autoMirror = true,
            )
            .apply {
                path(fill = SolidColor(Color.White)) {
                    moveTo(19f, 3f)
                    lineTo(5f, 3f)
                    curveToRelative(-1.1f, 0f, -2f, 0.9f, -2f, 2f)
                    verticalLineToRelative(14f)
                    curveToRelative(0f, 1.1f, 0.9f, 2f, 2f, 2f)
                    horizontalLineToRelative(14f)
                    curveToRelative(1.1f, 0f, 2f, -0.9f, 2f, -2f)
                    lineTo(21f, 5f)
                    curveToRelative(0f, -1.1f, -0.9f, -2f, -2f, -2f)
                    close()
                    moveTo(14f, 17f)
                    lineTo(7f, 17f)
                    verticalLineToRelative(-2f)
                    horizontalLineToRelative(7f)
                    verticalLineToRelative(2f)
                    close()
                    moveTo(17f, 13f)
                    lineTo(7f, 13f)
                    verticalLineToRelative(-2f)
                    horizontalLineToRelative(10f)
                    verticalLineToRelative(2f)
                    close()
                    moveTo(17f, 9f)
                    lineTo(7f, 9f)
                    lineTo(7f, 7f)
                    horizontalLineToRelative(10f)
                    verticalLineToRelative(2f)
                    close()
                }
            }
            .build()
    }
