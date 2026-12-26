// 固定快照：首页停止按钮用的暂停样式双竖线，不随 scripts/gen_icons.py 重新生成。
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
            pathData = PathParser().parsePathString(
                "M8.2,5 A2.2,2.2 0 0,1 10.4,7.2 V16.8 A2.2,2.2 0 0,1 8.2,19 A2.2,2.2 0 0,1 6,16.8 V7.2 A2.2,2.2 0 0,1 8.2,5 Z " +
                    "M15.8,5 A2.2,2.2 0 0,1 18,7.2 V16.8 A2.2,2.2 0 0,1 15.8,19 A2.2,2.2 0 0,1 13.6,16.8 V7.2 A2.2,2.2 0 0,1 15.8,5 Z",
            ).toNodes(),
            pathFillType = PathFillType.NonZero,
            fill = SolidColor(Color.Black),
        )
    }.build()
}