package org.nekomanga.presentation.components.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

val ReaderDefault: ImageVector by
    lazy(LazyThreadSafetyMode.PUBLICATION) {
        ImageVector.Builder(
                name = "ReaderDefault",
                defaultWidth = 24.dp,
                defaultHeight = 24.dp,
                viewportWidth = 24f,
                viewportHeight = 24f,
            )
            .apply {
                path(fill = SolidColor(Color.Black)) {
                    moveTo(6.9906f, 18f)
                    lineTo(6.9906f, 6f)
                    horizontalLineToRelative(12f)
                    lineTo(18.9906f, 3f)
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
                    lineTo(4.9906f, 21f)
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
                    lineTo(18.9906f, 18f)
                    horizontalLineToRelative(-12f)
                    close()
                    moveTo(6.9906f, 3f)
                    horizontalLineToRelative(10f)
                    lineTo(16.9906f, 4f)
                    horizontalLineToRelative(-10f)
                    close()
                    moveTo(16.9906f, 21f)
                    horizontalLineToRelative(-10f)
                    lineTo(6.9906f, 20f)
                    horizontalLineToRelative(10f)
                    close()
                }
                path(fill = SolidColor(Color.Black)) {
                    moveTo(21.7706f, 12.44f)
                    lineToRelative(-0.02f, 0.03f)
                    arcToRelative(
                        3.5546f,
                        3.5546f,
                        0f,
                        isMoreThanHalf = false,
                        isPositiveArc = false,
                        0.05f,
                        -0.47f,
                    )
                    arcToRelative(
                        3.9031f,
                        3.9031f,
                        0f,
                        isMoreThanHalf = false,
                        isPositiveArc = false,
                        -0.05f,
                        -0.48f,
                    )
                    lineToRelative(0.02f, 0.03f)
                    lineToRelative(0.85f, -0.68f)
                    arcToRelative(
                        0.5068f,
                        0.5068f,
                        0f,
                        isMoreThanHalf = false,
                        isPositiveArc = false,
                        0.12f,
                        -0.64f,
                    )
                    lineToRelative(-0.84f, -1.46f)
                    arcToRelative(
                        0.4986f,
                        0.4986f,
                        0f,
                        isMoreThanHalf = false,
                        isPositiveArc = false,
                        -0.61f,
                        -0.22f,
                    )
                    lineToRelative(-1.01f, 0.39f)
                    lineToRelative(0.0099f, 0.04f)
                    arcToRelative(
                        3.6135f,
                        3.6135f,
                        0f,
                        isMoreThanHalf = false,
                        isPositiveArc = false,
                        -0.8f,
                        -0.48f,
                    )
                    lineToRelative(-0.17f, -1.07f)
                    arcToRelative(
                        0.4879f,
                        0.4879f,
                        0f,
                        isMoreThanHalf = false,
                        isPositiveArc = false,
                        -0.49f,
                        -0.43f,
                    )
                    horizontalLineToRelative(-1.68f)
                    arcToRelative(
                        0.4876f,
                        0.4876f,
                        0f,
                        isMoreThanHalf = false,
                        isPositiveArc = false,
                        -0.49f,
                        0.42f,
                    )
                    lineToRelative(-0.17f, 1.08f)
                    arcToRelative(
                        3.6149f,
                        3.6149f,
                        0f,
                        isMoreThanHalf = false,
                        isPositiveArc = false,
                        -0.8f,
                        0.48f,
                    )
                    lineToRelative(0.02f, -0.03f)
                    lineToRelative(-1.01f, -0.39f)
                    arcToRelative(
                        0.4878f,
                        0.4878f,
                        0f,
                        isMoreThanHalf = false,
                        isPositiveArc = false,
                        -0.61f,
                        0.22f,
                    )
                    lineToRelative(-0.84f, 1.46f)
                    arcToRelative(
                        0.5068f,
                        0.5068f,
                        0f,
                        isMoreThanHalf = false,
                        isPositiveArc = false,
                        0.12f,
                        0.64f,
                    )
                    lineToRelative(0.85f, 0.68f)
                    lineToRelative(0.02f, -0.03f)
                    arcToRelative(
                        3.9148f,
                        3.9148f,
                        0f,
                        isMoreThanHalf = false,
                        isPositiveArc = false,
                        -0.05f,
                        0.48f,
                    )
                    arcToRelative(
                        3.915f,
                        3.915f,
                        0f,
                        isMoreThanHalf = false,
                        isPositiveArc = false,
                        0.05f,
                        0.48f,
                    )
                    lineToRelative(-0.02f, -0.03f)
                    lineToRelative(-0.85f, 0.68f)
                    arcToRelative(
                        0.5068f,
                        0.5068f,
                        0f,
                        isMoreThanHalf = false,
                        isPositiveArc = false,
                        -0.12f,
                        0.64f,
                    )
                    lineToRelative(0.84f, 1.46f)
                    arcToRelative(
                        0.4985f,
                        0.4985f,
                        0f,
                        isMoreThanHalf = false,
                        isPositiveArc = false,
                        0.61f,
                        0.22f,
                    )
                    lineToRelative(1.01f, -0.39f)
                    lineToRelative(-0.02f, -0.03f)
                    arcToRelative(
                        4.4991f,
                        4.4991f,
                        0f,
                        isMoreThanHalf = false,
                        isPositiveArc = false,
                        0.8f,
                        0.46f,
                    )
                    lineToRelative(0.17f, 1.08f)
                    arcToRelative(
                        0.4876f,
                        0.4876f,
                        0f,
                        isMoreThanHalf = false,
                        isPositiveArc = false,
                        0.49f,
                        0.42f,
                    )
                    horizontalLineToRelative(1.68f)
                    arcToRelative(
                        0.4876f,
                        0.4876f,
                        0f,
                        isMoreThanHalf = false,
                        isPositiveArc = false,
                        0.49f,
                        -0.42f,
                    )
                    lineToRelative(0.17f, -1.08f)
                    arcToRelative(
                        3.6138f,
                        3.6138f,
                        0f,
                        isMoreThanHalf = false,
                        isPositiveArc = false,
                        0.8f,
                        -0.48f,
                    )
                    lineToRelative(-0.02f, 0.03f)
                    lineToRelative(1.02f, 0.39f)
                    arcToRelative(
                        0.4879f,
                        0.4879f,
                        0f,
                        isMoreThanHalf = false,
                        isPositiveArc = false,
                        0.61f,
                        -0.22f,
                    )
                    lineToRelative(0.84f, -1.46f)
                    arcToRelative(
                        0.5068f,
                        0.5068f,
                        0f,
                        isMoreThanHalf = false,
                        isPositiveArc = false,
                        -0.12f,
                        -0.64f,
                    )
                    close()
                    moveTo(17.9906f, 14f)
                    arcToRelative(2f, 2f, 0f, isMoreThanHalf = true, isPositiveArc = true, 2f, -2f)
                    arcTo(
                        2.0059f,
                        2.0059f,
                        0f,
                        isMoreThanHalf = false,
                        isPositiveArc = true,
                        17.9906f,
                        14f,
                    )
                    close()
                }
            }
            .build()
    }
