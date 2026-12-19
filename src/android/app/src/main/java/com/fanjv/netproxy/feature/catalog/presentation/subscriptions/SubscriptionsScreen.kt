package com.fanjv.netproxy.feature.catalog.presentation.subscriptions

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RssFeed
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fanjv.netproxy.R
import com.fanjv.netproxy.core.di.netProxyViewModel
import com.fanjv.netproxy.core.ui.UiText
import com.fanjv.netproxy.core.ui.component.AAddCard
import com.fanjv.netproxy.core.ui.component.ACard
import com.fanjv.netproxy.core.ui.component.AEmptyState
import com.fanjv.netproxy.core.ui.component.AHint
import com.fanjv.netproxy.core.ui.component.AIconBox
import com.fanjv.netproxy.core.ui.component.APill
import com.fanjv.netproxy.core.ui.component.ARoundButton
import com.fanjv.netproxy.core.ui.component.ASecondaryButton
import com.fanjv.netproxy.core.ui.component.ATopBar
import com.fanjv.netproxy.core.ui.component.AppBottomSheet as OverlayBottomSheet
import com.fanjv.netproxy.core.ui.component.AppDialog as OverlayDialog
import com.fanjv.netproxy.core.ui.component.AppDialogButton
import com.fanjv.netproxy.core.ui.component.AppOverlayList
import com.fanjv.netproxy.core.ui.component.AppOverlayListDivider
import com.fanjv.netproxy.core.ui.component.AppSnackbarHost
import com.fanjv.netproxy.core.ui.component.DialogActionRole
import com.fanjv.netproxy.core.ui.component.PillTone
import com.fanjv.netproxy.core.ui.component.SnackbarNoticeEffect
import com.fanjv.netproxy.core.ui.component.dialogTextFieldColors
import com.fanjv.netproxy.core.ui.component.rememberAppSnackbarHostState
import com.fanjv.netproxy.core.ui.formatBytes
import com.fanjv.netproxy.core.ui.resolve
import com.fanjv.netproxy.core.ui.theme.appColors
import com.fanjv.netproxy.feature.catalog.data.SubscriptionSelection
import com.fanjv.netproxy.feature.catalog.model.CatalogGroupSummary
import com.fanjv.netproxy.feature.catalog.presentation.nodes.CatalogNodesViewModel
import com.fanjv.netproxy.navigation.LocalNavigator
import com.fanjv.netproxy.navigation.Route
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassTextField

