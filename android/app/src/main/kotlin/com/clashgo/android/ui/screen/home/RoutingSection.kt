package com.clashgo.android.ui.screen.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clashgo.android.R
import com.clashgo.android.ui.component.cardShadow
import com.clashgo.android.ui.icon.AppIcons
import com.clashgo.android.ui.theme.StatusColors
import com.clashgo.android.ui.util.TestTags
import com.clashgo.android.viewmodel.HomeUiState
import com.clashgo.android.viewmodel.SpeedSnapshot
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.squircleBackground
import top.yukonga.miuix.kmp.squircle.squircleClip
import top.yukonga.miuix.kmp.theme.MiuixTheme

fun LazyListScope.routingSection(
    state: HomeUiState = HomeUiState(),
    speed: SpeedSnapshot = SpeedSnapshot(),
    currentNode: String = "",
    onNavigateProxy: () -> Unit = {},
    onModeChange: (String) -> Unit = {},
    onSpeedClick: () -> Unit = {},
) {
    item(key = "routing") {
        RoutingCard(state, speed, currentNode, onNavigateProxy, onModeChange, onSpeedClick)
    }
}

@Composable
private fun RoutingCard(
    state: HomeUiState,
    speed: SpeedSnapshot,
    currentNode: String,
    onNavigateProxy: () -> Unit,
    onModeChange: (String) -> Unit,
    onSpeedClick: () -> Unit,
) {
    val isRunning = state.isRunning
    val normalizedMode = state.mode.lowercase()
    val currentMode = if (normalizedMode == "global" || normalizedMode == "direct") normalizedMode else "rule"

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(vertical = 6.dp)
            .testTag(TestTags.Home.ROUTING_CARD)
            .cardShadow(RoundedCornerShape(22.dp)),
        cornerRadius = 22.dp,
        insideMargin = PaddingValues(0.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        onClickLabel = stringResource(R.string.home_current_node),
                        role = Role.Button,
                        onClick = onNavigateProxy,
                    )
                    .testTag(TestTags.Home.CURRENT_NODE)
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RoutingLabel(stringResource(R.string.home_current_node), AppIcons.Pin)
                Spacer(Modifier.width(12.dp))
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = currentNode.ifEmpty { stringResource(R.string.home_node_none) },
                        modifier = Modifier.weight(1f, fill = false),
                        fontSize = 14.sp,
                        fontWeight = if (currentNode.isNotEmpty()) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (currentNode.isNotEmpty()) {
                            MiuixTheme.colorScheme.onSurface
                        } else {
                            MiuixTheme.colorScheme.onSurfaceVariantSummary
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(2.dp))
                    Icon(
                        AppIcons.ChevronRight,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
            HorizontalDivider(modifier = Modifier.padding(horizontal = 20.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RoutingLabel(stringResource(R.string.home_mode), AppIcons.Route)
                Spacer(Modifier.weight(1f))
                ModeSegmentedControl(currentMode = currentMode, onModeChange = onModeChange)
            }
            HorizontalDivider(modifier = Modifier.padding(horizontal = 20.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clipToBounds()
                    .then(
                        if (isRunning) {
                            Modifier.clickable(
                                onClickLabel = stringResource(R.string.home_speed_detail),
                                role = Role.Button,
                                onClick = onSpeedClick,
                            )
                        } else {
                            Modifier
                        },
                    )
                    .testTag(TestTags.Home.SPEED_CARD),
            ) {
                TrafficSparkline(
                    modifier = Modifier.matchParentSize(),
                    history = speed.history,
                    uploadColor = StatusColors.trafficUpload,
                    downloadColor = StatusColors.trafficDownload,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RoutingLabel(stringResource(R.string.home_realtime_traffic), AppIcons.TestDelay)
                    Spacer(Modifier.weight(1f))
                    TrafficValue(speed = speed, isRunning = isRunning)
                }
            }
        }
    }
}

@Composable
private fun RoutingLabel(text: String, icon: ImageVector) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Text(
            text = text,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurface,
            maxLines = 1,
        )
    }
}

@Composable
private fun TrafficValue(speed: SpeedSnapshot, isRunning: Boolean) {
    if (!isRunning) {
        Text(
            text = speed.downloadSpeed,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
        )
        return
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrafficRate(AppIcons.MoveDown, speed.downloadSpeed, StatusColors.trafficDownload)
        TrafficRate(AppIcons.MoveUp, speed.uploadSpeed, StatusColors.trafficUpload)
    }
}

@Composable
private fun TrafficRate(icon: ImageVector, value: String, color: Color) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(14.dp), tint = color)
        Text(
            text = value,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = color,
            maxLines = 1,
        )
    }
}

@Composable
private fun ModeSegmentedControl(currentMode: String, onModeChange: (String) -> Unit) {
    val choices = listOf(
        Triple("rule", stringResource(R.string.proxy_mode_rule), TestTags.Home.PROXY_MODE_RULE),
        Triple("global", stringResource(R.string.proxy_mode_global), TestTags.Home.PROXY_MODE_GLOBAL),
        Triple("direct", stringResource(R.string.proxy_mode_direct), TestTags.Home.PROXY_MODE_DIRECT),
    )
    Row(
        modifier = Modifier
            .squircleBackground(MiuixTheme.colorScheme.surfaceContainerHigh, 50.dp)
            .squircleClip(50.dp)
            .padding(3.dp)
            .selectableGroup()
            .testTag(TestTags.Home.PROXY_MODE_MENU),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        choices.forEach { (value, label, tag) ->
            val selected = value == currentMode
            Text(
                text = label,
                modifier = Modifier
                    .then(if (selected) Modifier.squircleBackground(MiuixTheme.colorScheme.primary, 50.dp) else Modifier)
                    .squircleClip(50.dp)
                    .selectable(
                        selected = selected,
                        role = Role.RadioButton,
                        onClick = { if (!selected) onModeChange(value) },
                    )
                    .testTag(tag)
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
            )
        }
    }
}