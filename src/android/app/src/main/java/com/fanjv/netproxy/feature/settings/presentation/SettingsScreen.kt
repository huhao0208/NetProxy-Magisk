package com.fanjv.netproxy.feature.settings.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AltRoute
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fanjv.netproxy.R
import com.fanjv.netproxy.core.di.netProxyViewModel
import com.fanjv.netproxy.core.ui.component.AListCard
import com.fanjv.netproxy.core.ui.component.ASectionLabel
import com.fanjv.netproxy.core.ui.component.ASettingRow
import com.fanjv.netproxy.core.ui.component.ASwitchRow
import com.fanjv.netproxy.core.ui.component.ATopBar
import com.fanjv.netproxy.core.ui.component.LocalModuleAvailability
import com.fanjv.netproxy.feature.inbound.presentation.InboundViewModel
import com.fanjv.netproxy.feature.routing.presentation.RoutingRulesViewModel
import com.fanjv.netproxy.feature.theme.presentation.ThemeViewModel
import com.fanjv.netproxy.navigation.LocalNavigator
import com.fanjv.netproxy.navigation.Route

/** 设置页：按代理与网络、通用、安全与支持分组。 */
@Composable
internal fun SettingsScreen(
    bottomPadding: Dp = 0.dp,
    isActive: Boolean = true,
    viewModel: SettingsViewModel = netProxyViewModel()
) {
    val settings by viewModel.state.collectAsStateWithLifecycle()
    val available = LocalModuleAvailability.current?.available == true
    val navigator = LocalNavigator.current
    val themeViewModel: ThemeViewModel = netProxyViewModel()
    val theme by themeViewModel.state.collectAsStateWithLifecycle()
    val routingViewModel: RoutingRulesViewModel = netProxyViewModel()
    val routing by routingViewModel.state.collectAsStateWithLifecycle()
    val inboundViewModel: InboundViewModel = netProxyViewModel()
    val inbound by inboundViewModel.state.collectAsStateWithLifecycle()

    LifecycleResumeEffect(isActive, available) {
        viewModel.setVisible(isActive && available)
        onPauseOrDispose { if (isActive && available) viewModel.setVisible(false) }
    }
    LaunchedEffect(isActive, available) {
        if (isActive && available) {
            if (routing.rules.isEmpty() && !routing.isLoading) {
                routingViewModel.refresh(discardDraft = false)
            }
            if (inbound.backend.isBlank() && !inbound.isLoading) {
                inboundViewModel.refresh()
            }
        }
    }

    val wifiCount = settings.wifi.ssids.size.takeIf { it > 0 }
            ?.let { stringResource(R.string.a_count_items, it) }
    val routingCount = routing.rules.size.takeIf { it > 0 }
        ?.let { stringResource(R.string.a_count_items, it) }
    val inboundLabel = inbound.backend.takeIf { it.isNotBlank() }?.uppercase()
    val themeLabel = stringResource(
        when (theme.themeMode) {
            "light" -> R.string.a_theme_light
            "dark" -> R.string.a_theme_dark
            else -> R.string.a_theme_system
        }
    )

    Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
        ATopBar(title = stringResource(R.string.settings))
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 14.dp,
                end = 14.dp,
                top = 4.dp,
                bottom = 96.dp + bottomPadding,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "proxy_label") {
                ASectionLabel(stringResource(R.string.settings_section_proxy))
            }
            item(key = "proxy_card") {
                AListCard {
                    ASettingRow(
                        icon = Icons.Rounded.Apps,
                        title = stringResource(R.string.proxy_apps),
                        subtitle = stringResource(R.string.a_settings_apps_sub),
                        showChevron = true,
                        onClick = { navigator.push(Route.Apps) },
                    )
                    ASettingRow(
                        icon = Icons.Rounded.Router,
                        title = stringResource(R.string.inbound_settings),
                        subtitle = stringResource(R.string.a_settings_inbound_sub),
                        trailingText = inboundLabel,
                        showChevron = true,
                        onClick = { navigator.push(Route.InboundSettings) },
                    )
                    ASettingRow(
                        icon = Icons.Rounded.Wifi,
                        title = stringResource(R.string.network_matching),
                        subtitle = stringResource(R.string.a_settings_network_sub),
                        trailingText = wifiCount,
                        showChevron = true,
                        onClick = { navigator.push(Route.NetworkMatching) },
                    )
                    ASettingRow(
                        icon = Icons.Rounded.AltRoute,
                        title = stringResource(R.string.routing_rules),
                        subtitle = stringResource(R.string.a_settings_routing_sub),
                        trailingText = routingCount,
                        showChevron = true,
                        onClick = { navigator.push(Route.RoutingRules) },
                    )
                    ASettingRow(
                        icon = Icons.Rounded.CloudSync,
                        title = stringResource(R.string.rulesets),
                        subtitle = stringResource(R.string.a_settings_rulesets_sub),
                        showChevron = true,
                        onClick = { navigator.push(Route.RuleSets) },
                    )
                    ASettingRow(
                        icon = Icons.Rounded.Code,
                        title = stringResource(R.string.kernel_settings),
                        subtitle = stringResource(R.string.a_settings_kernel_sub),
                        showChevron = true,
                        divider = false,
                        onClick = { navigator.push(Route.KernelSettings) },
                    )
                }
            }

            item(key = "general_label") {
                ASectionLabel(stringResource(R.string.settings_section_general))
            }
            item(key = "general_card") {
                AListCard {
                    if (available) {
                        ASwitchRow(
                            icon = Icons.Rounded.PowerSettingsNew,
                            title = stringResource(R.string.auto_start),
                            subtitle = stringResource(R.string.auto_start_summary),
                            checked = settings.autoStartEnabled,
                            enabled = settings.hasLoaded,
                            onCheckedChange = viewModel::setAutoStartEnabled,
                        )
                    }
                    ASettingRow(
                        icon = Icons.Rounded.Palette,
                        title = stringResource(R.string.settings_theme),
                        subtitle = stringResource(R.string.a_settings_theme_sub),
                        trailingText = themeLabel,
                        showChevron = true,
                        divider = false,
                        onClick = { navigator.push(Route.ThemeSettings) },
                    )
                }
            }

            item(key = "support_label") {
                ASectionLabel(stringResource(R.string.settings_section_support))
            }
            item(key = "support_card") {
                AListCard {
                    ASettingRow(
                        icon = Icons.Rounded.Shield,
                        title = stringResource(R.string.a_settings_backup),
                        subtitle = stringResource(R.string.a_settings_backup_sub),
                        showChevron = true,
                        onClick = { navigator.push(Route.Recovery) },
                    )
                    ASettingRow(
                        icon = Icons.Rounded.BugReport,
                        title = stringResource(R.string.a_logs_title),
                        subtitle = stringResource(R.string.a_settings_logs_sub),
                        showChevron = true,
                        onClick = { navigator.push(Route.Logs) },
                    )
                    ASettingRow(
                        icon = Icons.Rounded.Info,
                        title = stringResource(R.string.about),
                        subtitle = stringResource(R.string.a_settings_about_sub),
                        showChevron = true,
                        divider = false,
                        onClick = { navigator.push(Route.About) },
                    )
                }
            }
        }
    }
}
