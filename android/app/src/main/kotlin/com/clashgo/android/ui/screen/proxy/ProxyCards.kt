package com.clashgo.android.ui.screen.proxy

import android.icu.text.BreakIterator
import android.util.LruCache
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clashgo.android.R
import com.clashgo.android.ui.component.cardShadow
import com.clashgo.android.ui.icon.AppIcons
import com.clashgo.android.ui.platform.IconLoader
import com.clashgo.android.ui.theme.StatusColors
import com.clashgo.android.ui.util.TestTags
import com.clashgo.android.util.FormatUtils
import com.clashgo.android.viewmodel.ProxyGroupUi
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableSet
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.squircleBackground
import top.yukonga.miuix.kmp.squircle.squircleClip
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun ProxyGroupTabs(
    names: ImmutableList<String>,
    selectedName: String,
    listState: LazyListState,
    onSelect: (String) -> Unit,
) {
    LaunchedEffect(selectedName, names) {
        val index = names.indexOf(selectedName)
        if (index >= 0 && listState.layoutInfo.visibleItemsInfo.none {
                it.index == index && it.offset >= 0 &&
                    it.offset + it.size <= listState.layoutInfo.viewportEndOffset
            }
        ) {
            listState.animateScrollToItem(index)
        }
    }
    LazyRow(
        state = listState,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxWidth().background(MiuixTheme.colorScheme.surface)
            .nestedScroll(GroupTabsScrollConnection).selectableGroup(),
    ) {
        items(names, key = { it }) { name ->
            val selected = name == selectedName
            Box(
                modifier = Modifier
                    .widthIn(max = 220.dp)
                    .selectable(
                        selected = selected,
                        interactionSource = null,
                        indication = null,
                        role = Role.Tab,
                        onClick = { onSelect(name) },
                    )
                    .testTag(TestTags.Proxy.groupTab(name))
                    .padding(horizontal = 12.dp),
            ) {
                Text(
                    text = name,
                    fontSize = 15.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 12.dp, bottom = 15.dp),
                )
                if (selected) {
                    Box(
                        Modifier.matchParentSize().wrapContentHeight(Alignment.Bottom).height(3.dp)
                            .squircleBackground(MiuixTheme.colorScheme.primary, 3.dp),
                    )
                }
            }
        }
    }
}

// 标签到达边缘后仍消费横向余量，避免外层主页 Pager 接管拖动与惯性。
private object GroupTabsScrollConnection : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
        Offset(available.x, 0f)

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity =
        Velocity(available.x, 0f)
}

