package com.fanjv.netproxy.feature.proxy.presentation

import android.content.Context
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.ViewModule
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fanjv.netproxy.R
import com.fanjv.netproxy.core.config.policyGroupTypes
import com.fanjv.netproxy.core.ui.component.ACard
import com.fanjv.netproxy.core.ui.component.AEmptyState
import com.fanjv.netproxy.core.ui.component.AFilterChip
import com.fanjv.netproxy.core.ui.component.AHint
import com.fanjv.netproxy.core.ui.component.ARoundButton
import com.fanjv.netproxy.core.ui.component.ASearchField
import com.fanjv.netproxy.core.ui.component.ATopBar
import com.fanjv.netproxy.core.ui.component.AppSnackbarHost
import com.fanjv.netproxy.core.ui.component.SnackbarNoticeEffect
import com.fanjv.netproxy.core.ui.component.rememberAppSnackbarHostState
import com.fanjv.netproxy.core.ui.resolve
import com.fanjv.netproxy.core.ui.theme.appColors
import com.fanjv.netproxy.feature.proxy.data.PolicyGroup
import com.fanjv.netproxy.feature.proxy.data.PolicyMember
import com.fanjv.netproxy.feature.proxy.data.PolicySpeedStore
import com.fanjv.netproxy.navigation.LocalNavigator
import com.fanjv.netproxy.navigation.Route
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text

private const val FILTER_ALL = "__all__"
private const val SORT_DEFAULT = 0
private const val SORT_LATENCY = 3
private const val SORT_SPEED = 4

private val NodeLayout.icon: ImageVector
    get() = when (this) {
        NodeLayout.Grid -> Icons.Rounded.GridView
        NodeLayout.Dense -> Icons.Rounded.ViewModule
        NodeLayout.Single -> Icons.Rounded.ViewAgenda
        NodeLayout.List -> Icons.AutoMirrored.Rounded.ViewList
    }

