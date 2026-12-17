package com.fanjv.netproxy.feature.proxy.presentation

import android.content.Context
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import com.fanjv.netproxy.core.ui.component.AIconBox
import com.fanjv.netproxy.core.ui.component.AListCard
import com.fanjv.netproxy.core.ui.component.AAddCard
import com.fanjv.netproxy.core.ui.component.ARoundButton
import com.fanjv.netproxy.core.ui.component.ASearchField
import com.fanjv.netproxy.core.ui.component.ASettingRow
import com.fanjv.netproxy.core.ui.component.ATopBar
import com.fanjv.netproxy.core.ui.component.AppBottomSheet
import com.fanjv.netproxy.core.ui.component.AppSnackbarHost
import com.fanjv.netproxy.core.ui.component.SnackbarNoticeEffect
import com.fanjv.netproxy.core.ui.component.rememberAppSnackbarHostState
import com.fanjv.netproxy.core.ui.resolve
import com.fanjv.netproxy.core.ui.theme.appColors
import com.fanjv.netproxy.feature.proxy.data.PolicyGroup
import com.fanjv.netproxy.feature.proxy.data.PolicyMember
import com.fanjv.netproxy.navigation.LocalNavigator
import com.fanjv.netproxy.navigation.Route
import top.yukonga.miuix.kmp.basic.Text

private const val FILTER_ALL = "__all__"
private const val FILTER_AUTO = "__auto__"
private const val FILTER_LOW = "__low__"

