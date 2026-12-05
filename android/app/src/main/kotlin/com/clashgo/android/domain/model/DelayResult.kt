package com.clashgo.android.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class DelayResult(
    val delay: Int = 0,
)

@Serializable
data class TestedDelay(
    val delay: Int,
    val revision: Long,
    // 最近一次测速失败：delay 仍是最后一次测通的值（从未测通则为 -1），
    // 界面据此标记为「上次值」，不能用 -1 抹掉历史结果。
    val failed: Boolean = false,
)
