// 固定快照：MingCute stop-fill 的路径，不随 scripts/gen_icons.py 重新生成。
package com.clashgo.android.ui.icon

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

internal val MingCuteStopFill: ImageVector by lazy {
    ImageVector.Builder(
        name = "StopFill",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
        autoMirror = false,
    ).apply {
        addPath(
            pathData = PathParser().parsePathString("M9.1,6.5 H14.9 A2.6,2.6 0 0,1 17.5,9.1 V14.9 A2.6,2.6 0 0,1 14.9,17.5 H9.1 A2.6,2.6 0 0,1 6.5,14.9 V9.1 A2.6,2.6 0 0,1 9.1,6.5 Z").toNodes(),
            pathFillType = PathFillType.NonZero,
            fill = SolidColor(Color.Black),
        )
    }.build()
}