/** 节点页：按策略组筛选、四种布局切换、分组测延迟/一键测速、搜索与延迟/网速排序。 */
@Composable
internal fun PolicyScreen(
    bottomPadding: Dp,
    isActive: Boolean,
    viewModel: PolicyViewModel,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.current
    val snackbar = rememberAppSnackbarHostState()
    val p = appColors()
    val context = LocalContext.current
    val gridState = rememberLazyGridState()
    val preferences = remember(context) { context.getSharedPreferences("node_display", Context.MODE_PRIVATE) }

    LaunchedEffect(viewModel, context) {
        viewModel.attachSpeedStore(
            PolicySpeedStore(context.getSharedPreferences("policy_speeds", Context.MODE_PRIVATE))
        )
    }

    var layout by remember {
        mutableStateOf(
            NodeLayout.fromKey(preferences.getString("node_layout", null))
                ?: if (preferences.getInt("grid_list_mode", 0) == 1) NodeLayout.List else NodeLayout.Grid
        )
    }
    var showLayoutPicker by remember { mutableStateOf(false) }
    var sortMode by remember {
        mutableIntStateOf(
            preferences.getInt("sort", SORT_DEFAULT).let { saved ->
                if (saved == SORT_LATENCY || saved == SORT_SPEED) saved else SORT_DEFAULT
            }
        )
    }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(FILTER_ALL) }

    SnackbarNoticeEffect(
        eventId = state.noticeId,
        message = state.notice.resolve(),
        isError = state.noticeIsError,
        hostState = snackbar,
        onConsumed = viewModel::clearNotice,
    )

    val groups = state.snapshot?.groups.orEmpty()
    val groupTags = remember(groups) { groups.map { it.tag } }
    val groupTagSet = remember(groupTags) { groupTags.toSet() }
    val activeFilter = filter.takeIf { it == FILTER_ALL || it in groupTags } ?: FILTER_ALL
    val visibleGroups = remember(groups, activeFilter) {
        groups.filter { activeFilter == FILTER_ALL || it.tag == activeFilter }
    }
    val overviewMode = activeFilter == FILTER_ALL && query.isBlank()
    val canTest = state.live && !state.operating && !state.hasActiveManualTest && !state.hasActiveSpeedTest
    // 仅在节点页处于当前可见标签页时运行无限动效，避免 HorizontalPager 离屏缓存持续刷帧。
    val testMotion = rememberTestMotion(isActive && (state.hasActiveManualTest || state.hasActiveSpeedTest))

    LaunchedEffect(activeFilter) {
        gridState.scrollToItem(0)
    }

    // 缓存各分组的筛选与排序结果，避免节点页高频重组时重复遍历与排序。
    val speeds = state.data.speeds
    val visibleMembersByGroup = remember(groups, query, activeFilter, sortMode, state.live, speeds) {
        val text = query.trim().lowercase()
        val liveSort = if (state.live) sortMode else SORT_DEFAULT
        val speedNodes = if (state.live && speeds.coreIdentity == state.data.runtime?.coreIdentity) {
            speeds.nodes
        } else {
            emptyMap()
        }
        groups.associate { group ->
            if (activeFilter != FILTER_ALL && group.tag != activeFilter) return@associate group.tag to emptyList()
            val filtered = group.items.filter { member ->
                if (text.isNotEmpty()) {
                    val haystack = "${member.displayName} ${member.tag} ${member.type}".lowercase()
                    if (!haystack.contains(text)) return@filter false
                }
                true
            }
            val ordered = when (liveSort) {
                SORT_LATENCY -> filtered.sortedWith(
                    compareBy(
                        { if (it.delay > 0) it.delay else Int.MAX_VALUE },
                        { it.displayName.lowercase() },
                    )
                )
                SORT_SPEED -> filtered.sortedWith(
                    compareByDescending<PolicyMember> { member ->
                        val bps = speedNodes[member.tag]
                        when {
                            bps != null && bps > 0L -> bps
                            bps != null && bps < 0L -> -1L
                            else -> -2L
                        }
                    }.thenBy { if (it.delay > 0) it.delay else Int.MAX_VALUE }
                        .thenBy { it.displayName.lowercase() }
                )
                else -> filtered
            }
            group.tag to ordered
        }
    }
    val shownGroups = remember(visibleGroups, visibleMembersByGroup, activeFilter, query) {
        if (activeFilter == FILTER_ALL && query.isNotBlank()) {
            visibleGroups.filter { visibleMembersByGroup[it.tag].orEmpty().isNotEmpty() }
        } else {
            visibleGroups
        }
    }
    val hasVisibleNodes = remember(shownGroups, visibleMembersByGroup) {
        shownGroups.any { visibleMembersByGroup[it.tag].orEmpty().isNotEmpty() }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            ATopBar(
                title = stringResource(R.string.nodes),
                actions = {
                    ARoundButton(
                        icon = layout.icon,
                        contentDescription = stringResource(R.string.node_layout_picker),
                        onClick = { showLayoutPicker = true },
                    )
                    ARoundButton(
                        icon = Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.a_group_refresh),
                        onClick = { viewModel.refresh(showProgress = true) },
                        enabled = !state.operating,
                    )
                },
            )
            LazyVerticalGrid(
                columns = GridCells.Fixed(
                    when (layout) {
                        NodeLayout.Grid -> 2
                        NodeLayout.Dense -> 3
                        else -> 1
                    }
                ),
                state = gridState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 14.dp,
                    end = 14.dp,
                    top = 4.dp,
                    bottom = 96.dp + bottomPadding,
                ),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "search", span = { GridItemSpan(maxLineSpan) }) {
                    ASearchField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = stringResource(R.string.a_node_search),
                        icon = Icons.Rounded.Search,
                    )
                }
                item(key = "filters", span = { GridItemSpan(maxLineSpan) }) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        (listOf(FILTER_ALL) + groupTags).forEach { key ->
                            AFilterChip(
                                text = if (key == FILTER_ALL) stringResource(R.string.a_filter_all) else key,
                                selected = activeFilter == key,
                                onClick = { filter = key },
                            )
                        }
                    }
                }

                if (groups.isEmpty()) {
                    item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                        AEmptyState(
                            text = stringResource(
                                if (state.stale) R.string.nodes_read_failed else R.string.policy_empty
                            ),
                            modifier = Modifier.padding(top = 60.dp),
                        )
                    }
                }

                if (overviewMode) {
                    visibleGroups.forEach { group ->
                        val selectedTag = state.selectedMember(group)
                        val selectedName = group.items.firstOrNull { it.tag == selectedTag }?.displayName.orEmpty()
                        val testing = state.isTesting(group.tag)
                        val speedTesting = state.isSpeedTesting(group.tag)
                        val hasProxyMembers = group.hasTestableProxyMembers(groupTagSet)
                        item(key = "overview:${group.tag}", span = { GridItemSpan(maxLineSpan) }) {
                            GroupHeaderCard(
                                group = group,
                                selectedName = selectedName,
                                testing = testing,
                                speedTesting = speedTesting,
                                speedCompleted = state.speedStatus?.completed ?: 0,
                                speedTotal = state.speedStatus?.total ?: 0,
                                animate = isActive,
                                canTest = canTest && group.items.any { it.runtimeAvailable },
                                canBandwidthTest = if (speedTesting) !state.operating else (canTest && hasProxyMembers),
                                canEdit = !state.stale && !state.operating && group.type in policyGroupTypes,
                                overview = true,
                                onOpen = { filter = group.tag },
                                onDelayTest = { viewModel.delay(group.tag) },
                                onBandwidthTest = { viewModel.toggleSpeedTest(group.tag) },
                                onEdit = { navigator.push(Route.PolicyGroupEdit(group.tag)) },
                            )
                        }
                    }
                } else {
                    if (activeFilter == FILTER_ALL && shownGroups.isEmpty()) {
                        item(key = "nomatch", span = { GridItemSpan(maxLineSpan) }) {
                            AEmptyState(text = stringResource(R.string.a_no_match))
                        }
                    }
                    shownGroups.forEach { group ->
                        val selectedTag = state.selectedMember(group)
                        val selectedName = group.items.firstOrNull { it.tag == selectedTag }?.displayName.orEmpty()
                        val visibleItems = visibleMembersByGroup[group.tag].orEmpty()
                        val testing = state.isTesting(group.tag)
                        val speedTesting = state.isSpeedTesting(group.tag)
                        val hasProxyMembers = group.hasTestableProxyMembers(groupTagSet)

                        item(key = "header:${group.tag}", span = { GridItemSpan(maxLineSpan) }) {
                            GroupHeaderCard(
                                group = group,
                                selectedName = selectedName,
                                testing = testing,
                                speedTesting = speedTesting,
                                speedCompleted = state.speedStatus?.completed ?: 0,
                                speedTotal = state.speedStatus?.total ?: 0,
                                animate = isActive,
                                canTest = canTest && group.items.any { it.runtimeAvailable },
                                canBandwidthTest = if (speedTesting) !state.operating else (canTest && hasProxyMembers),
                                canEdit = !state.stale && !state.operating && group.type in policyGroupTypes,
                                overview = false,
                                onOpen = null,
                                onDelayTest = { viewModel.delay(group.tag) },
                                onBandwidthTest = { viewModel.toggleSpeedTest(group.tag) },
                                onEdit = { navigator.push(Route.PolicyGroupEdit(group.tag)) },
                            )
                        }

                        if (group.unavailableProviders.isNotEmpty()) {
                            item(key = "providers:${group.tag}", span = { GridItemSpan(maxLineSpan) }) {
                                AHint(
                                    text = stringResource(
                                        R.string.policy_providers_unavailable,
                                        group.unavailableProviders.joinToString(),
                                    ),
                                    modifier = Modifier.padding(horizontal = 4.dp),
                                )
                            }
                        }
                        if (group.items.isEmpty()) {
                            item(key = "empty:${group.tag}", span = { GridItemSpan(maxLineSpan) }) {
                                AEmptyState(text = stringResource(R.string.node_group_empty))
                            }
                        } else if (visibleItems.isEmpty()) {
                            item(key = "nomatch:${group.tag}", span = { GridItemSpan(maxLineSpan) }) {
                                AEmptyState(text = stringResource(R.string.a_no_match))
                            }
                        } else {
                            items(
                                items = visibleItems,
                                key = { member -> "member:${group.tag.length}:${group.tag}${member.tag}" },
                                contentType = { layout },
                            ) { member ->
                                PolicyNodeCard(
                                    title = member.displayName,
                                    protocol = member.type,
                                    latency = member.delay.takeIf { state.live && it > 0 }?.toString(),
                                    measuring = state.isPending(group.tag, member),
                                    selected = selectedTag == member.tag,
                                    enabled = state.canSelect(group, member) || selectedTag == member.tag,
                                    canTest = canTest && member.runtimeAvailable,
                                    layout = layout,
                                    motion = testMotion,
                                    speedBytesPerSecond = state.memberSpeed(member),
                                    speedTesting = state.isSpeedTestingMember(group.tag, member),
                                    onClick = { viewModel.select(group.tag, member.tag) },
                                    onTest = { viewModel.delayNode(group.tag, member.tag) },
                                )
                            }
                        }
                    }

                    if (hasVisibleNodes) {
                        item(key = "sort", span = { GridItemSpan(maxLineSpan) }) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = stringResource(
                                        when (sortMode) {
                                            SORT_LATENCY -> R.string.a_node_sort_latency
                                            SORT_SPEED -> R.string.a_node_sort_speed
                                            else -> R.string.a_node_sort_default
                                        }
                                    ),
                                    modifier = Modifier.weight(1f),
                                    style = TextStyle(fontSize = 11.sp),
                                    color = p.muted,
                                )
                                if (sortMode != SORT_LATENCY) {
                                    Text(
                                        text = stringResource(R.string.a_node_sort_action),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable {
                                                sortMode = SORT_LATENCY
                                                preferences.edit { putInt("sort", SORT_LATENCY) }
                                            }
                                            .padding(horizontal = 6.dp, vertical = 8.dp),
                                        style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight(750)),
                                        color = p.accent,
                                    )
                                }
                                if (sortMode != SORT_SPEED) {
                                    Text(
                                        text = stringResource(R.string.a_node_sort_speed_action),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable {
                                                sortMode = SORT_SPEED
                                                preferences.edit { putInt("sort", SORT_SPEED) }
                                            }
                                            .padding(horizontal = 6.dp, vertical = 8.dp),
                                        style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight(750)),
                                        color = p.accent,
                                    )
                                }
                                if (sortMode != SORT_DEFAULT) {
                                    Text(
                                        text = stringResource(R.string.a_node_sort_reset),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable {
                                                sortMode = SORT_DEFAULT
                                                preferences.edit { putInt("sort", SORT_DEFAULT) }
                                            }
                                            .padding(horizontal = 6.dp, vertical = 8.dp),
                                        style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight(750)),
                                        color = p.accent,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        AppSnackbarHost(
            snackbar,
            Modifier.align(Alignment.BottomCenter).padding(bottom = 88.dp + bottomPadding, start = 16.dp, end = 16.dp),
        )
        NodeLayoutPickerSheet(
            show = showLayoutPicker,
            layout = layout,
            onDismissRequest = { showLayoutPicker = false },
            onSelect = { next ->
                if (next != layout) {
                    layout = next
                    preferences.edit { putString("node_layout", next.storageKey) }
                }
            },
        )
    }
}

