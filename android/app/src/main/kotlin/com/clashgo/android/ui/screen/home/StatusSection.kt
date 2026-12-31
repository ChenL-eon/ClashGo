package com.clashgo.android.ui.screen.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.clashgo.android.R
import com.clashgo.android.ui.component.cardShadow
import com.clashgo.android.ui.icon.AppIcons
import com.clashgo.android.ui.theme.RunState
import com.clashgo.android.ui.theme.StatusColors
import com.clashgo.android.ui.util.TestTags
import com.clashgo.android.util.FormatUtils
import com.clashgo.android.viewmodel.HomeUiState
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.squircleBackground
import top.yukonga.miuix.kmp.squircle.squircleClip
import top.yukonga.miuix.kmp.theme.MiuixTheme

enum class HomeControlAction(val labelRes: Int) {
    Start(R.string.home_starting),
    Stop(R.string.home_stopping),
}

private enum class StatusActionVisual { Play, Stop, Pending }

fun LazyListScope.statusSection(
    state: HomeUiState = HomeUiState(),
    uptime: String = "00:00:00",
    onStart: () -> Unit = {},
    onStop: () -> Unit = {},
    currentNodeDelay: Int? = null,
    currentNodeDelayStale: Boolean = false,
) {
    item(key = "status") {
        StatusContent(state, uptime, onStart, onStop, currentNodeDelay, currentNodeDelayStale)
    }
}