/** 节点页：双列/单列切换、闪电分组测速、搜索筛选与延迟排序。 */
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
    val preferences = remember(context) { context.getSharedPreferences("node_display", Context.MODE_PRIVATE) }
    var listMode by remember {
        mutableStateOf(preferences.getInt("grid_list_mode", 0) == 1)
    }
    var sortByDelay by remember {
        mutableStateOf(preferences.getInt("sort", 0) == 3)
    }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(FILTER_ALL) }
    var collapsed by rememberSaveable { mutableStateOf(emptySet<String>()) }
    var testingTag by remember { mutableStateOf<String?>(null) }
    var showManage by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state.operating) {
        if (!state.operating) testingTag = null
    }

    SnackbarNoticeEffect(
        eventId = state.noticeId,
        message = state.notice.resolve(),
        isError = state.noticeIsError,
        hostState = snackbar,
        onConsumed = viewModel::clearNotice,
    )

    val groups = state.snapshot?.groups.orEmpty()
    val allMembers = remember(groups) { groups.flatMap { it.items } }
    val regions = remember(allMembers) {
        allMembers.mapNotNull { member ->
            member.displayName.substringBefore(' ').substringBefore('·').trim().takeIf { it.isNotEmpty() }
        }.distinct().take(5)
    }
    val filters = remember(regions) { listOf(FILTER_ALL, FILTER_AUTO) + regions + FILTER_LOW }
    val subscriptionSuffix = stringResource(R.string.policy_subscription_group_suffix)
    val canTest = state.live && !state.operating

    // 缓存各分组的筛选与排序结果，避免节点页高频重组时重复遍历与排序。
    val visibleMembersByGroup = remember(groups, query, filter, sortByDelay) {
        val text = query.trim().lowercase()
        groups.associate { group ->
            val filtered = group.items.filter { member ->
                if (text.isNotEmpty()) {
                    val haystack = "${member.displayName} ${member.tag} ${member.type}".lowercase()
                    if (!haystack.contains(text)) return@filter false
                }
                when (filter) {
                    FILTER_ALL -> true
                    FILTER_AUTO -> member.type.equals("urltest", ignoreCase = true) ||
                        member.type.equals("fallback", ignoreCase = true) ||
                        member.tag.equals("Auto", ignoreCase = true) ||
                        member.displayName.contains("auto", ignoreCase = true) ||
                        member.displayName.contains("自动")
                    FILTER_LOW -> member.delay in 1..80
                    else -> {
                        val region = member.displayName.substringBefore(' ').substringBefore('·').trim()
                        region == filter
                    }
                }
            }
            val ordered = if (sortByDelay) {
                filtered.sortedWith(
                    compareBy(
                        { if (it.delay > 0) it.delay else Int.MAX_VALUE },
                        { it.displayName.lowercase() },
                    )
                )
            } else filtered
            group.tag to ordered
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            ATopBar(
                title = stringResource(R.string.nodes),
                actions = {
                    ARoundButton(
                        icon = if (listMode) Icons.Rounded.GridView else Icons.Rounded.ViewList,
                        contentDescription = stringResource(
                            if (listMode) R.string.node_density_spacious else R.string.node_layout_list
                        ),
                        onClick = {
                            listMode = !listMode
                            preferences.edit { putInt("grid_list_mode", if (listMode) 1 else 0) }
                        },
                    )
                    ARoundButton(
                        icon = Icons.Rounded.MoreHoriz,
                        contentDescription = stringResource(R.string.a_actions_more),
                        onClick = { showManage = true },
                    )
                },
            )
            LazyVerticalGrid(
                columns = GridCells.Fixed(if (listMode) 1 else 2),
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
                        filters.forEach { key ->
                            AFilterChip(
                                text = when (key) {
                                    FILTER_ALL -> stringResource(R.string.a_filter_all)
                                    FILTER_AUTO -> stringResource(R.string.a_filter_auto)
                                    FILTER_LOW -> stringResource(R.string.a_filter_low)
                                    else -> key
                                },
                                selected = filter == key,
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

                groups.forEach { group ->
                    val selectedTag = state.selectedMember(group)
                    val selectedName = group.items.firstOrNull { it.tag == selectedTag }?.displayName.orEmpty()
                    val isCollapsed = group.tag in collapsed
                    val visibleItems = visibleMembersByGroup[group.tag].orEmpty()
                    val testing = testingTag == group.tag

                    item(key = "header:${group.tag}", span = { GridItemSpan(maxLineSpan) }) {
                        GroupHeaderCard(
                            group = group,
                            selectedName = selectedName,
                            testing = testing,
                            collapsed = isCollapsed,
                            canTest = canTest && group.items.any { it.runtimeAvailable },
                            canEdit = !state.stale && !state.operating && group.type in policyGroupTypes,
                            onToggleCollapse = {
                                collapsed = if (isCollapsed) collapsed - group.tag else collapsed + group.tag
                            },
                            onSpeedTest = {
                                if (canTest && testingTag == null && group.items.any { it.runtimeAvailable }) {
                                    testingTag = group.tag
                                    viewModel.delay(group.tag)
                                }
                            },
                            onEdit = { navigator.push(Route.PolicyGroupEdit(group.tag)) },
                        )
                    }

                    if (!isCollapsed) {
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
                            ) { member ->
                                PolicyNodeCard(
                                    title = member.displayName,
                                    protocol = member.type,
                                    latency = member.delay.takeIf { state.live && it > 0 }?.toString(),
                                    measuring = testing,
                                    selected = selectedTag == member.tag,
                                    enabled = state.canSelect(group, member) || selectedTag == member.tag,
                                    listMode = listMode,
                                    onClick = { viewModel.select(group.tag, member.tag) },
                                )
                            }
                        }
                    }
                }

                item(key = "sort", span = { GridItemSpan(maxLineSpan) }) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(
                                if (sortByDelay) R.string.a_node_sort_latency else R.string.a_node_sort_default
                            ),
                            modifier = Modifier.weight(1f),
                            style = TextStyle(fontSize = 11.sp),
                            color = p.muted,
                        )
                        Text(
                            text = stringResource(
                                if (sortByDelay) R.string.a_node_sort_reset else R.string.a_node_sort_action
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    sortByDelay = !sortByDelay
                                    preferences.edit { putInt("sort", if (sortByDelay) 3 else 0) }
                                }
                                .padding(horizontal = 6.dp, vertical = 8.dp),
                            style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight(750)),
                            color = p.accent,
                        )
                    }
                }
                item(key = "add", span = { GridItemSpan(maxLineSpan) }) {
                    AAddCard(
                        text = stringResource(R.string.a_add_group),
                        onClick = { navigator.push(Route.PolicyGroupEdit()) },
                    )
                }
            }
        }
        AppSnackbarHost(
            snackbar,
            Modifier.align(Alignment.BottomCenter).padding(bottom = 88.dp, start = 16.dp, end = 16.dp),
        )
    }

    AppBottomSheet(
        show = showManage,
        title = stringResource(R.string.a_group_manage),
        onDismissRequest = { showManage = false },
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
            AListCard {
                ASettingRow(
                    icon = Icons.Rounded.Refresh,
                    title = stringResource(R.string.a_group_refresh),
                    subtitle = stringResource(R.string.nodes),
                    onClick = {
                        showManage = false
                        viewModel.refresh(showProgress = true)
                    },
                )
                ASettingRow(
                    icon = Icons.Rounded.Layers,
                    title = stringResource(R.string.a_group_create_sub),
                    subtitle = stringResource(R.string.policy_create_subscription_groups),
                    showChevron = true,
                    onClick = {
                        showManage = false
                        viewModel.createSubscriptionGroups(subscriptionSuffix)
                    },
                )
                ASettingRow(
                    icon = Icons.Rounded.Add,
                    title = stringResource(R.string.a_add_group),
                    subtitle = stringResource(R.string.policy_manage_groups),
                    showChevron = true,
                    divider = false,
                    onClick = {
                        showManage = false
                        navigator.push(Route.PolicyGroupEdit())
                    },
                )
            }
        }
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
    collapsed: Boolean,
    canTest: Boolean,
    canEdit: Boolean,
    onToggleCollapse: () -> Unit,
    onSpeedTest: () -> Unit,
    onEdit: () -> Unit,
) {
    val p = appColors()
    ACard(padding = PaddingValues(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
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
            Column(
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable(onClick = onToggleCollapse),
            ) {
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
                        testing -> stringResource(R.string.a_group_testing, group.items.size)
                        collapsed -> stringResource(R.string.node_count, group.items.size)
                        selectedName.isNotBlank() -> stringResource(R.string.a_group_current, selectedName)
                        else -> stringResource(R.string.node_count, group.items.size)
                    },
                    style = TextStyle(fontSize = 10.sp, lineHeight = 13.sp),
                    color = p.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            ARoundButton(
                icon = if (testing) Icons.Rounded.Refresh else Icons.Rounded.Bolt,
                contentDescription = stringResource(R.string.node_test_current_group),
                onClick = onSpeedTest,
                size = 36.dp,
                iconSize = 17.dp,
                enabled = canTest && !testing,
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
