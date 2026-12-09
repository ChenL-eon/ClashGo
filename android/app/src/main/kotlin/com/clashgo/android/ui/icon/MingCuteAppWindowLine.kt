// 由 scripts/gen_icons.py 从 MingCute 生成，勿手改。源：icons/app-window-line.svg
package com.clashgo.android.ui.icon

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

internal val MingCuteAppWindowLine: ImageVector by lazy {
    ImageVector.Builder(
        name = "AppWindowLine",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
        autoMirror = false,
    ).apply {
        addPath(
            pathData = PathParser().parsePathString("M22 18.057c-.063 1.1-.843 1.88-1.943 1.943H3.943c-.445-.026-.846-.153-1.198-.435c-.47-.377-.711-.915-.745-1.508V5.943c.026-.445.153-.846.435-1.198c.377-.47.915-.711 1.508-.745h16.114c1.1.063 1.88.843 1.943 1.943ZM4 10l.006 7.994h15.988L20 10Zm.006-3.994L4 8h3V6ZM9 6v2h11l-.006-1.994Z").toNodes(),
            pathFillType = PathFillType.NonZero,
            fill = SolidColor(Color.Black),
        )
    }.build()
}