/** 订阅页：订阅额度、有效期、更新与本地配置统一展示。 */
@Composable
internal fun SubscriptionsScreen(
    bottomPadding: Dp = 0.dp,
    isActive: Boolean = true,
    nodes: CatalogNodesViewModel,
    viewModel: SubscriptionsViewModel = netProxyViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val nodeState by nodes.state.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.current
    val snackbarHostState = rememberAppSnackbarHostState()
    val p = appColors()
    var showAddActions by remember { mutableStateOf(false) }
    var showSubscriptionPicker by remember { mutableStateOf(false) }
    var addNode by remember { mutableStateOf(false) }
    var link by remember { mutableStateOf("") }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(nodes::importFile)
    }

    LifecycleResumeEffect(isActive) {
        viewModel.setVisible(isActive)
        onPauseOrDispose { if (isActive) viewModel.setVisible(false) }
    }

    val noticeText = if (state.error !is UiText.Empty) state.error else state.notice
    SnackbarNoticeEffect(
        eventId = if (isActive) state.noticeId else 0L,
        message = noticeText.resolve(),
        isError = state.error !is UiText.Empty,
        hostState = snackbarHostState,
        onConsumed = viewModel::clearNotice
    )
    val nodeNotice = if (nodeState.error !is UiText.Empty) nodeState.error else nodeState.notice
    SnackbarNoticeEffect(
        eventId = if (isActive) nodeState.noticeId else 0L,
        message = nodeNotice.resolve(),
        isError = nodeState.error !is UiText.Empty,
        hostState = snackbarHostState,
        onConsumed = nodes::clearNotice
    )
    LaunchedEffect(nodeState.noticeId) {
        if (nodeState.noticeId > 0) viewModel.refresh(silent = true)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            ATopBar(
                title = stringResource(R.string.a_subscription_title),
                actions = {
                    if (state.groups.any { it.type == "subscription" }) {
                        ARoundButton(
                            icon = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.subscription_update_all),
                            onClick = viewModel::updateAll,
                            enabled = state.operation.isEmpty(),
                        )
                    }
                    ARoundButton(
                        icon = Icons.Rounded.Add,
                        contentDescription = stringResource(R.string.common_add),
                        onClick = { showAddActions = true },
                    )
                },
            )
            if (state.groups.isEmpty()) {
                AEmptyState(
                    text = stringResource(
                        when {
                            state.loading -> R.string.collecting_data
                            state.loadFailed -> R.string.subscriptions_read_failed
                            else -> R.string.subscription_empty
                        }
                    ),
                    modifier = Modifier.padding(top = 80.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 14.dp,
                        end = 14.dp,
                        top = 4.dp,
                        bottom = 96.dp + bottomPadding,
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (state.selection.switchable) {
                        item(key = "current-scope") {
                            CurrentSubscriptionCard(
                                selection = state.selection,
                                groups = state.groups,
                                onClick = { showSubscriptionPicker = true },
                            )
                        }
                    }
                    items(state.groups, key = CatalogGroupSummary::id) { group ->
                        CatalogGroupCard(
                            group = group,
                            active = state.selection.isActive(group.runtimeTag),
                            busy = state.operation.isNotEmpty(),
                            onUpdate = { viewModel.updateSubscription(group.id) },
                            onEdit = { navigator.push(Route.SubscriptionDetails(group.id)) },
                        )
                    }
                    item(key = "add") {
                        AAddCard(
                            text = stringResource(R.string.a_subscription_add),
                            onClick = { showAddActions = true },
                        )
                    }
                    item(key = "protect") {
                        ACard {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                AIconBox(Icons.Rounded.Shield, size = 32.dp)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.a_subscription_protect_title),
                                        style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight(750)),
                                        color = p.ink,
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = stringResource(R.string.a_subscription_protect_sub),
                                        style = TextStyle(fontSize = 10.sp, lineHeight = 14.sp),
                                        color = p.muted,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        AppSnackbarHost(
            snackbarHostState,
            Modifier.align(Alignment.BottomCenter).padding(bottom = 88.dp + bottomPadding, start = 16.dp, end = 16.dp),
        )
    }

    SubscriptionUpdateSheet(state.operation)
    SubscriptionPickerSheet(
        show = showSubscriptionPicker,
        groups = state.groups,
        selection = state.selection,
        busy = state.operation.isNotEmpty(),
        onDismissRequest = { showSubscriptionPicker = false },
        onActivateAll = viewModel::activateAll,
        onActivate = viewModel::activate,
    )
    OverlayBottomSheet(
        show = showAddActions,
        title = stringResource(R.string.common_add),
        onDismissRequest = { showAddActions = false },
    ) {
        AppOverlayList(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
            BasicComponent(
                title = stringResource(R.string.subscription_add_url),
                startAction = { OverlayActionIcon(Icons.Rounded.RssFeed) },
                onClick = {
                    showAddActions = false
                    navigator.push(Route.SubscriptionEdit(""))
                },
            )
            AppOverlayListDivider()
            BasicComponent(
                title = stringResource(R.string.node_single_link),
                summary = stringResource(R.string.node_single_link_summary),
                startAction = { OverlayActionIcon(Icons.Rounded.Link) },
                enabled = nodeState.operation.isEmpty(),
                onClick = { showAddActions = false; addNode = true },
            )
            AppOverlayListDivider()
            BasicComponent(
                title = stringResource(R.string.node_local_file),
                summary = stringResource(R.string.node_local_file_summary),
                startAction = { OverlayActionIcon(Icons.Rounded.FileOpen) },
                enabled = nodeState.operation.isEmpty(),
                onClick = { showAddActions = false; filePicker.launch(arrayOf("*/*")) },
            )
        }
    }
    OverlayDialog(
        show = addNode,
        title = stringResource(R.string.node_add_single),
        onDismissRequest = { addNode = false; link = "" },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            GlassTextField(
                colors = dialogTextFieldColors(),
                value = link,
                onValueChange = { link = it },
                label = stringResource(R.string.node_link_label),
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
                maxLines = 6,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppDialogButton(
                    text = stringResource(R.string.common_cancel),
                    onClick = { addNode = false; link = "" },
                    modifier = Modifier.weight(1f),
                )
                AppDialogButton(
                    text = stringResource(R.string.common_add),
                    enabled = link.isNotBlank() && nodeState.operation.isEmpty(),
                    role = DialogActionRole.Primary,
                    onClick = { nodes.addNode(link); addNode = false; link = "" },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun CatalogGroupCard(
    group: CatalogGroupSummary,
    active: Boolean,
    busy: Boolean,
    onUpdate: () -> Unit,
    onEdit: () -> Unit,
) {
    val p = appColors()
    val isSubscription = group.type == "subscription"
    if (!isSubscription) {
        ACard(onClick = onEdit) {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = group.name,
                            style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight(750)),
                            color = p.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = stringResource(R.string.subscription_node_count, group.nodeCount) +
                                " · " + stringResource(R.string.a_subscription_local),
                            style = TextStyle(fontSize = 10.sp),
                            color = p.muted,
                        )
                    }
                    APill(
                        text = stringResource(R.string.a_subscription_available),
                        tone = PillTone.Green,
                        icon = Icons.Rounded.Check,
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.a_subscription_local_hint),
                        modifier = Modifier.weight(1f),
                        style = TextStyle(fontSize = 10.sp),
                        color = p.muted,
                    )
                    Text(
                        text = stringResource(R.string.a_subscription_edit) + " ›",
                        style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight(750)),
                        color = p.accent,
                    )
                }
            }
        }
        return
    }

    val usage = group.usage
    val used = (usage?.upload ?: 0L) + (usage?.download ?: 0L)
    val total = usage?.total ?: 0L
    val updatedAt = group.lastSuccessAt.ifBlank { group.updatedAt }
    val badge = subscriptionBadge(group)
    val badgeText = when {
        active -> stringResource(R.string.a_subscription_current_use)
        badge != null -> stringResource(badge.label)
        else -> stringResource(R.string.a_subscription_available)
    }
    val badgeTone = when {
        active -> PillTone.Blue
        badge == SubscriptionUpdateStatus.Failed || badge == SubscriptionUpdateStatus.Expired -> PillTone.Red
        badge == SubscriptionUpdateStatus.Updating -> PillTone.Amber
        badge != null -> PillTone.Neutral
        else -> PillTone.Green
    }

    ACard {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = group.name,
                        style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight(750)),
                        color = p.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = if (updatedAt.isNotBlank()) {
                            stringResource(
                                R.string.subscription_updated_at,
                                stringResource(R.string.subscription_updated_label),
                                formatDate(updatedAt),
                            )
                        } else {
                            stringResource(R.string.subscription_not_updated)
                        },
                        style = TextStyle(fontSize = 10.sp),
                        color = p.muted,
                    )
                }
                APill(text = badgeText, tone = badgeTone)
            }
            Spacer(Modifier.height(14.dp))
            val fraction = if (total > 0) (used.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(RoundedCornerShape(99.dp))
                    .background(p.chip),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .height(7.dp)
                        .clip(RoundedCornerShape(99.dp))
                        .background(p.accent),
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (total > 0) {
                        stringResource(R.string.subscription_usage, formatBytes(used), formatBytes(total))
                    } else {
                        stringResource(R.string.subscription_no_usage)
                    },
                    modifier = Modifier.weight(1f),
                    style = TextStyle(fontSize = 10.sp),
                    color = p.muted,
                )
                usage?.expire?.takeIf { it > 0 }?.let { expire ->
                    Text(
                        text = stringResource(R.string.a_expire_at, formatEpochDate(expire)),
                        style = TextStyle(fontSize = 10.sp),
                        color = p.muted,
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ASecondaryButton(
                    text = stringResource(R.string.common_update),
                    icon = Icons.Rounded.Refresh,
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                    onClick = onUpdate,
                )
                ASecondaryButton(
                    text = stringResource(R.string.a_subscription_view),
                    icon = Icons.Rounded.Description,
                    modifier = Modifier.weight(1f),
                    onClick = onEdit,
                )
            }
        }
    }
}

