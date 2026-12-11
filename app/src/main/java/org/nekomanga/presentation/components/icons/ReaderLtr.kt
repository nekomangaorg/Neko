package org.nekomanga.presentation.components.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

val ReaderLtr: ImageVector by
    lazy(LazyThreadSafetyMode.PUBLICATION) {
        ImageVector.Builder(
                name = "ReaderLtr",
                defaultWidth = 24.dp,
                defaultHeight = 24.dp,
                viewportWidth = 24f,
                viewportHeight = 24f,
            )
            .apply {
                path(fill = SolidColor(Color.Black)) {
                    moveTo(17.3159f, 18f)
                    horizontalLineToRelative(-10f)
                    lineTo(7.3159f, 16f)
                    horizontalLineToRelative(-2f)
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
                    horizontalLineToRelative(10f)
                    arcToRelative(
                        2.0059f,
                        2.0059f,
                        0f,
                        isMoreThanHalf = false,
                        isPositiveArc = false,
                        2f,
                        -2f,
                    )
                    lineTo(19.3159f, 16f)
                    horizontalLineToRelative(-2f)
                    close()
                    moveTo(17.3159f, 21f)
                    horizontalLineToRelative(-10f)
                    lineTo(7.3159f, 20f)
                    horizontalLineToRelative(10f)
                    close()
                }
                path(fill = SolidColor(Color.Black)) {
                    moveTo(7.3159f, 6f)
                    horizontalLineToRelative(10f)
                    lineTo(17.3159f, 8f)
                    horizontalLineToRelative(2f)
                    lineTo(19.3159f, 3f)
                    arcToRelative(
                        2.0059f,
                        2.0059f,
                        0f,
                        isMoreThanHalf = false,
                        isPositiveArc = false,
                        -2f,
                        -2f,
                    )
                    horizontalLineToRelative(-10f)
                    arcToRelative(
                        2.0059f,
                        2.0059f,
                        0f,
                        isMoreThanHalf = false,
                        isPositiveArc = false,
                        -2f,
                        2f,
                    )
                    lineTo(5.3159f, 8f)
                    horizontalLineToRelative(2f)
                    close()
                    moveTo(7.3159f, 3f)
                    horizontalLineToRelative(10f)
                    lineTo(17.3159f, 4f)
                    horizontalLineToRelative(-10f)
                    close()
                }
                path(fill = SolidColor(Color.Black)) {
                    moveTo(22.311f, 12f)
                    lineToRelative(-3f, -3f)
                    lineToRelative(0f, 2f)
                    lineToRelative(-11.99f, 0f)
                    lineToRelative(0f, 2f)
                    lineToRelative(11.99f, 0f)
                    lineToRelative(0f, 2f)
                    lineToRelative(3f, -3f)
                    close()
                }
                path(fill = SolidColor(Color.Black)) {
                    moveTo(2.3206f, 11f)
                    horizontalLineToRelative(1.5f)
                    verticalLineToRelative(2f)
                    horizontalLineToRelative(-1.5f)
                    close()
                }
                path(fill = SolidColor(Color.Black)) {
                    moveTo(4.8206f, 11f)
                    horizontalLineToRelative(1.5f)
                    verticalLineToRelative(2f)
                    horizontalLineToRelative(-1.5f)
                    close()
                }
            }
            .build()
    }
