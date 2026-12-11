package org.nekomanga.presentation.components.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

val ReaderRtl: ImageVector by
    lazy(LazyThreadSafetyMode.PUBLICATION) {
        ImageVector.Builder(
                name = "ReaderRtl",
                defaultWidth = 24.dp,
                defaultHeight = 24.dp,
                viewportWidth = 24f,
                viewportHeight = 24f,
            )
            .apply {
                path(fill = SolidColor(Color.Black)) {
                    moveTo(7f, 6f)
                    horizontalLineTo(17f)
                    verticalLineTo(8f)
                    horizontalLineToRelative(2f)
                    verticalLineTo(3f)
                    arcToRelative(
                        2.0059f,
                        2.0059f,
                        0f,
                        isMoreThanHalf = false,
                        isPositiveArc = false,
                        -2f,
                        -2f,
                    )
                    horizontalLineTo(7f)
                    arcTo(
                        2.0059f,
                        2.0059f,
                        0f,
                        isMoreThanHalf = false,
                        isPositiveArc = false,
                        5f,
                        3f,
                    )
                    verticalLineTo(8f)
                    horizontalLineTo(7f)
                    close()
                    moveTo(7f, 3f)
                    horizontalLineTo(17f)
                    verticalLineTo(4f)
                    horizontalLineTo(7f)
                    close()
                }
                path(fill = SolidColor(Color.Black)) {
                    moveTo(17f, 18f)
                    lineTo(7f, 18f)
                    lineTo(7f, 16f)
                    lineTo(5f, 16f)
                    verticalLineToRelative(5f)
                    arcToRelative(
                        2.0059f,
                        2.0059f,
                        0f,
                        isMoreThanHalf = false,
                        isPositiveArc = false,
                        2f,
                        2f,
                    )
                    lineTo(17f, 23f)
                    arcToRelative(
                        2.0059f,
                        2.0059f,
                        0f,
                        isMoreThanHalf = false,
                        isPositiveArc = false,
                        2f,
                        -2f,
                    )
                    lineTo(19f, 16f)
                    lineTo(17f, 16f)
                    close()
                    moveTo(17f, 21f)
                    lineTo(7f, 21f)
                    lineTo(7f, 20f)
                    lineTo(17f, 20f)
                    close()
                }
                path(fill = SolidColor(Color.Black)) {
                    moveTo(5.005f, 13f)
                    lineToRelative(11.99f, 0f)
                    lineToRelative(0f, -2f)
                    lineToRelative(-11.99f, 0f)
                    lineToRelative(0f, -2f)
                    lineToRelative(-3f, 3f)
                    lineToRelative(3f, 3f)
                    lineToRelative(0f, -2f)
                    close()
                }
                path(fill = SolidColor(Color.Black)) {
                    moveTo(20.4953f, 11f)
                    horizontalLineToRelative(1.5f)
                    verticalLineToRelative(2f)
                    horizontalLineToRelative(-1.5f)
                    close()
                }
                path(fill = SolidColor(Color.Black)) {
                    moveTo(17.9953f, 11f)
                    horizontalLineToRelative(1.5f)
                    verticalLineToRelative(2f)
                    horizontalLineToRelative(-1.5f)
                    close()
                }
            }
            .build()
    }
