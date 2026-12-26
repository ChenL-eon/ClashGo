package com.clashgo.android.ui.screen.home

import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clashgo.android.R
import com.clashgo.android.ui.theme.ActionKind
import com.clashgo.android.ui.theme.StatusColors
import com.clashgo.android.ui.util.TestTags
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextButtonColors
import top.yukonga.miuix.kmp.basic.VerticalDivider

enum class HomeControlAction(val labelRes: Int) {
    Start(R.string.home_starting),
    Stop(R.string.home_stopping),
    Restart(R.string.home_restarting),
    Reload(R.string.home_reloading),
}

// 启停已经收进状态卡的圆形主按钮，这张卡只剩运行态的两个次要动作。
fun LazyListScope.actionButtonsSection(
    onRestart: () -> Unit = {},
    onReload: () -> Unit = {},
    isRunning: Boolean = false,
) {
    if (!isRunning) return
    item(key = "actions") {
        ActionButtonsRow(onRestart, onReload)
    }
}

@Composable
private fun ActionButtonsRow(
    onRestart: () -> Unit,
    onReload: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(vertical = 6.dp),
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(4.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
        ) {
            FlatActionButton(
                text = stringResource(R.string.home_reload),
                tint = StatusColors.actionButton(ActionKind.Reload).content,
                onClick = onReload,
                modifier = Modifier.weight(1f).testTag(TestTags.Home.RELOAD),
            )
            ActionSeparator()
            FlatActionButton(
                text = stringResource(R.string.home_restart),
                tint = StatusColors.actionButton(ActionKind.Restart).content,
                onClick = onRestart,
                modifier = Modifier.weight(1f).testTag(TestTags.Home.RESTART),
            )
        }
    }
}

@Composable
private fun FlatActionButton(
    text: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TextButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        cornerRadius = 12.dp,
        minHeight = ActionButtonHeight,
        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        textStyle = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold),
        colors = TextButtonColors(
            color = Color.Transparent,
            disabledColor = Color.Transparent,
            textColor = tint,
            disabledTextColor = tint,
        ),
    )
}

@Composable
private fun ActionSeparator() {
    VerticalDivider(
        modifier = Modifier
            .fillMaxHeight()
            .padding(vertical = ActionSeparatorInset),
        thickness = 1.dp,
    )
}

private val ActionButtonHeight = 38.dp

private val ActionSeparatorInset = 6.dp