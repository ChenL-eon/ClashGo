package com.clashgo.android.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.clashgo.android.platform.showToast
import com.clashgo.android.util.OperationFeedback

@Composable
fun OperationFeedbackHost() {
    val resources = LocalResources.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, resources) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            OperationFeedback.messages.collect { message ->
                showToast(resources.getString(message.resource, message.succeeded, message.failed))
            }
        }
    }
}
