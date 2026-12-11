package org.nekomanga.presentation.components.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

val KomgaLogo: ImageVector by
    lazy(LazyThreadSafetyMode.NONE) {
        ImageVector.Builder(
                name = "KomgaLogo",
                defaultWidth = 64.dp,
                defaultHeight = 64.dp,
                viewportWidth = 512f,
                viewportHeight = 512f,
            )
            .apply {
                path(fill = SolidColor(Color(0xFF005ED3))) {
                    moveToRelative(512f, 256f)
                    curveToRelative(0f, 141.39f, -114.61f, 256f, -256f, 256f)
                    reflectiveCurveToRelative(-256f, -114.61f, -256f, -256f)
                    reflectiveCurveToRelative(114.61f, -256f, 256f, -256f)
                    reflectiveCurveToRelative(256f, 114.61f, 256f, 256f)
                    close()
                    moveTo(512f, 256f)
                }
                path(fill = SolidColor(Color(0xFF00459F))) {
                    moveToRelative(512f, 256f)
                    curveToRelative(0f, -11.71f, -0.8f, -23.23f, -2.32f, -34.52f)
                    lineTo(382.48f, 94.28f)
                    lineTo(320.52f, 121.86f)
                    lineTo(256f, 56.93f)
                    lineTo(212.7f, 131.3f)
                    lineTo(129.52f, 94.28f)
                    lineTo(141.87f, 178.42f)
                    lineTo(49.95f, 193.82f)
                    lineTo(114.32f, 256f)
                    lineToRelative(-64.37f, 62.18f)
                    lineToRelative(82.12f, 82.16f)
                    lineToRelative(-2.55f, 17.38f)
                    lineToRelative(91.96f, 91.96f)
                    curveTo(232.77f, 511.2f, 244.29f, 512f, 256f, 512f)
                    curveTo(397.39f, 512f, 512f, 397.39f, 512f, 256f)
                    close()
                }
                path(fill = SolidColor(Color(0xFFFF0335))) {
                    moveToRelative(256f, 86.74f)
                    lineToRelative(37.11f, 63.74f)
                    lineToRelative(70.57f, -31.41f)
                    lineToRelative(-10.53f, 71.72f)
                    lineToRelative(77.08f, 12.91f)
                    lineToRelative(-54.14f, 52.3f)
                    lineToRelative(54.14f, 52.3f)
                    lineToRelative(-77.08f, 12.91f)
                    lineToRelative(10.53f, 71.72f)
                    lineToRelative(-70.57f, -31.41f)
                    lineToRelative(-37.11f, 63.74f)
                    lineToRelative(-37.11f, -63.74f)
                    lineToRelative(-70.57f, 31.41f)
                    lineToRelative(10.53f, -71.72f)
                    lineToRelative(-77.08f, -12.91f)
                    lineToRelative(54.14f, -52.3f)
                    lineToRelative(-54.14f, -52.3f)
                    lineToRelative(77.08f, -12.91f)
                    lineToRelative(-10.53f, -71.72f)
                    lineToRelative(70.57f, 31.41f)
                    close()
                    moveTo(256f, 86.74f)
                }
                path(fill = SolidColor(Color(0xFFC2001B))) {
                    moveToRelative(430.23f, 308.3f)
                    lineToRelative(-77.07f, 12.91f)
                    lineToRelative(10.52f, 71.72f)
                    lineToRelative(-70.57f, -31.41f)
                    lineToRelative(-37.11f, 63.74f)
                    verticalLineToRelative(-338.52f)
                    lineToRelative(37.11f, 63.74f)
                    lineToRelative(70.57f, -31.41f)
                    lineToRelative(-6.76f, 46.1f)
                    lineToRelative(-3.76f, 25.62f)
                    lineToRelative(58.8f, 9.85f)
                    lineToRelative(18.27f, 3.06f)
                    lineToRelative(-13.39f, 12.93f)
                    lineToRelative(-40.75f, 39.37f)
                    lineToRelative(11.38f, 10.99f)
                    close()
                    moveTo(430.23f, 308.3f)
                }
                path(fill = SolidColor(Color(0xFFFFDF47))) {
                    moveToRelative(256f, 455.07f)
                    lineToRelative(-43.3f, -74.37f)
                    lineToRelative(-83.18f, 37.02f)
                    lineToRelative(12.35f, -84.14f)
                    lineToRelative(-91.92f, -15.39f)
                    lineToRelative(64.37f, -62.18f)
                    lineToRelative(-64.37f, -62.18f)
                    lineToRelative(91.92f, -15.39f)
                    lineToRelative(-12.35f, -84.14f)
                    lineToRelative(83.18f, 37.02f)
                    lineToRelative(43.3f, -74.37f)
                    lineToRelative(43.3f, 74.37f)
                    lineToRelative(83.18f, -37.02f)
                    lineToRelative(-12.35f, 84.14f)
                    lineToRelative(91.92f, 15.39f)
                    lineToRelative(-64.37f, 62.18f)
                    lineToRelative(64.37f, 62.18f)
                    lineToRelative(-91.92f, 15.4f)
                    lineToRelative(12.35f, 84.14f)
                    lineToRelative(-83.18f, -37.02f)
                    close()
                    moveTo(225.08f, 342.34f)
                    lineTo(256f, 395.45f)
                    lineTo(286.92f, 342.34f)
                    lineTo(344.88f, 368.14f)
                    lineTo(336.18f, 308.85f)
                    lineTo(398.42f, 298.43f)
                    lineTo(354.5f, 256f)
                    lineTo(398.42f, 213.57f)
                    lineTo(336.18f, 203.15f)
                    lineTo(344.88f, 143.86f)
                    lineTo(286.92f, 169.66f)
                    lineTo(256f, 116.55f)
                    lineTo(225.08f, 169.66f)
                    lineTo(167.12f, 143.86f)
                    lineTo(175.82f, 203.15f)
                    lineTo(113.58f, 213.57f)
                    lineTo(157.5f, 256f)
                    lineTo(113.58f, 298.43f)
                    lineTo(175.82f, 308.85f)
                    lineTo(167.12f, 368.14f)
                    close()
                    moveTo(225.08f, 342.34f)
                }
                path(fill = SolidColor(Color(0xFFFEC000))) {
                    moveToRelative(403.31f, 261.44f)
                    lineToRelative(-5.63f, -5.44f)
                    lineToRelative(25.16f, -24.3f)
                    lineToRelative(39.21f, -37.88f)
                    lineToRelative(-55.75f, -9.34f)
                    lineToRelative(-36.17f, -6.06f)
                    lineToRelative(2.8f, -19.09f)
                    lineToRelative(9.55f, -65.05f)
                    lineToRelative(-83.18f, 37.02f)
                    lineToRelative(-43.3f, -74.37f)
                    verticalLineToRelative(59.62f)
                    lineToRelative(30.92f, 53.11f)
                    lineToRelative(57.96f, -25.81f)
                    lineToRelative(-3.91f, 26.67f)
                    lineToRelative(-2.55f, 17.38f)
                    lineToRelative(-2.24f, 15.25f)
                    lineToRelative(2.48f, 0.42f)
                    lineToRelative(59.76f, 10.01f)
                    lineToRelative(-43.92f, 42.42f)
                    lineToRelative(16.97f, 16.39f)
                    lineToRelative(26.95f, 26.03f)
                    lineToRelative(-62.24f, 10.43f)
                    lineToRelative(8.7f, 59.3f)
                    lineToRelative(-57.96f, -25.81f)
                    lineToRelative(-30.92f, 53.11f)
                    verticalLineToRelative(59.62f)
                    lineToRelative(43.3f, -74.37f)
                    lineToRelative(83.18f, 37.02f)
                    lineToRelative(-12.35f, -84.14f)
                    lineToRelative(91.92f, -15.4f)
                    close()
                    moveTo(403.31f, 261.44f)
                }
                path(
                    fill = SolidColor(Color.White),
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = 1.54529f,
                    strokeLineJoin = StrokeJoin.Round,
                ) {
                    moveToRelative(316.89f, 136.04f)
                    lineToRelative(-16.33f, 96.18f)
                    lineToRelative(73.61f, 89.05f)
                    lineTo(301.16f, 342.98f)
                    lineTo(249.73f, 271.57f)
                    lineTo(272.63f, 351.46f)
                    lineTo(201.97f, 372.47f)
                    lineTo(148.54f, 186.1f)
                    lineToRelative(70.66f, -21.01f)
                    lineToRelative(20.76f, 72.41f)
                    lineToRelative(10.63f, -81.74f)
                    close()
                }
            }
            .build()
    }