@Composable
private fun StatusContent(
    state: HomeUiState,
    uptime: String,
    onStart: () -> Unit,
    onStop: () -> Unit,
    currentNodeDelay: Int?,
    currentNodeDelayStale: Boolean,
) {
    val isRunning = state.isRunning
    val isStarting = state.isStarting
    val isStopping = state.isStopping

    val runState = when {
        isStarting || isStopping -> RunState.Pending
        isRunning -> RunState.Running
        else -> RunState.Stopped
    }
    val transitioning = isStarting || isStopping
    var lastRunningUptime by remember { mutableStateOf("00:00:00") }
    LaunchedEffect(isRunning, uptime) {
        if (isRunning) lastRunningUptime = uptime
    }
    val pending = when {
        isStopping -> HomeControlAction.Stop
        isStarting -> HomeControlAction.Start
        else -> null
    }
    val statusTint = when {
        pending == HomeControlAction.Stop -> StatusColors.warning
        pending != null -> MiuixTheme.colorScheme.primary
        runState == RunState.Stopped -> StatusColors.neutral
        else -> StatusColors.runState(runState)
    }
    val phase = remember { Animatable(0f) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(isRunning, transitioning, lifecycle) {
        if (isRunning || transitioning) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (isActive) {
                    phase.snapTo(0f)
                    phase.animateTo(1f, tween(1450, easing = FastOutSlowInEasing))
                }
            }
        }
    }

    val exitIpText = state.exitIp.ifEmpty { NO_VALUE }
    val nodeDelayStale = currentNodeDelay != null && currentNodeDelay > 0 && currentNodeDelayStale
    val nodeDelayText = when {
        currentNodeDelay == null -> NO_VALUE
        currentNodeDelay < 0 -> stringResource(R.string.proxy_timeout)
        nodeDelayStale -> "${FormatUtils.formatLatency(currentNodeDelay)}*"
        else -> FormatUtils.formatLatency(currentNodeDelay)
    }
    val nodeDelayColor = if (nodeDelayStale) StatusColors.warning else StatusColors.delay(currentNodeDelay)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(top = 12.dp, bottom = 6.dp)
            .testTag(TestTags.Home.STATUS_CARD)
            .cardShadow(RoundedCornerShape(22.dp)),
        cornerRadius = 22.dp,
        insideMargin = PaddingValues(0.dp),
    ) {
        Box(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(20.dp)) {
                Column(Modifier.fillMaxWidth().padding(end = 104.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Spacer(Modifier.size(10.dp).drawWithCache {
                            onDrawBehind {
                                if (isRunning || transitioning) {
                                    drawCircle(
                                        statusTint.copy(alpha = (1f - phase.value) * 0.35f),
                                        radius = size.width * (0.5f + phase.value * 0.55f),
                                    )
                                }
                                drawCircle(statusTint)
                            }
                        })
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = when {
                                pending != null -> stringResource(pending.labelRes)
                                isRunning -> stringResource(R.string.home_running)
                                else -> stringResource(R.string.home_stopped)
                            },
                            fontSize = 22.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MiuixTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(18.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(modifier = Modifier.weight(1.2f)) {
                            StatusFieldLabel(AppIcons.StatusClock, stringResource(R.string.home_uptime))
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = when {
                                    isRunning -> uptime
                                    transitioning -> lastRunningUptime
                                    else -> "00:00:00"
                                },
                                modifier = Modifier.fillMaxWidth(),
                                style = StatusValueStyle,
                                autoSize = TextAutoSize.StepBased(minFontSize = 18.sp, maxFontSize = 22.sp, stepSize = 1.sp),
                                color = MiuixTheme.colorScheme.onSurface,
                                maxLines = 1,
                            )
                        }
                        Column(modifier = Modifier.weight(0.8f)) {
                            StatusFieldLabel(AppIcons.StatusSubscription, stringResource(R.string.home_active_profile))
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = state.profileName.ifEmpty { NO_VALUE },
                                modifier = Modifier.fillMaxWidth(),
                                style = StatusValueStyle.copy(fontSize = 16.sp, lineHeight = 30.sp),
                                color = MiuixTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider()
                }
                Spacer(Modifier.height(22.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().height(26.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (transitioning) {
                        CircularProgressIndicator(
                            size = 14.dp,
                            strokeWidth = 1.5.dp,
                            colors = ProgressIndicatorDefaults.progressIndicatorColors(
                                foregroundColor = statusTint,
                                backgroundColor = Color.Transparent,
                            ),
                        )
                        StatusDetailLine(
                            stringResource(if (isStopping) R.string.home_releasing_resources else R.string.home_establishing_connection),
                            Modifier.weight(1f),
                            tint = statusTint,
                        )
                    } else {
                        if (state.exitIp.isNotEmpty()) {
                            Text(
                                text = countryOrRegionFlag(state.exitCountryCode),
                                style = StatusDetailStyle.copy(fontSize = 20.sp, lineHeight = 26.sp),
                                color = MiuixTheme.colorScheme.onSurface,
                                maxLines = 1,
                            )
                        }
                        Text(
                            text = exitIpText,
                            modifier = Modifier.weight(1f),
                            fontSize = 16.sp,
                            letterSpacing = 0.sp,
                            style = StatusDetailStyle.copy(lineHeight = 26.sp),
                            autoSize = TextAutoSize.StepBased(
                                minFontSize = 10.sp,
                                maxFontSize = 16.sp,
                                stepSize = 0.5.sp,
                            ),
                            color = MiuixTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (isRunning) {
                            Text(
                                text = nodeDelayText,
                                fontSize = 15.sp,
                                letterSpacing = 0.sp,
                                style = StatusDetailStyle.copy(lineHeight = 26.sp),
                                color = nodeDelayColor,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
            Box(Modifier.align(Alignment.CenterEnd).padding(end = 20.dp)) {
                StatusActionButton(isRunning, isStarting, isStopping, onStart, onStop)
            }
            if (transitioning) {
                Spacer(Modifier.matchParentSize().drawWithCache {
                    val beamWidth = size.width * 0.4f
                    val beam = Brush.horizontalGradient(listOf(Color.Transparent, statusTint, Color.Transparent), 0f, beamWidth)
                    onDrawBehind {
                        val height = 3.dp.toPx()
                        drawRect(statusTint.copy(alpha = 0.08f), topLeft = Offset(0f, size.height - height), size = Size(size.width, height))
                        val left = -beamWidth + (size.width + beamWidth) * phase.value
                        translate(left, size.height - height) {
                            drawRect(beam, size = Size(beamWidth, height))
                        }
                    }
                })
            }
        }
    }
}

@Composable
private fun StatusActionButton(
    isRunning: Boolean,
    isStarting: Boolean,
    isStopping: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit,
) {
    val transitioning = isStarting || isStopping
    // 停止中已经进入关停流程，语义上仍归「停止」按钮；启动中归「启动」。
    val stopAction = isStopping || (isRunning && !isStarting)
    val label = stringResource(if (stopAction) R.string.home_stop else R.string.home_start)
    val primary = MiuixTheme.colorScheme.primary
    val visual = when {
        transitioning -> StatusActionVisual.Pending
        stopAction -> StatusActionVisual.Stop
        else -> StatusActionVisual.Play
    }
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale = animateFloatAsState(
        targetValue = if (pressed) 0.93f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 600f),
        label = "HomeStatusActionPress",
    )
    // 每次点击启停触发一次短促光晕环，过渡结束即停，不持续占用帧循环。
    val pulse = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    Box(
        modifier = Modifier
            .size(88.dp)
            .graphicsLayer {
                scaleX = pressScale.value
                scaleY = pressScale.value
            }
            .drawBehind {
                val buttonRadius = size.minDimension / 2f
                val glowRadius = buttonRadius + 10.dp.toPx()
                val pulseProgress = pulse.value
                val boost = (1f - pulseProgress).coerceAtLeast(0f) * 0.12f
                drawCircle(
                    brush = Brush.radialGradient(
                        colorStops = arrayOf(
                            0f to primary.copy(alpha = 0.24f + boost),
                            buttonRadius / glowRadius to primary.copy(alpha = 0.18f + boost),
                            1f to Color.Transparent,
                        ),
                        center = center,
                        radius = glowRadius,
                    ),
                    radius = glowRadius,
                )
                if (pulseProgress < 1f) {
                    drawCircle(
                        color = primary.copy(alpha = 0.28f * (1f - pulseProgress)),
                        radius = buttonRadius + 4.dp.toPx() + 12.dp.toPx() * pulseProgress,
                        style = Stroke(width = 2.dp.toPx()),
                    )
                }
            }
            .squircleBackground(primary, 50.dp)
            .squircleClip(50.dp)
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                enabled = !transitioning,
                onClickLabel = label,
                role = Role.Button,
                onClick = {
                    scope.launch {
                        pulse.snapTo(0f)
                        pulse.animateTo(1f, tween(durationMillis = 560, easing = FastOutSlowInEasing))
                    }
                    if (stopAction) onStop() else onStart()
                },
            )
            .testTag(if (stopAction) TestTags.Home.STOP else TestTags.Home.START),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = visual,
            modifier = Modifier.size(36.dp),
            transitionSpec = {
                (fadeIn(tween(160, easing = FastOutSlowInEasing)) +
                    scaleIn(
                        initialScale = 0.7f,
                        animationSpec = spring(dampingRatio = 0.65f, stiffness = 520f),
                    )) togetherWith
                    (fadeOut(tween(110, easing = FastOutSlowInEasing)) +
                        scaleOut(targetScale = 0.85f, animationSpec = tween(110, easing = FastOutSlowInEasing)))
            },
            contentAlignment = Alignment.Center,
            label = "HomeStatusActionVisual",
        ) { target ->
            when (target) {
                StatusActionVisual.Pending -> CircularProgressIndicator(
                    size = 34.dp,
                    strokeWidth = 3.dp,
                    colors = ProgressIndicatorDefaults.progressIndicatorColors(
                        foregroundColor = MiuixTheme.colorScheme.onPrimary,
                        backgroundColor = Color.Transparent,
                    ),
                )

                StatusActionVisual.Play, StatusActionVisual.Stop -> Icon(
                    imageVector = if (target == StatusActionVisual.Stop) AppIcons.Stop else AppIcons.Play,
                    contentDescription = label,
                    modifier = Modifier.size(36.dp),
                    tint = MiuixTheme.colorScheme.onPrimary,
                )
            }
        }
    }
}

@Composable
private fun StatusFieldLabel(icon: ImageVector, text: String, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(icon, null, Modifier.size(12.dp), tint = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        StatusDetailLine(text)
    }
}

@Composable
private fun StatusDetailLine(text: String, modifier: Modifier = Modifier, tint: Color = Color.Unspecified) {
    Text(
        text = text,
        modifier = modifier,
        fontSize = 11.sp,
        letterSpacing = 0.sp,
        style = StatusDetailStyle,
        color = if (tint == Color.Unspecified) MiuixTheme.colorScheme.onSurfaceVariantSummary else tint,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

private fun countryOrRegionFlag(code: String): String {
    val normalized = code.trim().uppercase()
    if (normalized.length != 2 || normalized.any { it !in 'A'..'Z' }) return "🌐"
    val first = 0x1F1E6 + (normalized[0] - 'A')
    val second = 0x1F1E6 + (normalized[1] - 'A')
    return String(Character.toChars(first)) + String(Character.toChars(second))
}

private const val NO_VALUE = "--"

private val StatusValueStyle = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontSize = 22.sp,
    lineHeight = 30.sp,
    fontWeight = FontWeight.SemiBold,
    fontFeatureSettings = "tnum",
    letterSpacing = 0.sp,
    platformStyle = PlatformTextStyle(includeFontPadding = false),
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
)

private val StatusDetailStyle = StatusValueStyle.copy(
    fontSize = 11.sp,
    lineHeight = 18.sp,
    fontWeight = FontWeight.Medium,
)