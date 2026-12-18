package com.fanjv.netproxy.feature.catalog.presentation.subscriptions

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Public
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.fanjv.netproxy.R
import com.fanjv.netproxy.core.ui.component.AppBottomSheet
import com.fanjv.netproxy.core.ui.component.AppOverlayList
import com.fanjv.netproxy.core.ui.component.AppOverlayListDivider
import com.fanjv.netproxy.core.ui.component.chromeIcon
import com.fanjv.netproxy.feature.catalog.data.SubscriptionSelection
import com.fanjv.netproxy.feature.catalog.model.CatalogGroupSummary
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme

/** 首页与订阅页共用的订阅范围选择器，只修改 Proxy / Auto 的 Provider 引用。 */
@Composable
internal fun SubscriptionPickerSheet(
    show: Boolean,
    groups: List<CatalogGroupSummary>,
    selection: SubscriptionSelection,
    busy: Boolean,
    onDismissRequest: () -> Unit,
    onActivateAll: () -> Unit,
    onActivate: (CatalogGroupSummary) -> Unit,
    onManage: (() -> Unit)? = null,
) {
    val subscriptions = groups.filter { it.type == "subscription" }
    AppBottomSheet(
        show = show,
        title = stringResource(R.string.a_subscription_current),
        onDismissRequest = onDismissRequest,
    ) {
        AppOverlayList(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 460.dp)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 8.dp)
        ) {
            if (selection.switchable) {
                BasicComponent(
                    title = stringResource(R.string.subscription_all),
                    summary = stringResource(R.string.policy_editor_all_providers_summary),
                    startAction = { OverlayActionIcon(Icons.Rounded.Public) },
                    endActions = {
                        if (selection.mode == SubscriptionSelection.Mode.All) SelectedMark()
                    },
                    enabled = !busy && selection.mode != SubscriptionSelection.Mode.All,
                    onClick = {
                        onActivateAll()
                        onDismissRequest()
                    },
                )
                AppOverlayListDivider()
                subscriptions.forEach { group ->
                    val active = selection.isActive(group.runtimeTag)
                    BasicComponent(
                        title = group.profileTitle.takeIf { it.isNotBlank() } ?: group.name,
                        summary = stringResource(R.string.subscription_node_count, group.nodeCount),
                        startAction = { OverlayActionIcon(Icons.Rounded.Description) },
                        endActions = { if (active) SelectedMark() },
                        enabled = !busy && !active && group.nodeCount > 0 && group.runtimeTag.isNotBlank(),
                        onClick = {
                            onActivate(group)
                            onDismissRequest()
                        },
                    )
                    AppOverlayListDivider()
                }
            } else if (subscriptions.isNotEmpty()) {
                BasicComponent(
                    title = stringResource(R.string.subscription_switch_unavailable),
                    startAction = { OverlayActionIcon(Icons.Rounded.Description) },
                    enabled = false,
                )
                AppOverlayListDivider()
            }
            if (onManage != null) {
                BasicComponent(
                    title = stringResource(R.string.a_subscription_manage),
                    startAction = { OverlayActionIcon(Icons.Rounded.Description) },
                    onClick = {
                        onManage()
                        onDismissRequest()
                    },
                )
            }
        }
    }
}

@Composable
private fun SelectedMark() {
    Icon(
        imageVector = chromeIcon(Icons.Rounded.Check),
        contentDescription = null,
        tint = colorScheme.primary,
    )
}
