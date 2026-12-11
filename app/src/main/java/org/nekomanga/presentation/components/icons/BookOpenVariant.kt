package org.nekomanga.presentation.components.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

val BookOpenVariant: ImageVector by
    lazy(LazyThreadSafetyMode.NONE) {
        ImageVector.Builder(
                name = "BookOpenVariant",
                defaultWidth = 24.dp,
                defaultHeight = 24.dp,
                viewportWidth = 24f,
                viewportHeight = 24f,
            )
            .apply {
                path(fill = SolidColor(Color.Black)) {
                    moveTo(17.5f, 14.33f)
                    curveTo(18.29f, 14.33f, 19.13f, 14.41f, 20f, 14.57f)
                    verticalLineTo(16.07f)
                    curveTo(19.38f, 15.91f, 18.54f, 15.83f, 17.5f, 15.83f)
                    curveTo(15.6f, 15.83f, 14.11f, 16.16f, 13f, 16.82f)
                    verticalLineTo(15.13f)
                    curveTo(14.17f, 14.6f, 15.67f, 14.33f, 17.5f, 14.33f)
                    moveTo(13f, 12.46f)
                    curveTo(14.29f, 11.93f, 15.79f, 11.67f, 17.5f, 11.67f)
                    curveTo(18.29f, 11.67f, 19.13f, 11.74f, 20f, 11.9f)
                    verticalLineTo(13.4f)
                    curveTo(19.38f, 13.24f, 18.54f, 13.16f, 17.5f, 13.16f)
                    curveTo(15.6f, 13.16f, 14.11f, 13.5f, 13f, 14.15f)
                    moveTo(17.5f, 10.5f)
                    curveTo(15.6f, 10.5f, 14.11f, 10.82f, 13f, 11.5f)
                    verticalLineTo(9.84f)
                    curveTo(14.23f, 9.28f, 15.73f, 9f, 17.5f, 9f)
                    curveTo(18.29f, 9f, 19.13f, 9.08f, 20f, 9.23f)
                    verticalLineTo(10.78f)
                    curveTo(19.26f, 10.59f, 18.41f, 10.5f, 17.5f, 10.5f)
                    moveTo(21f, 18.5f)
                    verticalLineTo(7f)
                    curveTo(19.96f, 6.67f, 18.79f, 6.5f, 17.5f, 6.5f)
                    curveTo(15.45f, 6.5f, 13.62f, 7f, 12f, 8f)
                    verticalLineTo(19.5f)
                    curveTo(13.62f, 18.5f, 15.45f, 18f, 17.5f, 18f)
                    curveTo(18.69f, 18f, 19.86f, 18.16f, 21f, 18.5f)
                    moveTo(17.5f, 4.5f)
                    curveTo(19.85f, 4.5f, 21.69f, 5f, 23f, 6f)
                    verticalLineTo(20.56f)
                    curveTo(23f, 20.68f, 22.95f, 20.8f, 22.84f, 20.91f)
                    curveTo(22.73f, 21f, 22.61f, 21.08f, 22.5f, 21.08f)
                    curveTo(22.39f, 21.08f, 22.31f, 21.06f, 22.25f, 21.03f)
                    curveTo(20.97f, 20.34f, 19.38f, 20f, 17.5f, 20f)
                    curveTo(15.45f, 20f, 13.62f, 20.5f, 12f, 21.5f)
                    curveTo(10.66f, 20.5f, 8.83f, 20f, 6.5f, 20f)
                    curveTo(4.84f, 20f, 3.25f, 20.36f, 1.75f, 21.07f)
                    curveTo(1.72f, 21.08f, 1.68f, 21.08f, 1.63f, 21.1f)
                    curveTo(1.59f, 21.11f, 1.55f, 21.12f, 1.5f, 21.12f)
                    curveTo(1.39f, 21.12f, 1.27f, 21.08f, 1.16f, 21f)
                    curveTo(1.05f, 20.89f, 1f, 20.78f, 1f, 20.65f)
                    verticalLineTo(6f)
                    curveTo(2.34f, 5f, 4.18f, 4.5f, 6.5f, 4.5f)
                    curveTo(8.83f, 4.5f, 10.66f, 5f, 12f, 6f)
                    curveTo(13.34f, 5f, 15.17f, 4.5f, 17.5f, 4.5f)
                    close()
                }
            }
            .build()
    }