@Composable
private fun CurrentSubscriptionCard(
    selection: SubscriptionSelection,
    groups: List<CatalogGroupSummary>,
    onClick: () -> Unit,
) {
    val p = appColors()
    val active = groups.firstOrNull {
        it.type == "subscription" && selection.isActive(it.runtimeTag)
    }
    val title = when {
        active != null -> active.profileTitle.takeIf { it.isNotBlank() } ?: active.name
        selection.mode == SubscriptionSelection.Mode.All -> stringResource(R.string.subscription_all)
        selection.mode == SubscriptionSelection.Mode.Provider && selection.provider.isNotBlank() -> selection.provider
        selection.mode == SubscriptionSelection.Mode.Custom -> stringResource(R.string.subscription_custom)
        else -> stringResource(R.string.a_subscription_none)
    }
    ACard(onClick = onClick) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AIconBox(Icons.Rounded.Public, size = 32.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.a_subscription_current),
                    style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight(750)),
                    color = p.ink,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = title,
                    style = TextStyle(fontSize = 10.sp),
                    color = p.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = stringResource(R.string.subscription_switch) + " ›",
                style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight(750)),
                color = p.accent,
            )
        }
    }
}

private val subscriptionDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

private fun formatEpochDate(epochSeconds: Long): String = runCatching {
    subscriptionDateFormatter
        .withZone(ZoneId.systemDefault())
        .format(Instant.ofEpochSecond(epochSeconds))
}.getOrElse { epochSeconds.toString() }
