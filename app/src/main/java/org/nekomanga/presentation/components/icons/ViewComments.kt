package org.nekomanga.presentation.components.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

val ViewComments: ImageVector by
    lazy(LazyThreadSafetyMode.NONE) {
        ImageVector.Builder(
                name = "ViewComments",
                defaultWidth = 24.dp,
                defaultHeight = 24.dp,
                viewportWidth = 24f,
                viewportHeight = 24f,
            )
            .apply {
                path(fill = SolidColor(Color.Black)) {
                    moveTo(9f, 22f)
                    arcTo(1f, 1f, 0f, isMoreThanHalf = false, isPositiveArc = true, 8f, 21f)
                    verticalLineTo(18f)
                    horizontalLineTo(4f)
                    arcTo(2f, 2f, 0f, isMoreThanHalf = false, isPositiveArc = true, 2f, 16f)
                    verticalLineTo(4f)
                    curveTo(2f, 2.89f, 2.9f, 2f, 4f, 2f)
                    horizontalLineTo(20f)
                    arcTo(2f, 2f, 0f, isMoreThanHalf = false, isPositiveArc = true, 22f, 4f)
                    verticalLineTo(16f)
                    arcTo(2f, 2f, 0f, isMoreThanHalf = false, isPositiveArc = true, 20f, 18f)
                    horizontalLineTo(13.9f)
                    lineTo(10.2f, 21.71f)
                    curveTo(10f, 21.9f, 9.75f, 22f, 9.5f, 22f)
                    verticalLineTo(22f)
                    horizontalLineTo(9f)
                    moveTo(10f, 16f)
                    verticalLineTo(19.08f)
                    lineTo(13.08f, 16f)
                    horizontalLineTo(20f)
                    verticalLineTo(4f)
                    horizontalLineTo(4f)
                    verticalLineTo(16f)
                    horizontalLineTo(10f)
                    moveTo(6f, 7f)
                    horizontalLineTo(18f)
                    verticalLineTo(9f)
                    horizontalLineTo(6f)
                    verticalLineTo(7f)
                    moveTo(6f, 11f)
                    horizontalLineTo(15f)
                    verticalLineTo(13f)
                    horizontalLineTo(6f)
                    verticalLineTo(11f)
                    close()
                }
            }
            .build()
    }
