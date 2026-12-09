package com.clashgo.android.ui.screen.subscription

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.clashgo.android.R
import com.clashgo.android.viewmodel.ProfileOperation
import com.clashgo.android.viewmodel.SubscriptionViewModel

// 导入、单条更新、编辑与批量更新都由同一个 ViewModel 驱动，弹窗只能在导航层挂一个：
// 每个入口页各挂一份时，添加页压在订阅页上会同时出现两个窗口。
// 单条更新不弹窗，由订阅项自己的更新按钮转圈；这里只覆盖批量更新与导入、编辑。
@Composable
fun SubscriptionProgressDialog(viewModel: SubscriptionViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val batch = uiState.updateAll
    val title = stringResource(
        when {
            batch != null -> R.string.subscription_updating_title
            uiState.operation == ProfileOperation.Update -> R.string.subscription_update_config
            uiState.operation == ProfileOperation.Edit -> R.string.subscription_apply_config
            else -> R.string.subscription_import_config
        },
    )
    val step = if (batch != null) {
        val label = stringResource(
            R.string.subscription_updating_progress,
            batch.currentName,
            batch.completed + 1,
            batch.total,
        )
        batch.currentStep?.let { "$label\n${importStepLabel(it)}" } ?: label
    } else {
        uiState.importProgress?.let { importStepLabel(it) } ?: stringResource(R.string.common_processing)
    }

    ImportProgressDialog(
        show = batch != null || (uiState.isLoading && uiState.operation != ProfileOperation.Update),
        step = step,
        title = title,
        onCancel = viewModel::cancelCurrentUpdate,
    )
}
