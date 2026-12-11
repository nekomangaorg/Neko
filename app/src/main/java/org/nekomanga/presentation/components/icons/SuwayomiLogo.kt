package org.nekomanga.presentation.components.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

val SuwayomiLogo: ImageVector by
    lazy(LazyThreadSafetyMode.NONE) {
        ImageVector.Builder(
                name = "SuwayomiLogo",
                defaultWidth = 64.dp,
                defaultHeight = 64.dp,
                viewportWidth = 100f,
                viewportHeight = 100f,
            )
            .apply {
                path(fill = SolidColor(Color(0xFF35D4D5))) {
                    moveTo(50f, 50f)
                    moveToRelative(-50f, 0f)
                    arcToRelative(
                        50f,
                        50f,
                        0f,
                        isMoreThanHalf = true,
                        isPositiveArc = true,
                        100f,
                        0f,
                    )
                    arcToRelative(
                        50f,
                        50f,
                        0f,
                        isMoreThanHalf = true,
                        isPositiveArc = true,
                        -100f,
                        0f,
                    )
                }
                path(fill = SolidColor(Color(0xFF1A1A1D))) {
                    moveTo(50f, 50f)
                    moveToRelative(-39f, 0f)
                    arcToRelative(
                        39f,
                        39f,
                        0f,
                        isMoreThanHalf = true,
                        isPositiveArc = true,
                        78f,
                        0f,
                    )
                    arcToRelative(
                        39f,
                        39f,
                        0f,
                        isMoreThanHalf = true,
                        isPositiveArc = true,
                        -78f,
                        0f,
                    )
                }
                path(fill = SolidColor(Color(0xFFFDFDFD))) {
                    moveToRelative(26.46f, 38.07f)
                    lineToRelative(15.63f, -0.27f)
                    curveToRelative(3.35f, -0.08f, 3.35f, -0.08f, 4.48f, 0.78f)
                    curveToRelative(0.78f, 0.97f, 1.16f, 1.7f, 1.4f, 2.92f)
                    curveToRelative(-0.22f, 1.05f, -0.57f, 1.59f, -1.24f, 2.4f)
                    lineToRelative(-3.32f, 4.51f)
                    curveToRelative(-0.51f, 0.7f, -0.51f, 0.7f, -0.76f, 1.54f)
                    curveToRelative(0.22f, 0.11f, 0.22f, 0.11f, 0.46f, 0.19f)
                    curveToRelative(2.32f, 1.27f, 4.35f, 3.4f, 6.29f, 5.21f)
                    lineToRelative(1.54f, 1.43f)
                    curveToRelative(0.46f, 0.62f, 0.59f, 1.05f, 0.62f, 1.81f)
                    lineToRelative(-2.27f, 2.62f)
                    curveToRelative(-0.68f, 0.54f, -1.19f, 0.46f, -2.05f, 0.35f)
                    curveToRelative(-0.7f, -0.51f, -0.7f, -0.51f, -1.4f, -1.24f)
                    lineToRelative(-3.86f, -4f)
                    curveToRelative(-0.81f, -0.84f, -1.67f, -1.59f, -2.57f, -2.32f)
                    curveToRelative(-0.97f, 0.46f, -1.62f, 1f, -2.38f, 1.73f)
                    curveToRelative(-7.29f, 6.72f, -7.29f, 6.72f, -10.21f, 6.61f)
                    curveToRelative(-1.16f, -0.43f, -2f, -1.22f, -2.81f, -2.13f)
                    curveToRelative(-0.27f, -0.92f, -0.27f, -0.92f, -0.27f, -1.62f)
                    curveToRelative(1.08f, -0.92f, 2.19f, -1.75f, 3.4f, -2.46f)
                    curveToRelative(4.43f, -2.59f, 8.05f, -6.18f, 11.12f, -10.29f)
                    curveToRelative(1.03f, -1.43f, 1.35f, -2f, 1.67f, -2.65f)
                    lineToRelative(-12.15f, 0.05f)
                    curveToRelative(-0.54f, -0.05f, -0.54f, -0.05f, -1.08f, -0.59f)
                    curveToRelative(-0.24f, -1.11f, -0.27f, -2.16f, -0.27f, -3.24f)
                    lineToRelative(0f, -1.35f)
                    close()
                }
                path(fill = SolidColor(Color(0xFFF9F9F9))) {
                    moveToRelative(78.65f, 37.84f)
                    lineToRelative(1.54f, 1.51f)
                    curveToRelative(-0.54f, 8.03f, -5.43f, 16.19f, -10.86f, 21.84f)
                    curveToRelative(-1.41f, 1.43f, -1.86f, 1.89f, -3.08f, 2.11f)
                    curveToRelative(-0.95f, -0.19f, -1.68f, -0.43f, -2.54f, -0.84f)
                    lineToRelative(-1.35f, -0.68f)
                    curveToRelative(-0.11f, -1.22f, -0.11f, -1.22f, 0.32f, -1.84f)
                    lineToRelative(3.24f, -3.08f)
                    curveToRelative(3.89f, -3.89f, 6.19f, -9.27f, 7.51f, -14.54f)
                    horizontalLineToRelative(-11.62f)
                    verticalLineToRelative(7.84f)
                    curveToRelative(-0.62f, 0.3f, -0.97f, 0.3f, -1.65f, 0.3f)
                    curveToRelative(-3.73f, 0f, -3.73f, 0f, -4.03f, -0.3f)
                    verticalLineToRelative(-13.24f)
                    lineToRelative(18.49f, -0.3f)
                    curveToRelative(1.62f, 0.03f, 2.84f, 0.05f, 4.03f, 1.22f)
                    close()
                }
            }
            .build()
    }
