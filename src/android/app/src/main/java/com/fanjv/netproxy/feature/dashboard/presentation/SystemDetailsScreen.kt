package com.fanjv.netproxy.feature.dashboard.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fanjv.netproxy.R
import com.fanjv.netproxy.core.di.netProxyViewModel
import com.fanjv.netproxy.core.ui.component.ACard
import com.fanjv.netproxy.core.ui.component.AIconBox
import com.fanjv.netproxy.core.ui.component.AListCard
import com.fanjv.netproxy.core.ui.component.AMetricCell
import com.fanjv.netproxy.core.ui.component.ASectionTitle
import com.fanjv.netproxy.core.ui.component.ASettingRow
import com.fanjv.netproxy.core.ui.component.ATopBar
import com.fanjv.netproxy.core.ui.component.AppBackground
import com.fanjv.netproxy.core.ui.component.LocalModuleAvailability
import com.fanjv.netproxy.core.ui.formatBytes
import com.fanjv.netproxy.core.ui.theme.appColors
import com.fanjv.netproxy.feature.proxy.presentation.PolicyViewModel
import com.fanjv.netproxy.navigation.LocalNavigator
import java.util.Locale
import top.yukonga.miuix.kmp.basic.Text

/** 运行详情：CPU、内存、时长、流量与当前出站；仅在页面可见时采样。 */
@Composable
internal fun SystemDetailsScreen() {
    val navigator = LocalNavigator.current
    val dashboard: CatalogDashboardViewModel = netProxyViewModel()
    val state by dashboard.state.collectAsStateWithLifecycle()
    val policyViewModel: PolicyViewModel = netProxyViewModel()
    val policyState by policyViewModel.state.collectAsStateWithLifecycle()
    val moduleAvailable = LocalModuleAvailability.current?.available == true
    val p = appColors()

    LifecycleResumeEffect(dashboard, policyViewModel, moduleAvailable) {
        dashboard.setVisible(moduleAvailable)
        policyViewModel.setVisible(moduleAvailable)
        dashboard.refresh()
        onPauseOrDispose {
            dashboard.setVisible(false)
            policyViewModel.setVisible(false)
        }
    }

    val groups = policyState.snapshot?.groups.orEmpty()
    val currentGroup = groups.firstOrNull { it.type.equals("selector", ignoreCase = true) } ?: groups.firstOrNull()
    val selectedTag = currentGroup?.let { group ->
        policyState.selectedMember(group).ifBlank { group.selected.blankIfDefault() }
    }.orEmpty()
    val selectedMember = currentGroup?.items?.firstOrNull { it.tag == selectedTag }
        ?: currentGroup?.items?.firstOrNull { it.runtimeAvailable }
        ?: currentGroup?.items?.firstOrNull()
    val nodeName = selectedMember?.name?.takeIf { it.isNotBlank() } ?: selectedMember?.tag

    AppBackground(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            ATopBar(
                title = stringResource(R.string.a_system_title),
                onBack = { navigator.pop() },
            )
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 40.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "metrics") {
                    ACard {
                        Column {
                            ASectionTitle(
                                icon = Icons.Rounded.Speed,
                                title = stringResource(R.string.a_system_resources),
                            )
                            androidx.compose.foundation.layout.Spacer(Modifier.fillMaxWidth().height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                AMetricCell(
                                    label = stringResource(R.string.cpu_usage),
                                    value = "%.1f%%".format(state.cpuUsage),
                                    modifier = Modifier.weight(1f),
                                )
                                AMetricCell(
                                    label = stringResource(R.string.mem_usage),
                                    value = "%.1f%%".format(state.memoryUsage),
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            androidx.compose.foundation.layout.Spacer(Modifier.fillMaxWidth().height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                AMetricCell(
                                    label = stringResource(R.string.a_uptime),
                                    value = formatClock(state.uptimeSeconds),
                                    modifier = Modifier.weight(1f),
                                )
                                AMetricCell(
                                    label = stringResource(R.string.a_system_total),
                                    value = formatBytes(state.downloadTotal + state.uploadTotal),
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }

                item(key = "rows") {
                    AListCard {
                        ASettingRow(
                            icon = Icons.Rounded.Wifi,
                            title = stringResource(R.string.a_system_lan_ip),
                            subtitle = stringResource(R.string.a_system_lan_ip_sub),
                            trailingText = state.internalIp.takeUnless { it.isBlank() || it == "--" }
                                ?: stringResource(R.string.dashboard_lan_ip_unavailable),
                        )
                        ASettingRow(
                            icon = Icons.Rounded.Download,
                            title = stringResource(R.string.a_system_dl),
                            subtitle = stringResource(R.string.dashboard_download),
                            trailingText = formatBytes(state.downloadTotal),
                        )
                        ASettingRow(
                            icon = Icons.Rounded.Upload,
                            title = stringResource(R.string.a_system_ul),
                            subtitle = stringResource(R.string.dashboard_upload),
                            trailingText = formatBytes(state.uploadTotal),
                        )
                        ASettingRow(
                            icon = Icons.Rounded.Memory,
                            title = stringResource(R.string.a_system_outbound),
                            subtitle = nodeName ?: stringResource(R.string.dashboard_not_selected),
                            trailingText = selectedMember?.delay?.takeIf { it > 0 }?.let { "$it ms" }
                                ?: stringResource(R.string.a_unknown),
                            divider = false,
                        )
                    }
                }

                item(key = "note") {
                    ACard {
                        Row(
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            AIconBox(Icons.Rounded.Info, size = 32.dp)
                            Column {
                                Text(
                                    text = stringResource(R.string.a_system_note_title),
                                    style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight(750)),
                                    color = p.ink,
                                )
                                Text(
                                    text = stringResource(R.string.a_system_note),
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
}

private fun String.blankIfDefault(): String = if (isBlank()) "" else this

private fun formatClock(seconds: Long): String {
    val safe = seconds.coerceAtLeast(0)
    return String.format(Locale.US, "%02d:%02d:%02d", safe / 3600, safe % 3600 / 60, safe % 60)
}
