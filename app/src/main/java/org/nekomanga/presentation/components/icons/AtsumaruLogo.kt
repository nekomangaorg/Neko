package org.nekomanga.presentation.components.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

val AtsumaruLogo: ImageVector by
    lazy(LazyThreadSafetyMode.NONE) {
        ImageVector.Builder(
                name = "AtsumaruLogo",
                defaultWidth = 47.625.dp,
                defaultHeight = 47.625.dp,
                viewportWidth = 47.625f,
                viewportHeight = 47.625f,
            )
            .apply {
                path(fill = SolidColor(Color.White)) {
                    moveTo(9.592f, 8.744f)
                    horizontalLineToRelative(29.463f)
                    verticalLineToRelative(31.684f)
                    horizontalLineToRelative(-29.463f)
                    close()
                }
                path(fill = SolidColor(Color(0xFF1E1D1F))) {
                    moveToRelative(0f, 23.813f)
                    curveToRelative(0f, -7.938f, 0f, -15.875f, 0f, -23.813f)
                    curveToRelative(15.875f, 0f, 31.75f, 0f, 47.625f, 0f)
                    curveToRelative(0f, 15.875f, 0f, 31.75f, 0f, 47.625f)
                    curveToRelative(-15.875f, 0f, -31.75f, 0f, -47.625f, 0f)
                    curveToRelative(0f, -7.938f, 0f, -15.875f, 0f, -23.813f)
                    close()
                    moveTo(17.29f, 35.121f)
                    curveToRelative(1.024f, -0.826f, 1.047f, -2.279f, 1.578f, -3.414f)
                    curveToRelative(0.326f, -0.687f, 0.267f, -1.916f, 1.346f, -1.544f)
                    curveToRelative(2.17f, 0f, 4.339f, 0f, 6.509f, 0f)
                    curveToRelative(-0.13f, -1.339f, -0.78f, -2.566f, -1.191f, -3.836f)
                    curveToRelative(-1.559f, -0.051f, -3.119f, -0.102f, -4.678f, -0.154f)
                    curveToRelative(0.965f, -2.611f, 1.766f, -5.286f, 2.838f, -7.856f)
                    curveToRelative(1.964f, 5.385f, 3.826f, 10.807f, 5.735f, 16.211f)
                    curveToRelative(0.659f, 0.503f, 1.144f, 1.454f, 2.102f, 1.191f)
                    curveToRelative(1.308f, 0f, 2.617f, 0f, 3.925f, 0f)
                    curveToRelative(-0.449f, -2.305f, -1.606f, -4.464f, -2.346f, -6.702f)
                    curveToRelative(-2.179f, -5.668f, -4.401f, -11.319f, -6.603f, -16.979f)
                    curveToRelative(-1.887f, 0f, -3.774f, 0f, -5.662f, 0f)
                    curveToRelative(-2.969f, 7.691f, -6.107f, 15.322f, -8.878f, 23.084f)
                    curveToRelative(-0.499f, 1.08f, 1.154f, 0.413f, 1.76f, 0.596f)
                    curveToRelative(1.007f, -0.064f, 2.122f, 0.132f, 3.062f, -0.095f)
                    curveToRelative(0.167f, -0.167f, 0.335f, -0.335f, 0.502f, -0.502f)
                    close()
                }
            }
            .build()
    }
