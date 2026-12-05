package com.clashgo.android.ui.screen.subscription

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

// 订阅列表的长按拖动排序。拖动位移逐帧变化，只能由 graphicsLayer 在绘制阶段读取，
// 组合期读会让整张列表每帧重组。
internal class SubscriptionReorderState(
    private val listState: LazyListState,
    private val scope: CoroutineScope,
    private val haptics: HapticFeedback,
    density: Density,
) {
    var draggedId by mutableStateOf<String?>(null)
        private set

    internal val dragOffsetY = mutableFloatStateOf(0f)

    // 由调用方在每次重组时刷新：当前展示顺序与跨格后的回调。
    internal var ids: List<String> = emptyList()
    internal var onMove: (from: Int, to: Int) -> Unit = { _, _ -> }
    internal var onFinished: () -> Unit = {}

    private val edgeThreshold = with(density) { 72.dp.toPx() }
    private val scrollStep = with(density) { 8.dp.toPx() }
    private var edgeDirection = 0
    private var scrollJob: Job? = null

    fun start(id: String) {
        if (id !in ids) return
        draggedId = id
        dragOffsetY.floatValue = 0f
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    fun drag(deltaY: Float) {
        val id = draggedId ?: return
        dragOffsetY.floatValue += deltaY
        val dragged = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id } ?: return
        val center = dragged.offset + dragOffsetY.floatValue + dragged.size / 2f
        moveToward(id, dragged, center)
        updateEdgeScroll(center)
    }

    fun finish() {
        if (draggedId == null) return
        draggedId = null
        dragOffsetY.floatValue = 0f
        edgeDirection = 0
        scrollJob?.cancel()
        scrollJob = null
        onFinished()
    }

    // 拖到相邻卡片的范围内就换位；换位后按两张卡片的偏移差回补位移，卡片才不会从手指下跳走。
    private fun moveToward(
        id: String,
        dragged: LazyListItemInfo,
        center: Float,
    ) {
        val target = listState.layoutInfo.visibleItemsInfo.firstOrNull { item ->
            val key = item.key as? String
            key != null && key != id && key in ids &&
                center.toInt() in item.offset until (item.offset + item.size)
        } ?: return
        val from = ids.indexOf(id)
        val to = ids.indexOf(target.key as String)
        if (from < 0 || to < 0 || from == to) return
        onMove(from, to)
        dragOffsetY.floatValue += (dragged.offset - target.offset).toFloat()
    }

    // 卡片中心停在列表上下边缘时继续滚动；滚动量同步回补到位移，卡片仍跟着手指。
    private fun updateEdgeScroll(center: Float) {
        val layout = listState.layoutInfo
        val direction = when {
            center < layout.viewportStartOffset + edgeThreshold && listState.canScrollBackward -> -1
            center > layout.viewportEndOffset - edgeThreshold && listState.canScrollForward -> 1
            else -> 0
        }
        if (direction == edgeDirection) return
        edgeDirection = direction
        scrollJob?.cancel()
        scrollJob = null
        if (direction == 0) return
        scrollJob = scope.launch {
            while (isActive) {
                val consumed = listState.scrollBy(direction * scrollStep)
                if (consumed == 0f) break
                dragOffsetY.floatValue += consumed
                val id = draggedId ?: break
                val dragged = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id } ?: break
                moveToward(id, dragged, dragged.offset + dragOffsetY.floatValue + dragged.size / 2f)
                withFrameNanos { }
            }
            if (edgeDirection == direction) edgeDirection = 0
        }
    }
}

// 手势挂在卡片上而不是列表上：列表的滚动节点在卡片外层，长按后移动先被卡片消费，
// 滚动才不会在拖拽开始时把这条手势抢走。
internal fun Modifier.subscriptionReorderItem(state: SubscriptionReorderState, id: String): Modifier =
    pointerInput(state, id) {
        detectDragGesturesAfterLongPress(
            onDragStart = { state.start(id) },
            onDrag = { change, dragAmount ->
                if (state.draggedId == id) {
                    change.consume()
                    state.drag(dragAmount.y)
                }
            },
            onDragEnd = state::finish,
            onDragCancel = state::finish,
        )
    }
