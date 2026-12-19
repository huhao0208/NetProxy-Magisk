package com.fanjv.netproxy.feature.recovery.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material.icons.rounded.Warning
import com.fanjv.netproxy.R
import com.fanjv.netproxy.core.di.netProxyViewModel
import com.fanjv.netproxy.core.ui.component.ACard
import com.fanjv.netproxy.core.ui.component.AHint
import com.fanjv.netproxy.core.ui.component.AIconBox
import com.fanjv.netproxy.core.ui.component.AListCard
import com.fanjv.netproxy.core.ui.component.AEmptyState
import com.fanjv.netproxy.core.ui.component.APill
import com.fanjv.netproxy.core.ui.component.APrimaryButton
import com.fanjv.netproxy.core.ui.component.ASectionLabel
import com.fanjv.netproxy.core.ui.component.ASectionTitle
import com.fanjv.netproxy.core.ui.component.ASettingRow
import com.fanjv.netproxy.core.ui.component.ATopBar
import com.fanjv.netproxy.core.ui.component.AppBackground
import com.fanjv.netproxy.core.ui.component.AppDialogButton
import com.fanjv.netproxy.core.ui.component.AppSnackbarHost
import com.fanjv.netproxy.core.ui.component.AppDialog as OverlayDialog
import com.fanjv.netproxy.core.ui.component.DialogActionRole
import com.fanjv.netproxy.core.ui.component.PillTone
import com.fanjv.netproxy.core.ui.component.SnackbarNoticeEffect
import com.fanjv.netproxy.core.ui.component.rememberAppSnackbarHostState
import com.fanjv.netproxy.core.ui.resolve
import com.fanjv.netproxy.core.ui.theme.appColors
import com.fanjv.netproxy.feature.dashboard.presentation.CatalogDashboardViewModel
import com.fanjv.netproxy.feature.recovery.data.ConfigBackupMeta
import com.fanjv.netproxy.navigation.LocalNavigator
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import top.yukonga.miuix.kmp.basic.Text

