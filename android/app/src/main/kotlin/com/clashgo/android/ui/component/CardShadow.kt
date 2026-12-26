package com.clashgo.android.ui.component

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.shadow.DropShadowPainter
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.clashgo.android.ui.theme.LocalAppDarkMode
import top.yukonga.miuix.kmp.basic.CardDefaults

private fun cardShadowLayers(isDark: Boolean): List<Shadow> = if (isDark) {
    listOf(
        Shadow(
            radius = 0.dp,
            offset = DpOffset(0.dp, 1.dp),
            color = Color.Black,
            alpha = 0x80 / 255f,
        ),
        Shadow(
            radius = 22.dp,
            spread = (-6).dp,
            offset = DpOffset(0.dp, 8.dp),
            color = Color.Black,
            alpha = 0x80 / 255f,
        ),
    )
} else {
    listOf(
        Shadow(
            radius = 0.dp,
            offset = DpOffset(0.dp, 0.5.dp),
            color = Color.Black,
            alpha = 0x0D / 255f,
        ),
        Shadow(
            radius = 4.dp,
            offset = DpOffset(0.dp, 2.dp),
            color = Color.Black,
            alpha = 0x0A / 255f,
        ),
        Shadow(
            radius = 26.dp,
            spread = (-6).dp,
            offset = DpOffset(0.dp, 10.dp),
            color = Color.Black,
            alpha = 0x14 / 255f,
        ),
    )
}

@Composable
fun Modifier.cardShadow(
    shape: Shape = RoundedCornerShape(CardDefaults.CornerRadius),
): Modifier {
    val isDark = LocalAppDarkMode.current
    val shadows = remember(isDark) { cardShadowLayers(isDark) }
    return shadows.fold(this) { modifier, shadow ->
        modifier.dropShadow(shape = shape, shadow = shadow)
    }
}

@Composable
fun Modifier.cardSegmentShadow(
    isFirst: Boolean,
    isLast: Boolean,
    cornerRadius: Dp = CardDefaults.CornerRadius,
): Modifier {
    if (isFirst && isLast) return cardShadow(RoundedCornerShape(cornerRadius))

    val isDark = LocalAppDarkMode.current
    val shadows = remember(isDark) { cardShadowLayers(isDark) }
    val segmentShape = remember(isFirst, isLast, cornerRadius) {
        RoundedCornerShape(
            topStart = if (isFirst) cornerRadius else 0.dp,
            topEnd = if (isFirst) cornerRadius else 0.dp,
            bottomEnd = if (isLast) cornerRadius else 0.dp,
            bottomStart = if (isLast) cornerRadius else 0.dp,
        )
    }
    return drawWithCache {
        val extent = 64.dp.toPx()
        val topOffset = if (isFirst) 0f else -extent
        val drawSize = Size(
            width = size.width,
            height = size.height + if (isFirst || isLast) extent else extent * 2,
        )
        val painters = shadows.map { DropShadowPainter(segmentShape, it) }
        onDrawBehind {
            // 逐行卡片需要裁掉内部行的纵向投影，拼接后影子只留在整张卡片外缘。
            clipRect(
                left = -extent,
                top = if (isFirst) -extent else 0f,
                right = size.width + extent,
                bottom = if (isLast) size.height + extent else size.height,
            ) {
                translate(top = topOffset) {
                    painters.forEach { painter ->
                        with(painter) { draw(drawSize) }
                    }
                }
            }
        }
    }
}
