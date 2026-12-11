package org.nekomanga.presentation.components.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

val AnilistLogo: ImageVector by
    lazy(LazyThreadSafetyMode.PUBLICATION) {
        ImageVector.Builder(
                name = "AnilistLogo",
                defaultWidth = 32.dp,
                defaultHeight = 32.dp,
                viewportWidth = 512f,
                viewportHeight = 512f,
            )
            .apply {
                path(fill = SolidColor(Color(0xFFFEFEFE))) {
                    moveTo(160.35f, 102.08f)
                    curveTo(186.78f, 101.91f, 213.2f, 101.99f, 239.63f, 102.07f)
                    curveTo(243.94f, 114.27f, 248.12f, 126.53f, 252.46f, 138.72f)
                    curveTo(283.97f, 229.15f, 315.5f, 319.56f, 347.1f, 409.95f)
                    curveTo(319.28f, 410.02f, 291.47f, 410.1f, 263.65f, 409.91f)
                    curveTo(257.72f, 392.18f, 251.76f, 374.46f, 245.85f, 356.72f)
                    curveTo(215.44f, 356.68f, 185.03f, 356.76f, 154.62f, 356.68f)
                    curveTo(148.48f, 374.4f, 142.43f, 392.16f, 136.36f, 409.91f)
                    curveTo(108.38f, 410.16f, 80.41f, 409.86f, 52.44f, 410.08f)
                    curveTo(88.46f, 307.43f, 124.36f, 204.74f, 160.35f, 102.08f)
                    moveTo(173.56f, 288.5f)
                    curveTo(191.88f, 288.45f, 210.19f, 288.44f, 228.5f, 288.51f)
                    curveTo(218.84f, 260.17f, 209.42f, 231.75f, 199.87f, 203.38f)
                    curveTo(190.8f, 231.65f, 182.52f, 260.19f, 173.56f, 288.5f)
                    close()
                }
                path(fill = SolidColor(Color(0xFF02A9FF))) {
                    moveTo(259.21f, 105.26f)
                    curveTo(263.2f, 102.37f, 268.3f, 101.96f, 273.06f, 101.98f)
                    curveTo(286.39f, 102.02f, 299.71f, 101.94f, 313.03f, 102.08f)
                    curveTo(318f, 102.06f, 323.23f, 103.64f, 326.6f, 107.45f)
                    curveTo(329.93f, 111.09f, 330.91f, 116.21f, 330.85f, 121f)
                    curveTo(330.83f, 191.12f, 330.86f, 261.23f, 330.84f, 331.35f)
                    curveTo(367.59f, 331.35f, 404.35f, 331.35f, 441.1f, 331.35f)
                    curveTo(446.25f, 331.33f, 451.76f, 332.8f, 455.24f, 336.83f)
                    curveTo(458.72f, 340.62f, 459.59f, 346f, 459.52f, 350.98f)
                    curveTo(459.47f, 364.68f, 459.54f, 378.37f, 459.48f, 392.07f)
                    curveTo(459.5f, 397.83f, 457.27f, 404.04f, 452.15f, 407.15f)
                    curveTo(447.08f, 410.47f, 440.78f, 409.91f, 435.02f, 410.05f)
                    curveTo(405.71f, 409.93f, 376.41f, 410.06f, 347.1f, 409.95f)
                    curveTo(315.5f, 319.56f, 283.97f, 229.15f, 252.46f, 138.72f)
                    curveTo(252.57f, 132.15f, 252.34f, 125.58f, 252.52f, 119.01f)
                    curveTo(252.69f, 113.79f, 254.76f, 108.29f, 259.21f, 105.26f)
                    close()
                }
            }
            .build()
    }