/** 备份与恢复：展示最近可用配置，并确认后恢复单项目标配置。 */
@Composable
internal fun RecoveryScreen(
    viewModel: RecoveryViewModel = netProxyViewModel(),
    dashboard: CatalogDashboardViewModel = netProxyViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val dashboardState by dashboard.state.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.current
    val snackbar = rememberAppSnackbarHostState()
    val p = appColors()
    val formatter = remember { DateTimeFormatter.ofPattern("MM-dd HH:mm") }
    val zone = remember { ZoneId.systemDefault() }
    val degraded = dashboardState.connected &&
        (dashboardState.serviceState == "failed" || dashboardState.serviceError.isNotBlank())
    fun formatTime(millis: Long): String =
        formatter.format(Instant.ofEpochMilli(millis).atZone(zone))

    LifecycleResumeEffect(viewModel, dashboard) {
        viewModel.refresh()
        dashboard.refresh()
        onPauseOrDispose { }
    }
    LaunchedEffect(state.noticeId) {
        if (state.noticeId > 0 && !state.noticeIsError) {
            dashboard.refresh()
        }
    }

    SnackbarNoticeEffect(
        eventId = state.noticeId,
        message = state.notice.resolve(),
        isError = state.noticeIsError,
        hostState = snackbar,
        onConsumed = viewModel::clearNotice,
    )

    AppBackground(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
                ATopBar(
                    title = stringResource(R.string.a_recovery_title),
                    onBack = { navigator.pop() },
                )
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 40.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item(key = "status") {
                        ACard(container = if (degraded) p.redSoft else p.card) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                AIconBox(
                                    icon = if (degraded) Icons.Rounded.Warning else Icons.Rounded.CheckCircle,
                                    size = 34.dp,
                                    iconSize = 19.dp,
                                    container = if (degraded) p.card else p.greenSoft,
                                    tint = if (degraded) p.red else p.green,
                                )
                                Column {
                                    Text(
                                        text = stringResource(
                                            if (degraded) R.string.a_config_error else R.string.a_recovery_ok
                                        ),
                                        style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight(750)),
                                        color = if (degraded) p.red else p.ink,
                                    )
                                    Text(
                                        text = stringResource(
                                            if (degraded) R.string.a_home_broken_sub else R.string.a_recovery_ok_sub
                                        ),
                                        style = TextStyle(fontSize = 10.sp, lineHeight = 14.sp),
                                        color = p.muted,
                                    )
                                }
                            }
                        }
                    }

                    val latest = state.backups.firstOrNull()
                    if (latest == null) {
                        item(key = "empty") {
                            ACard { AEmptyState(stringResource(R.string.a_recovery_empty)) }
                        }
                    } else {
                        item(key = "latest") {
                            ACard {
                                Column {
                                    ASectionTitle(
                                        icon = Icons.Rounded.Shield,
                                        title = stringResource(R.string.a_recovery_latest_title),
                                        trailing = {
                                            APill(
                                                text = stringResource(R.string.a_recovery_saved),
                                                tone = PillTone.Green,
                                            )
                                        },
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    BackupInfoRow(
                                        label = stringResource(R.string.a_recovery_saved_at),
                                        value = "${formatTime(latest.savedAt)} · ${backupTargetLabel(latest.target)}",
                                    )
                                    Spacer(Modifier.height(12.dp))
                                    APrimaryButton(
                                        text = stringResource(
                                            if (state.restoring) R.string.a_recovery_restoring
                                            else R.string.a_recovery_restore_latest
                                        ),
                                        icon = Icons.Rounded.Restore,
                                        enabled = !state.restoring,
                                        onClick = { viewModel.requestRestore(latest) },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    AHint(stringResource(R.string.a_recovery_hint))
                                }
                            }
                        }
                    }

                    item(key = "history_label") {
                        ASectionLabel(stringResource(R.string.a_recovery_list))
                    }
                    val history = state.backups.drop(1)
                    if (history.isEmpty()) {
                        item(key = "history_empty") {
                            ACard { AEmptyState(stringResource(R.string.a_recovery_no_more)) }
                        }
                    } else {
                        item(key = "history_list") {
                            AListCard {
                                history.forEachIndexed { index, meta ->
                                    ASettingRow(
                                        icon = Icons.Rounded.History,
                                        title = backupTargetLabel(meta.target),
                                        subtitle = "${formatTime(meta.savedAt)} · ${meta.target}",
                                        trailingText = stringResource(R.string.a_recovery_restore),
                                        showChevron = true,
                                        divider = index < history.lastIndex,
                                        onClick = { viewModel.requestRestore(meta) },
                                    )
                                }
                            }
                        }
                    }

                    item(key = "note") {
                        ACard {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                AIconBox(Icons.Rounded.Info, size = 32.dp)
                                Column {
                                    Text(
                                        text = stringResource(R.string.a_recovery_note_title),
                                        style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight(750)),
                                        color = p.ink,
                                    )
                                    Text(
                                        text = stringResource(R.string.a_recovery_note),
                                        style = TextStyle(fontSize = 10.sp, lineHeight = 14.sp),
                                        color = p.muted,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            AppSnackbarHost(
                state = snackbar,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 12.dp),
            )
        }
    }

    state.pending?.let { pending ->
        OverlayDialog(
            show = true,
            title = stringResource(R.string.a_recovery_restore_title),
            summary = stringResource(
                R.string.a_recovery_restore_msg,
                backupTargetLabel(pending.meta.target),
                formatTime(pending.meta.savedAt),
            ),
            onDismissRequest = viewModel::dismissRestore,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppDialogButton(
                    text = stringResource(R.string.common_cancel),
                    enabled = !state.restoring,
                    modifier = Modifier.weight(1f),
                    onClick = viewModel::dismissRestore,
                )
                AppDialogButton(
                    text = stringResource(R.string.a_recovery_restore),
                    enabled = !state.restoring,
                    role = DialogActionRole.Primary,
                    modifier = Modifier.weight(1f),
                    onClick = viewModel::confirmRestore,
                )
            }
        }
    }
}

@Composable
private fun BackupInfoRow(label: String, value: String) {
    val p = appColors()
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = label,
            style = TextStyle(fontSize = 11.sp),
            color = p.muted,
        )
        Text(
            text = value,
            modifier = Modifier.weight(1f),
            style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight(700)),
            color = p.ink,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun backupTargetLabel(target: String): String = when {
    target == "inbound/app" -> stringResource(R.string.proxy_apps)
    target.startsWith("inbound") -> stringResource(R.string.inbound_settings)
    target == "module/wifi" -> stringResource(R.string.network_matching)
    target == "module/auto_start" -> stringResource(R.string.auto_start)
    target.startsWith("singbox") -> stringResource(R.string.kernel_settings)
    else -> target
}
