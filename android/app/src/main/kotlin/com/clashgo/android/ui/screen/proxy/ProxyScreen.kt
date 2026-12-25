package com.clashgo.android.ui.screen.proxy

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.clashgo.android.R
import com.clashgo.android.platform.showToast
import com.clashgo.android.ui.component.AdaptiveTopAppBar
import com.clashgo.android.ui.component.CardSegment
import com.clashgo.android.ui.component.blur.BlurredBar
import com.clashgo.android.ui.component.blur.rememberBlurBackdrop
import com.clashgo.android.ui.icon.AppIcons
import com.clashgo.android.ui.theme.StatusColors
import com.clashgo.android.ui.util.TestTags
import com.clashgo.android.ui.util.WideContentBox
import com.clashgo.android.viewmodel.ProxyGroupUi
import com.clashgo.android.viewmodel.ProxyUiState
import com.clashgo.android.viewmodel.ProxyViewModel
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toPersistentList
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Composable
fun ProxyScreen(
    modifier: Modifier = Modifier,
    bottomPadding: Dp = 0.dp,
    viewModel: ProxyViewModel? = null,
    mode: String = "",
) {
    val uiState = viewModel?.uiState?.collectAsStateWithLifecycle()?.value ?: ProxyUiState()
    val resources = LocalResources.current
    LaunchedEffect(uiState.error, resources) {
        if (uiState.error.isNotEmpty()) {
            showToast(resources.getString(R.string.proxy_request_failed, uiState.error), long = true)
            viewModel?.clearError()
        }
    }
    val sortOption = viewModel?.sortOption?.collectAsStateWithLifecycle()?.value ?: 0
    val nodeSize = viewModel?.nodeSize?.collectAsStateWithLifecycle()?.value ?: 1
    // 尺寸同时决定列数：紧凑排三列、标准两列、宽松一列，卡片留白与列宽一起变化。
    val columnCount = columnsForNodeSize(nodeSize)
    val groupTabs = viewModel?.groupTabs?.collectAsStateWithLifecycle()?.value != false
    val hideUnavailable = viewModel?.hideUnavailableNodes?.collectAsStateWithLifecycle()?.value == true
    val showGlobalGroup = viewModel?.showGlobalGroup?.collectAsStateWithLifecycle()?.value != false
    val scrollBehavior = MiuixScrollBehavior()
    val globalModeActive = uiState.mode == ProxyViewModel.MODE_GLOBAL
    val groups = remember(uiState.groups, globalModeActive, showGlobalGroup) {
        if (showGlobalGroup || globalModeActive) {
            uiState.groups
        } else {
            uiState.groups.filter { it.name != ProxyViewModel.GLOBAL_GROUP }.toPersistentList()
        }
    }

    val modeHintRes = when (mode.lowercase()) {
        ProxyViewModel.MODE_DIRECT -> R.string.proxy_mode_direct_hint
        ProxyViewModel.MODE_GLOBAL -> R.string.proxy_mode_global_hint
        else -> null
    }
    LaunchedEffect(mode) { viewModel?.updateDisplayMode(mode) }

    var showSettings by remember { mutableStateOf(false) }

    val expandedGroups = viewModel?.expandedGroups?.collectAsStateWithLifecycle()?.value ?: persistentSetOf()

    val selectedGroupName = viewModel?.selectedGroupName?.collectAsStateWithLifecycle()?.value.orEmpty()
    var searchVisible by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var scrollToSelectedRequest by remember { mutableStateOf(0) }
    var scrollTargetGroupName by remember { mutableStateOf<String?>(null) }
    val visibleGroups = remember(groups, query) { filterGroups(groups, query) }
    val selectedGroup = visibleGroups.firstOrNull { it.name == selectedGroupName } ?: visibleGroups.firstOrNull()
    val groupNames = remember(visibleGroups) { visibleGroups.map { it.name }.toPersistentList() }
    val tabsState = rememberLazyListState()
    val scrollStates = rememberSaveableStateHolder()
    LaunchedEffect(globalModeActive) {
        if (globalModeActive) viewModel?.updateSelectedGroupName(ProxyViewModel.GLOBAL_GROUP)
    }
    val backdrop = rememberBlurBackdrop()
    val blurActive = backdrop != null
    val barColor = if (blurActive) Color.Transparent else MiuixTheme.colorScheme.surface

    Scaffold(
        modifier = modifier,
        topBar = {
            BlurredBar(backdrop = backdrop, blurActive = blurActive) {
                Column {
                    AdaptiveTopAppBar(
                        title = stringResource(R.string.proxy_title),
                        compact = searchVisible,
                        color = barColor,
                        scrollBehavior = scrollBehavior,
                        navigationIcon = {
                            if (groupTabs && selectedGroup?.isFixed == true) {
                                IconButton(
                                    onClick = { viewModel?.unfixProxy(selectedGroup.name) },
                                    modifier = Modifier.testTag(TestTags.Proxy.groupUnfix(selectedGroup.name)),
                                ) {
                                    Icon(
                                        imageVector = AppIcons.Unpin,
                                        contentDescription = stringResource(R.string.proxy_unfix),
                                        tint = StatusColors.warning,
                                    )
                                }
                            }
                        },
                        actions = {
                            // 列表风格的每个组头自带测速按钮，顶栏全量入口只在标签风格保留。
                            if (groupTabs) {
                                val canTestAllDelays = uiState.groups.isNotEmpty() && !uiState.isTestingAllDelays
                                IconButton(
                                    onClick = { viewModel?.testAllDelays() },
                                    enabled = canTestAllDelays,
                                    modifier = Modifier.testTag(TestTags.Proxy.TEST_ALL_DELAYS),
                                ) {
                                    Icon(
                                        imageVector = AppIcons.TestDelay,
                                        contentDescription = stringResource(R.string.proxy_test_all_delays),
                                        modifier = Modifier.size(24.dp),
                                        tint = if (canTestAllDelays) MiuixTheme.colorScheme.onSurface
                                        else MiuixTheme.colorScheme.disabledOnSecondaryVariant,
                                    )
                                }
                            }
                            IconButton(
                                onClick = {
                                    searchVisible = !searchVisible
                                    if (!searchVisible) query = ""
                                },
                                modifier = Modifier.testTag(TestTags.Proxy.SEARCH),
                                holdDownState = searchVisible,
                            ) {
                                Icon(
                                    imageVector = AppIcons.Search,
                                    contentDescription = stringResource(R.string.proxy_search_groups),
                                    tint = MiuixTheme.colorScheme.onSurface,
                                )
                            }

                            Box {
                                IconButton(
                                    onClick = { showSettings = true },
                                    modifier = Modifier.testTag(TestTags.Proxy.SETTINGS),
                                    holdDownState = showSettings,
                                ) {
                                    Icon(
                                        imageVector = AppIcons.More,
                                        contentDescription = stringResource(R.string.proxy_settings_title),
                                        tint = MiuixTheme.colorScheme.onSurface,
                                    )
                                }
                                ProxySettingsMenu(
                                    show = showSettings,
                                    onDismissRequest = { showSettings = false },
                                    mode = mode,
                                    groupTabs = groupTabs,
                                    onGroupTabsChange = { viewModel?.updateGroupTabs(it) },
                                    nodeSize = nodeSize,
                                    onNodeSizeChange = { viewModel?.updateNodeSize(it) },
                                    onScrollToSelected = {
                                        scrollTargetGroupName = selectedGroup?.name
                                        scrollToSelectedRequest++
                                    },
                                    hideUnavailable = hideUnavailable,
                                    onHideUnavailableChange = { viewModel?.updateHideUnavailableNodes(it) },
                                    showGlobalGroup = showGlobalGroup,
                                    onShowGlobalGroupChange = { viewModel?.updateShowGlobalGroup(it) },
                                    sortOption = sortOption,
                                    onSortOptionChange = { viewModel?.updateSortOption(it) },
                                )
                            }
                        },
                    )
                    if (groupTabs && selectedGroup != null) {
                        ProxyGroupTabs(
                            names = groupNames,
                            selectedName = selectedGroup.name,
                            listState = tabsState,
                            onSelect = { viewModel?.updateSelectedGroupName(it) },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        WideContentBox(
            modifier = if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier,
        ) { sidePadding ->
            AnimatedContent(
                targetState = if (groupTabs) selectedGroup else null,
                contentKey = { it?.let { group -> "group:${group.name}" } ?: "list" },
                transitionSpec = {
                    (fadeIn(tween(200)) togetherWith fadeOut(tween(150))).using(null)
                },
                modifier = Modifier.fillMaxSize(),
                label = "proxyGroupContent",
            ) { contentGroup ->
                // 淡出内容保留自己的组快照，不能读取新选中组的节点行。
                val tabContent = contentGroup != null
                val displayedGroups = if (tabContent) listOf(contentGroup) else visibleGroups
                // 普通测速回填不应使默认排序失效。
                // 只给会渲染节点行的组分行：收起的组算了也没人读，而列表模式下切页会把全部可见组算一遍。
                val rowsByGroup = displayedGroups
                    .filter { tabContent || it.name in expandedGroups }
                    .associate { group ->
                        val rows = key(group.name) {
                            val relevantDelays = group.delays.takeIf { hideUnavailable || sortOption / 2 == 2 }
                            remember(group.all, relevantDelays, query, sortOption, hideUnavailable, columnCount) {
                                buildNodeRows(group, query, sortOption, hideUnavailable, columnCount)
                            }
                        }
                        group.name to rows
                    }
                val scrollKey = if (tabContent) "group:${contentGroup.name}" else "list"
                scrollStates.SaveableStateProvider(scrollKey) {
                    val position = remember(scrollKey) { viewModel?.scrollPosition(scrollKey) ?: (0 to 0) }
                    val listState = rememberLazyListState(position.first, position.second)
                    LaunchedEffect(listState, scrollKey) {
                        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
                            .collect { (index, offset) -> viewModel?.updateScrollPosition(scrollKey, index, offset) }
                    }
                    LaunchedEffect(searchVisible) {
                        if (searchVisible) listState.scrollToItem(0)
                    }
                    LaunchedEffect(
                        scrollToSelectedRequest,
                        scrollTargetGroupName,
                        expandedGroups,
                        query,
                        searchVisible,
                        sortOption,
                        hideUnavailable,
                        columnCount,
                    ) {
                        if (scrollToSelectedRequest == 0) return@LaunchedEffect
                        val target = scrollTargetGroupName
                            ?.let { name -> visibleGroups.firstOrNull { it.name == name } }
                            ?: selectedGroup
                        if (target == null) {
                            scrollToSelectedRequest = 0
                            scrollTargetGroupName = null
                            return@LaunchedEffect
                        }
                        if (!tabContent && target.name !in expandedGroups) {
                            viewModel?.toggleExpandedGroup(target.name)
                            return@LaunchedEffect
                        }
                        val rows = rowsByGroup[target.name]
                        if (rows == null) {
                            scrollToSelectedRequest = 0
                            scrollTargetGroupName = null
                            return@LaunchedEffect
                        }
                        var index = (if (tabContent && !searchVisible) 1 else 0) +
                            (if (searchVisible) 1 else 0) +
                            (if (modeHintRes != null) 1 else 0) +
                            (if (visibleGroups.isEmpty()) 1 else 0)
                        if (!tabContent) {
                            for (group in displayedGroups) {
                                if (group.name == target.name) break
                                index += 1
                                if (group.name in expandedGroups) {
                                    val precedingRows = rowsByGroup[group.name]
                                    index += if (precedingRows.isNullOrEmpty()) 1 else precedingRows.size
                                }
                            }
                            index += 1
                        }
                        val rowIndex = rows.indexOfFirst { target.now in it }
                        if (rowIndex >= 0) {
                            listState.animateScrollToItem(index + rowIndex)
                        } else if (!tabContent) {
                            listState.animateScrollToItem(index - 1)
                        }
                        scrollToSelectedRequest = 0
                        scrollTargetGroupName = null
                    }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize()
                            .scrollEndHaptic().overScrollVertical()
                            .nestedScroll(scrollBehavior.nestedScrollConnection),
                        contentPadding = PaddingValues(
                            top = innerPadding.calculateTopPadding(),
                            bottom = bottomPadding,
                            start = sidePadding,
                            end = sidePadding,
                        ),
                    ) {
                        if (tabContent && !searchVisible) {
                            item(key = "top_spacer") { Spacer(Modifier.height(12.dp)) }
                        }
                        if (searchVisible) {
                            item(key = "search", contentType = "search") {
                                val focusRequester = remember { FocusRequester() }
                                TextField(
                                    value = query,
                                    onValueChange = { query = it },
                                    modifier = Modifier.fillMaxWidth().padding(12.dp)
                                        .focusRequester(focusRequester)
                                        .testTag(TestTags.Proxy.SEARCH_FIELD),
                                    label = stringResource(R.string.proxy_search_groups),
                                    useLabelAsPlaceholder = true,
                                )
                                LaunchedEffect(Unit) { focusRequester.requestFocus() }
                            }
                        }
                        if (modeHintRes != null) {
                            item(key = "mode_hint", contentType = "hint") {
                                Text(
                                    text = stringResource(modeHintRes),
                                    fontSize = 12.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                                )
                            }
                        }
                        if (visibleGroups.isEmpty()) {
                            item(key = "empty") {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(
                                        text = stringResource(
                                            if (groups.isEmpty()) R.string.proxy_no_groups else R.string.proxy_no_matching_groups,
                                        ),
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    )
                                }
                            }
                        }
                        displayedGroups.forEach { group ->
                            val expanded = tabContent || group.name in expandedGroups
                            if (!tabContent) {
                                item(key = "group:${group.name}", contentType = "group") {
                                    CardSegment(
                                        isFirst = true,
                                        isLast = true,
                                        outerTopPadding = 12.dp,
                                        outerBottomPadding = if (expanded) 10.dp else 0.dp,
                                        modifier = Modifier.animateItem(
                                            fadeInSpec = null, fadeOutSpec = null, placementSpec = tween(180),
                                        ),
                                    ) {
                                        ProxyGroupHeader(
                                            group = group,
                                            isExpanded = expanded,
                                            isTesting = group.name in uiState.testingGroups,
                                            failedNodes = uiState.failedDelays,
                                            onTestDelay = { viewModel?.testGroupDelay(group.name) },
                                            onLocateCurrent = {
                                                scrollTargetGroupName = group.name
                                                scrollToSelectedRequest++
                                            },
                                            onUnfix = { viewModel?.unfixProxy(group.name) },
                                            onToggle = { viewModel?.toggleExpandedGroup(group.name) },
                                        )
                                    }
                                }
                            }
                            if (expanded) {
                                val rows = rowsByGroup.getValue(group.name)
                                if (rows.isEmpty()) {
                                    item(key = "empty:${group.name}", contentType = "hint") {
                                        Text(
                                            text = stringResource(R.string.proxy_no_matching_nodes),
                                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            fontSize = 13.sp,
                                        )
                                    }
                                }
                                items(
                                    count = rows.size,
                                    key = { nodeRowKey(group.name, rows[it]) },
                                    contentType = { "nodes" },
                                ) { index ->
                                    val row = rows[index]
                                    val cells = row.map { name ->
                                        ProxyNodeCellState(
                                            name = name,
                                            type = group.nodeTypes[name].orEmpty(),
                                            delay = group.delays[name],
                                            isSelected = name == group.now,
                                            isFixed = name == group.fixed,
                                            isSelectable = group.isSelectable,
                                            isTesting = name in uiState.testingNodes,
                                            isStale = name in uiState.failedDelays,
                                        )
                                    }.toPersistentList()
                                    ProxyNodeRow(
                                        cells = cells,
                                        columnCount = columnCount,
                                        nodeSize = nodeSize,
                                        onTestNodeDelay = { viewModel?.testNodeDelay(it) },
                                        onSelect = { viewModel?.selectProxy(group.name, it) },
                                        modifier = Modifier
                                            .animateItem(fadeInSpec = tween(150), fadeOutSpec = null, placementSpec = tween(180))
                                            .padding(horizontal = if (tabContent) 12.dp else 20.dp)
                                            .padding(bottom = if (nodeSize == 0) 8.dp else if (nodeSize == 2) 12.dp else 10.dp),
                                    )
                                }
                            }
                        }
                        item(key = "bottom_spacer") { Spacer(Modifier.height(12.dp)) }
                    }
                }
            }
        }
    }
}

// 行 key 由行内节点名生成（与行下标无关），用长度前缀避免名称含分隔符时碰撞；
// 按延迟排序或过滤隐藏后仍能把同一行识别为同一项，驱动位置动画。
private fun nodeRowKey(groupName: String, row: ImmutableList<String>): String = buildString {
    append("nodes:").append(groupName.length).append(':').append(groupName)
    row.forEach { append(it.length).append(':').append(it) }
}

private fun columnsForNodeSize(nodeSize: Int): Int = when (nodeSize) {
    0 -> 3
    2 -> 1
    else -> 2
}

private fun filterGroups(
    groups: ImmutableList<ProxyGroupUi>,
    query: String,
): List<ProxyGroupUi> {
    val trimmed = query.trim()
    if (trimmed.isEmpty()) return groups
    return groups.filter { group ->
        group.name.contains(trimmed, ignoreCase = true) ||
            group.all.any { it.contains(trimmed, ignoreCase = true) }
    }
}

private fun buildNodeRows(
    group: ProxyGroupUi,
    query: String,
    sortOption: Int,
    hideUnavailable: Boolean,
    columnCount: Int,
): ImmutableList<ImmutableList<String>> {
    val trimmed = query.trim()
    val nodes = group.all.filter { name ->
        (!hideUnavailable || (group.delays[name] ?: 0) >= 0) &&
            (trimmed.isEmpty() || group.name.contains(trimmed, true) || name.contains(trimmed, true))
    }
    return sortNodes(nodes, group.delays, sortOption).chunked(columnCount.coerceIn(1, 3))
        .map { it.toPersistentList() }.toPersistentList()
}

private fun sortNodes(
    names: List<String>,
    delays: Map<String, Int>,
    sortOption: Int,
): List<String> {
    val key = sortOption / 2
    val reverse = sortOption % 2 != 0
    return when (key) {
        1 -> {
            val sorted = names.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it })
            if (reverse) sorted.reversed() else sorted
        }

        2 -> {
            val (valid, invalid) = names.partition {
                val d = delays[it]
                d != null && d > 0
            }
            val sortedValid = valid.sortedBy { delays[it] ?: Int.MAX_VALUE }
            val finalValid = if (reverse) sortedValid.reversed() else sortedValid
            finalValid + invalid
        }

        else -> if (reverse) names.reversed() else names
    }
}