@Composable
internal fun ProxyGroupHeader(
    group: ProxyGroupUi,
    isExpanded: Boolean,
    isTesting: Boolean,
    failedNodes: ImmutableSet<String>,
    onTestDelay: () -> Unit,
    onLocateCurrent: () -> Unit,
    onUnfix: () -> Unit,
    onToggle: () -> Unit,
) {
    val rotation = animateFloatAsState(
        targetValue = if (isExpanded) 270f else 90f,
        animationSpec = tween(180),
        label = "groupArrow",
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .testTag(TestTags.Proxy.group(group.name))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GroupIcon(icon = group.icon, name = group.name)
        Column(Modifier.weight(1f)) {
            Text(
                text = group.name,
                fontSize = 18.sp,
                lineHeight = 24.sp,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val availableCount = remember(group.delays) {
                group.delays.values.count { it > 0 }
            }
            val count = stringResource(R.string.proxy_node_count, availableCount, group.all.size)
            Text(
                text = listOf(group.type, group.now, count).filter { it.isNotEmpty() }.joinToString(" · "),
                modifier = Modifier.padding(top = 2.dp),
                fontSize = 13.sp,
                lineHeight = 18.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(10.dp))
        if (group.isFixed) {
            IconButton(
                onClick = onUnfix,
                modifier = Modifier.size(36.dp).testTag(TestTags.Proxy.groupUnfix(group.name)),
            ) {
                Icon(
                    imageVector = AppIcons.Unpin,
                    contentDescription = stringResource(R.string.proxy_unfix),
                    modifier = Modifier.size(18.dp),
                    tint = StatusColors.warning,
                )
            }
        }
        val delay = group.delays[group.now]
        val stale = delay != null && delay > 0 && group.now in failedNodes
        val delayColor = if (stale) StatusColors.warning else StatusColors.delay(delay)
        val staleDescription = stringResource(R.string.proxy_delay_stale)
        Box(
            modifier = Modifier
                .height(28.dp)
                .widthIn(min = 36.dp)
                .padding(horizontal = 8.dp)
                .then(
                    if (stale) Modifier.semantics { contentDescription = staleDescription } else Modifier,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = when {
                    delay == null -> "—"
                    delay < 0 -> "-1"
                    stale -> "${FormatUtils.formatLatency(delay)}*"
                    else -> FormatUtils.formatLatency(delay)
                },
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = delayColor,
                maxLines = 1,
            )
        }
        if (isExpanded && group.now.isNotEmpty() && group.now in group.all) {
            IconButton(
                onClick = onLocateCurrent,
                minWidth = 36.dp,
                minHeight = 36.dp,
                modifier = Modifier.testTag(TestTags.Proxy.groupLocate(group.name)),
            ) {
                Icon(
                    imageVector = AppIcons.Locate,
                    contentDescription = stringResource(R.string.proxy_locate_current_node),
                    modifier = Modifier.size(18.dp),
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
        if (isExpanded) {
            IconButton(
                onClick = onTestDelay,
                enabled = !isTesting,
                minWidth = 36.dp,
                minHeight = 36.dp,
                modifier = Modifier.testTag(TestTags.Proxy.groupTest(group.name)),
            ) {
                if (isTesting) {
                    CircularProgressIndicator(size = 14.dp, strokeWidth = 2.dp)
                } else {
                    Icon(
                        imageVector = AppIcons.TestDelay,
                        contentDescription = stringResource(R.string.proxy_test_group_delay),
                        modifier = Modifier.size(18.dp),
                        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        }
        IconButton(
            onClick = onToggle,
            minWidth = 36.dp,
            minHeight = 36.dp,
            backgroundColor = MiuixTheme.colorScheme.surface,
            modifier = Modifier.testTag(TestTags.Proxy.groupToggle(group.name)),
        ) {
            Icon(
                imageVector = AppIcons.ChevronRight,
                contentDescription = stringResource(
                    if (isExpanded) R.string.proxy_collapse_group else R.string.proxy_expand_group,
                ),
                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = rotation.value },
            )
        }
    }
}

@Immutable
internal data class ProxyNodeCellState(
    val name: String,
    val type: String,
    val delay: Int?,
    val isSelected: Boolean,
    val isFixed: Boolean,
    val isSelectable: Boolean,
    val isTesting: Boolean,
    val isStale: Boolean,
)

@Composable
internal fun ProxyNodeRow(
    cells: ImmutableList<ProxyNodeCellState>,
    columnCount: Int,
    nodeSize: Int,
    onTestNodeDelay: (String) -> Unit,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Layout(
        modifier = modifier,
        content = {
            cells.forEach { cell ->
                ProxyNodeCard(
                    name = cell.name,
                    type = cell.type,
                    delay = cell.delay,
                    isSelected = cell.isSelected,
                    isFixed = cell.isFixed,
                    isSelectable = cell.isSelectable,
                    isTesting = cell.isTesting,
                    isStale = cell.isStale,
                    nodeSize = nodeSize,
                    onTestDelay = { onTestNodeDelay(cell.name) },
                    onClick = { onSelect(cell.name) },
                )
            }
        },
    ) { measurables, constraints ->
        val columns = columnCount.coerceIn(1, 3)
        val gap = when (nodeSize) {
            0 -> 8.dp.roundToPx()
            2 -> 12.dp.roundToPx()
            else -> 10.dp.roundToPx()
        }
        val cellWidth = (constraints.maxWidth - gap * (columns - 1)) / columns
        val placeables = measurables.map {
            it.measure(constraints.copy(minWidth = cellWidth, maxWidth = cellWidth, minHeight = 0))
        }
        val height = placeables.maxOfOrNull { it.height } ?: 0
        layout(constraints.maxWidth, height) {
            placeables.forEachIndexed { index, placeable ->
                placeable.placeRelative(index * (cellWidth + gap), 0)
            }
        }
    }
}

@Composable
private fun ProxyNodeCard(
    name: String,
    type: String,
    delay: Int?,
    isSelected: Boolean,
    isFixed: Boolean,
    isSelectable: Boolean,
    isTesting: Boolean,
    isStale: Boolean,
    nodeSize: Int,
    onTestDelay: () -> Unit,
    onClick: () -> Unit,
) {
    val primary = MiuixTheme.colorScheme.primary
    val horizontalPadding = when (nodeSize) { 0 -> 12.dp; 2 -> 16.dp; else -> 14.dp }
    val topPadding = when (nodeSize) { 0 -> 16.dp; 2 -> 20.dp; else -> 18.dp }
    val bottomPadding = when (nodeSize) { 0 -> 10.dp; 2 -> 14.dp; else -> 12.dp }
    val titleFontSize = when (nodeSize) { 0 -> 13.sp; 2 -> 15.sp; else -> 14.sp }
    val titleLineHeight = when (nodeSize) { 0 -> 20.sp; 2 -> 24.sp; else -> 22.sp }
    val detailFontSize = when (nodeSize) { 0 -> 10.sp; 2 -> 12.sp; else -> 11.sp }
    val detailLineHeight = when (nodeSize) { 0 -> 15.sp; 2 -> 19.sp; else -> 17.sp }
    val cardRadius = when (nodeSize) { 0 -> 12.dp; 2 -> 16.dp; else -> 14.dp }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .cardShadow(RoundedCornerShape(cardRadius))
            .squircleSurface(MiuixTheme.colorScheme.surfaceContainer, cardRadius)
            .selectable(selected = isSelected, enabled = isSelectable, role = Role.RadioButton, onClick = onClick)
            .testTag(TestTags.Proxy.node(name)),
    ) {
        if (isSelected) {
            Box(
                Modifier.align(Alignment.CenterStart).width(3.dp).height(28.dp)
                    .squircleBackground(if (isFixed) StatusColors.warning else primary, 2.dp),
            )
        }
        Column(Modifier.padding(start = horizontalPadding, end = horizontalPadding, top = topPadding, bottom = bottomPadding)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = name,
                    modifier = Modifier.weight(1f),
                    fontSize = titleFontSize,
                    lineHeight = titleLineHeight,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (isSelected || isFixed) {
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        imageVector = if (isFixed) AppIcons.Pin else AppIcons.Check,
                        contentDescription = if (isFixed) stringResource(R.string.proxy_fixed) else null,
                        modifier = Modifier.size(if (nodeSize == 0) 12.dp else 14.dp),
                        tint = if (isFixed) StatusColors.warning else primary,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = if (nodeSize == 2) 12.dp else 10.dp)
                    .heightIn(min = if (nodeSize == 0) 20.dp else if (nodeSize == 2) 24.dp else 22.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = type,
                    modifier = Modifier.weight(1f).alignByBaseline(),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = detailFontSize,
                    lineHeight = detailLineHeight,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val stale = isStale && delay != null && delay > 0
                val delayColor = if (stale) StatusColors.warning else StatusColors.delay(delay)
                val label = stringResource(R.string.proxy_test_node_delay)
                val staleDescription = stringResource(R.string.proxy_delay_stale)
                Box(
                    modifier = Modifier
                        .widthIn(min = 44.dp)
                        .alignByBaseline()
                        .then(
                            if (stale) Modifier.semantics { contentDescription = staleDescription } else Modifier,
                        )
                        .clickable(
                            interactionSource = null,
                            indication = null,
                            enabled = !isTesting,
                            onClickLabel = label,
                            role = Role.Button,
                            onClick = onTestDelay,
                        )
                        .testTag(TestTags.Proxy.nodeTest(name)),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    when {
                        isTesting -> CircularProgressIndicator(size = 14.dp, strokeWidth = 2.dp)
                        else -> Text(
                            text = when {
                                delay == null -> "—"
                                delay < 0 -> "-1"
                                stale -> "${FormatUtils.formatLatency(delay)}*"
                                else -> FormatUtils.formatLatency(delay)
                            },
                            fontSize = detailFontSize,
                            lineHeight = detailLineHeight,
                            fontWeight = FontWeight.Medium,
                            color = delayColor,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupIcon(
    icon: String,
    name: String,
) {
    var bitmap by remember(icon) { mutableStateOf<ImageBitmap?>(null) }
    var resolved by remember(icon) { mutableStateOf(false) }

    LaunchedEffect(icon) {
        bitmap = icon.takeIf { it.isNotEmpty() }?.let { IconLoader.loadIcon(it) }
        resolved = true
    }

    // 底色用 surface 与主色混合；纯透明色交给 squircleBackground 会画不出底板。
    val tint = lerp(MiuixTheme.colorScheme.surface, MiuixTheme.colorScheme.primary, 0.16f)

    Box(
        modifier = Modifier.size(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        val image = bitmap
        when {
            image != null -> Image(
                bitmap = image,
                contentDescription = null,
                modifier = Modifier
                    .size(32.dp)
                    .squircleClip(8.dp),
            )
            // 有图标但还没拉回来时先留空，免得首字闪一下又换成图标。
            icon.isNotEmpty() && !resolved -> Unit
            // 订阅没带 icon 的组（以及图标拉取失败的组）用组名首字顶位，
            // 不然长列表里一排组头全靠读名字区分。
            else -> Box(
                modifier = Modifier
                    .size(32.dp)
                    .squircleBackground(tint, 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = groupInitial(name),
                    modifier = Modifier.clearAndSetSemantics { },
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.primary,
                    maxLines = 1,
                )
            }
        }
    }
    Spacer(Modifier.width(12.dp))
}

// 组名首字解析涉及 ICU BreakIterator 实例化，按组名缓存结果（组数量级有限）。
private val groupInitialCache = LruCache<String, String>(64)

// 组名可能以 Emoji 或空白开头：按字符簇切分，旗帜、ZWJ 组合才不会只取到半个码点；
// 这些前缀在标题里已经显示，图标位跳过它们取第一个真正的字，免得一格里同一个 Emoji 出现两遍。
private fun groupInitial(name: String): String {
    groupInitialCache.get(name)?.let { return it }
    val trimmed = name.trimStart()
    if (trimmed.isEmpty()) return "#"
    val iterator = BreakIterator.getCharacterInstance()
    iterator.setText(trimmed)
    var start = iterator.first()
    var end = iterator.next()
    var first: String? = null
    var result: String? = null
    while (end != BreakIterator.DONE) {
        val cluster = trimmed.substring(start, end)
        if (first == null) first = cluster
        if (Character.isLetterOrDigit(cluster.codePointAt(0))) {
            result = cluster.uppercase()
            break
        }
        start = end
        end = iterator.next()
    }
    val computed = result ?: (first ?: trimmed).uppercase()
    groupInitialCache.put(name, computed)
    return computed
}