internal val PolicyMember.displayName: String
    get() = name.ifEmpty { tag }

internal fun PolicyGroup.displayMembers(sort: Int, live: Boolean): List<PolicyMember> = when (sort) {
    1, 2 -> {
        // 每个名称只做一次 Unicode 小写转换，同名成员仍按配置顺序排列。
        val keyed = items.map { it to it.displayName.lowercase() }
        keyed.sortedWith(compareBy({ if (sort == 2) it.first.type else "" }, { it.second })).map { it.first }
    }
    3 -> if (live) items.sortedBy { it.delay.takeIf { delay -> delay > 0 } ?: Int.MAX_VALUE } else items
    else -> items
}

@Composable
private fun GroupHeaderCard(
    group: PolicyGroup,
    selectedName: String,
    testing: Boolean,
    speedTesting: Boolean,
    speedCompleted: Int,
    speedTotal: Int,
    animate: Boolean,
    canTest: Boolean,
    canBandwidthTest: Boolean,
    canEdit: Boolean,
    overview: Boolean,
    onOpen: (() -> Unit)?,
    onDelayTest: () -> Unit,
    onBandwidthTest: () -> Unit,
    onEdit: () -> Unit,
) {
    val p = appColors()
    val spin = if (testing && animate) {
        val transition = rememberInfiniteTransition(label = "delayTestSpin")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 900, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "delayTestSpinAngle",
        )
    } else {
        null
    }
    ACard(padding = PaddingValues(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(p.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = group.tag.take(1).ifBlank { "#" },
                    style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight(800)),
                    color = p.accent,
                )
            }
            Row(
                modifier = Modifier.weight(1f).then(
                    if (onOpen != null) {
                        Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onOpen)
                    } else {
                        Modifier
                    }
                ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = group.tag,
                        style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight(750)),
                        color = p.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = when {
                            speedTesting -> stringResource(R.string.a_group_speed_testing, speedCompleted, speedTotal)
                            testing -> stringResource(R.string.a_group_testing, group.items.size)
                            overview -> stringResource(R.string.node_count, group.items.size)
                            selectedName.isNotBlank() -> stringResource(R.string.a_group_current, selectedName)
                            else -> stringResource(R.string.node_count, group.items.size)
                        },
                        style = TextStyle(fontSize = 10.sp, lineHeight = 13.sp),
                        color = p.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (onOpen != null) {
                    Icon(
                        Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = p.muted,
                    )
                }
            }
            ARoundButton(
                icon = if (testing) Icons.Rounded.Refresh else Icons.Rounded.Bolt,
                contentDescription = stringResource(R.string.node_test_current_group),
                onClick = onDelayTest,
                iconModifier = if (spin != null) {
                    Modifier.graphicsLayer { rotationZ = spin.value }
                } else {
                    Modifier
                },
                size = 36.dp,
                iconSize = 17.dp,
                container = if (testing) p.accentSoft else p.card,
                tint = if (testing) p.accent else null,
                enabled = canTest && !testing,
            )
            ARoundButton(
                icon = if (speedTesting) Icons.Rounded.Pause else Icons.Rounded.Speed,
                contentDescription = stringResource(
                    if (speedTesting) R.string.node_speed_test_stop else R.string.node_speed_test_group
                ),
                onClick = onBandwidthTest,
                size = 36.dp,
                iconSize = 17.dp,
                container = if (speedTesting) p.accentSoft else p.card,
                tint = if (speedTesting) p.accent else null,
                enabled = canBandwidthTest,
            )
            if (canEdit) {
                ARoundButton(
                    icon = Icons.Rounded.Edit,
                    contentDescription = stringResource(R.string.policy_edit_current_group),
                    onClick = onEdit,
                    size = 36.dp,
                    iconSize = 16.dp,
                )
            }
        }
    }
}
