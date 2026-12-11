package org.nekomanga.presentation.components.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

val ReaderVertical: ImageVector by
    lazy(LazyThreadSafetyMode.PUBLICATION) {
        ImageVector.Builder(
                name = "ReaderVertical",
                defaultWidth = 24.dp,
                defaultHeight = 24.dp,
                viewportWidth = 24f,
                viewportHeight = 24f,
            )
            .apply {
                path(fill = SolidColor(Color.Black)) {
                    moveTo(17f, 1f)
                    lineTo(7f, 1f)
                    arcTo(
                        2.0059f,
                        2.0059f,
                        0f,
                        isMoreThanHalf = false,
                        isPositiveArc = false,
                        5f,
                        3f,
                    )
                    lineTo(5f, 21f)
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
                    lineTo(19f, 3f)
                    arcTo(
                        2.0059f,
                        2.0059f,
                        0f,
                        isMoreThanHalf = false,
                        isPositiveArc = false,
                        17f,
                        1f,
                    )
                    close()
                    moveTo(17f, 3f)
                    verticalLineToRelative(1.0462f)
                    lineTo(7f, 4.0462f)
                    lineTo(7f, 3f)
                    close()
                    moveTo(17f, 6.0462f)
                    verticalLineToRelative(12f)
                    lineTo(7f, 18.0462f)
                    verticalLineToRelative(-12f)
                    close()
                    moveTo(7f, 21f)
                    verticalLineToRelative(-0.9538f)
                    lineTo(17f, 20.0462f)
                    lineTo(17f, 21f)
                    close()
                }
                path(fill = SolidColor(Color.Black)) {
                    moveTo(9f, 13f)
                    lineToRelative(3f, 3f)
                    lineToRelative(3f, -3f)
                    lineToRelative(-2f, 0f)
                    lineToRelative(0f, -5f)
                    lineToRelative(-2f, 0f)
                    lineToRelative(0f, 5f)
                    lineToRelative(-2f, 0f)
                    close()
                }
            }
            .build()
    }
