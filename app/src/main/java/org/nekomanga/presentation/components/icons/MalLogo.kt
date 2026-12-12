package org.nekomanga.presentation.components.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

val MalLogo: ImageVector by
    lazy(LazyThreadSafetyMode.PUBLICATION) {
        ImageVector.Builder(
                name = "MalLogo",
                defaultWidth = 128.dp,
                defaultHeight = 53.333332.dp,
                viewportWidth = 240f,
                viewportHeight = 100f,
            )
            .apply {
                path(fill = SolidColor(Color(0xFF2F50A2))) {
                    moveTo(0f, 0f)
                    horizontalLineTo(240f)
                    verticalLineTo(100f)
                    horizontalLineTo(0f)
                    close()
                }
                path(fill = SolidColor(Color.White)) {
                    moveTo(23.01f, 10.05f)
                    horizontalLineToRelative(18.02f)
                    curveToRelative(5.14f, 7.09f, 10.25f, 14.2f, 15.4f, 21.29f)
                    curveTo(61.97f, 24.25f, 67.45f, 17.11f, 72.97f, 10f)
                    curveToRelative(6.01f, 0f, 12.02f, -0.01f, 18.03f, 0f)
                    curveToRelative(-0.01f, 23f, 0f, 45.99f, -0.01f, 68.99f)
                    horizontalLineTo(72.98f)
                    curveToRelative(-0.01f, -13.99f, 0.01f, -27.97f, 0f, -41.96f)
                    curveToRelative(-5.49f, 6.45f, -10.97f, 12.9f, -16.45f, 19.36f)
                    curveToRelative(-5.18f, -6.44f, -10.32f, -12.91f, -15.49f, -19.35f)
                    curveToRelative(-0.03f, 13.98f, 0f, 27.96f, -0.01f, 41.95f)
                    horizontalLineTo(23f)
                    curveToRelative(0.01f, -22.98f, 0f, -45.96f, 0.01f, -68.94f)
                    close()
                    moveTo(111.01f, 21.09f)
                    curveToRelative(7.77f, -7.24f, 18.49f, -10.69f, 28.96f, -11.08f)
                    curveToRelative(6.36f, -0.06f, 12.73f, 0.01f, 19.09f, -0.01f)
                    curveToRelative(1.65f, 5f, 3.31f, 10.01f, 4.95f, 15.02f)
                    curveToRelative(-9.38f, 0.15f, -18.78f, -0.3f, -28.14f, 0.22f)
                    curveToRelative(-7.91f, 1.23f, -11.62f, 9.63f, -12.94f, 16.66f)
                    curveToRelative(6.02f, 0.06f, 12.04f, 0.02f, 18.06f, 0.03f)
                    curveToRelative(0.01f, -4.95f, 0f, -9.89f, 0.01f, -14.84f)
                    curveToRelative(6.66f, -0.03f, 13.32f, -0.09f, 19.99f, -0.11f)
                    verticalLineToRelative(52.11f)
                    curveToRelative(-6.67f, 0.01f, -13.33f, 0.01f, -19.99f, 0f)
                    curveToRelative(-0.01f, -7.69f, 0f, -15.39f, 0f, -23.09f)
                    horizontalLineToRelative(-21.94f)
                    curveToRelative(1.39f, 8.11f, 3.92f, 16.08f, 8.2f, 23.15f)
                    curveToRelative(-4.89f, 3.34f, -9.76f, 6.7f, -14.67f, 10.02f)
                    curveToRelative(-6.26f, -13.57f, -11.76f, -28.05f, -11.63f, -43.21f)
                    curveToRelative(0.09f, -9.13f, 3.2f, -18.58f, 10.05f, -24.87f)
                    close()
                    moveTo(174.96f, 10f)
                    curveToRelative(5.98f, -0.01f, 11.97f, -0.01f, 17.96f, 0f)
                    curveToRelative(0.01f, 18f, 0f, 36f, 0.01f, 54f)
                    curveToRelative(8.34f, 0.01f, 16.69f, -0.01f, 25.04f, 0f)
                    curveToRelative(-1.33f, 5f, -2.64f, 9.99f, -3.97f, 14.99f)
                    horizontalLineToRelative(-39.04f)
                    curveToRelative(-0.01f, -23f, -0.01f, -45.99f, 0f, -68.99f)
                    close()
                }
            }
            .build()
    }
