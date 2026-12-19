package com.fanjv.netproxy.feature.dashboard.presentation

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AltRoute
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fanjv.netproxy.R
import com.fanjv.netproxy.core.di.netProxyViewModel
import com.fanjv.netproxy.core.ui.UiText
import com.fanjv.netproxy.core.ui.component.ACard
import com.fanjv.netproxy.core.ui.component.AIconBox
import com.fanjv.netproxy.core.ui.component.APill
import com.fanjv.netproxy.core.ui.component.APrimaryButton
import com.fanjv.netproxy.core.ui.component.ARoundButton
import com.fanjv.netproxy.core.ui.component.ASectionTitle
import com.fanjv.netproxy.core.ui.component.ASparkline
import com.fanjv.netproxy.core.ui.component.ATopBar
import com.fanjv.netproxy.core.ui.component.AppSnackbarHost
import com.fanjv.netproxy.core.ui.component.PillTone
import com.fanjv.netproxy.core.ui.component.SnackbarNoticeEffect
import com.fanjv.netproxy.core.ui.component.rememberAppSnackbarHostState
import com.fanjv.netproxy.core.ui.formatBytes
import com.fanjv.netproxy.core.ui.resolve
import com.fanjv.netproxy.core.ui.theme.appColors
import com.fanjv.netproxy.feature.catalog.model.CatalogGroupSummary
import com.fanjv.netproxy.feature.catalog.data.SubscriptionSelection
import com.fanjv.netproxy.feature.catalog.presentation.subscriptions.SubscriptionPickerSheet
import com.fanjv.netproxy.feature.catalog.presentation.subscriptions.SubscriptionsViewModel
import com.fanjv.netproxy.feature.catalog.presentation.subscriptions.formatDate
import com.fanjv.netproxy.feature.proxy.presentation.PolicyViewModel
import com.fanjv.netproxy.navigation.AppDestination
import com.fanjv.netproxy.navigation.LocalNavigator
import com.fanjv.netproxy.navigation.LocalSelectMainDestination
import com.fanjv.netproxy.navigation.Route
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text

/** 首页：按 A 方案展示连接状态、实时速率、上网方式、订阅与恢复入口。 */
@Composable
internal fun CatalogDashboardScreen(
    bottomPadding: Dp = 0.dp,
    isActive: Boolean = true,
    onReconnect: () -> Unit = {},
    viewModel: CatalogDashboardViewModel,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val policyViewModel: PolicyViewModel = netProxyViewModel()
    val policyState by policyViewModel.state.collectAsStateWithLifecycle()
    val subscriptionsViewModel: SubscriptionsViewModel = netProxyViewModel()
    val subscriptions by subscriptionsViewModel.state.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.current
    val selectMain = LocalSelectMainDestination.current
    val p = appColors()
    val snackbarHostState = rememberAppSnackbarHostState()
    var showSubscriptionPicker by remember { mutableStateOf(false) }

    val initializing = state.isInitializing
    val moduleAvailable = state.connected

    LifecycleResumeEffect(subscriptionsViewModel, isActive, moduleAvailable) {
        if (isActive && moduleAvailable) subscriptionsViewModel.refresh(silent = true)
        onPauseOrDispose { }
    }

    SnackbarNoticeEffect(
        eventId = state.noticeId,
        message = state.notice.resolve(),
        isError = false,
        hostState = snackbarHostState,
        onConsumed = viewModel::clearNotice,
    )
    val subscriptionNotice = if (subscriptions.error !is UiText.Empty) subscriptions.error else subscriptions.notice
    SnackbarNoticeEffect(
        eventId = if (isActive) subscriptions.noticeId else 0L,
        message = subscriptionNotice.resolve(),
        isError = subscriptions.error !is UiText.Empty,
        hostState = snackbarHostState,
        onConsumed = subscriptionsViewModel::clearNotice,
    )

    val selectedMember = remember(policyState) {
        val groups = policyState.snapshot?.groups.orEmpty()
        val currentGroup = groups.firstOrNull { it.type.equals("selector", ignoreCase = true) } ?: groups.firstOrNull()
        val selectedTag = currentGroup?.let { group ->
            policyState.selectedMember(group).ifBlank { group.selected.ifBlank { group.configuredDefault } }
        }.orEmpty()
        currentGroup?.items?.firstOrNull { it.tag == selectedTag }
            ?: currentGroup?.items?.firstOrNull { it.runtimeAvailable }
            ?: currentGroup?.items?.firstOrNull()
    }
    val nodeName = selectedMember?.name?.takeIf { it.isNotBlank() }
        ?: selectedMember?.tag
        ?: stringResource(R.string.dashboard_not_selected)
    val protocol = selectedMember?.type?.uppercase().orEmpty()
    val delay = selectedMember?.delay ?: 0

    val failed = !initializing && moduleAvailable &&
        (state.serviceState == "failed" || state.serviceError.isNotBlank())
    val running = !initializing && moduleAvailable && state.isReady
    val starting = moduleAvailable && state.isStarting
    val stopping = moduleAvailable && state.isStopping

    val statusLabel = stringResource(
        if (!initializing && (failed || !moduleAvailable)) R.string.a_need_attention else R.string.a_proxy_status
    )
    val statusPill: Pair<String, PillTone> = when {
        initializing -> stringResource(R.string.module_connecting) to PillTone.Blue
        !moduleAvailable -> stringResource(R.string.a_need_attention) to PillTone.Red
        failed -> stringResource(R.string.a_config_error) to PillTone.Red
        running -> stringResource(R.string.a_running) to PillTone.Green
        starting -> stringResource(R.string.a_starting) to PillTone.Amber
        stopping -> stringResource(R.string.a_stopping) to PillTone.Amber
        else -> stringResource(R.string.a_disconnected) to PillTone.Neutral
    }

    val activeSubscription = remember(subscriptions.groups, subscriptions.selection) {
        subscriptions.groups.firstOrNull {
            it.type == "subscription" && subscriptions.selection.isActive(it.runtimeTag)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            ATopBar(
                title = "NetProxy",
                subtitle = stringResource(R.string.a_status_center),
                actions = {
                    ARoundButton(
                        icon = Icons.Rounded.Shield,
                        contentDescription = stringResource(R.string.a_recovery_title),
                        onClick = { navigator.push(Route.Recovery) },
                    )
                },
            )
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
                item(key = "hero") {
                    HeroCard(
                        nodeName = when {
                            initializing -> stringResource(R.string.a_loading_status)
                            moduleAvailable && !failed -> nodeName
                            moduleAvailable -> stringResource(R.string.a_config_cannot_apply)
                            else -> stringResource(R.string.app_name)
                        },
                        protocol = if (initializing) "" else protocol,
                        delay = if (initializing) 0 else delay,
                        statusLabel = statusLabel,
                        pillText = statusPill.first,
                        pillTone = statusPill.second,
                        running = running,
                        starting = starting,
                        connecting = initializing,
                        transitioning = starting || stopping || initializing,
                        pulseStatus = running || starting || stopping || initializing,
                        animationsActive = isActive,
                        enabled = when {
                            initializing -> false
                            failed -> true
                            moduleAvailable -> state.canToggleService
                            else -> true
                        },
                        uptime = if (initializing) "--" else formatClock(state.uptimeSeconds),
                        download = if (initializing) "--"
                        else if (running) formatRateText(state.downloadBytesPerSecond) else "0 B/s",
                        upload = if (initializing) "--"
                        else if (running) formatRateText(state.uploadBytesPerSecond) else "0 B/s",
                        broken = !initializing && (failed || !moduleAvailable),
                        onToggle = {
                            when {
                                !moduleAvailable -> onReconnect()
                                failed -> navigator.push(Route.Recovery)
                                else -> viewModel.toggleService()
                            }
                        },
                    )
                }

                if (!initializing && (!moduleAvailable || failed)) {
                    item(key = "warning") {
                        ACard(container = p.redSoft) {
                            Column {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    AIconBox(Icons.Rounded.Bolt, container = p.card, tint = p.red)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = if (failed) stringResource(R.string.a_config_error)
                                            else stringResource(R.string.no_module_title),
                                            style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight(750)),
                                            color = p.red,
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = state.serviceError.takeIf { it.isNotBlank() }
                                                ?: stringResource(
                                                    if (failed) R.string.a_home_broken_sub
                                                    else R.string.no_module_summary
                                                ),
                                            style = TextStyle(fontSize = 10.sp, lineHeight = 14.sp),
                                            color = p.muted,
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                Spacer(Modifier.height(12.dp))
                                APrimaryButton(
                                    text = if (moduleAvailable) stringResource(R.string.a_recovery_restore_latest)
                                    else stringResource(R.string.module_reconnect),
                                    icon = if (moduleAvailable) Icons.Rounded.Shield else Icons.Rounded.Refresh,
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = {
                                        if (moduleAvailable) navigator.push(Route.Recovery)
                                        else onReconnect()
                                    },
                                )
                            }
                        }
                    }
                }

                if (!initializing) {
                    item(key = "speed") {
                        val uploadSamples = remember(state.trafficSamples) {
                            state.trafficSamples.map { it.uploadBytesPerSecond }
                        }
                        val downloadSamples = remember(state.trafficSamples) {
                            state.trafficSamples.map { it.downloadBytesPerSecond }
                        }
                        ACard {
                            Column {
                                ASectionTitle(
                                    icon = Icons.Rounded.Speed,
                                    title = stringResource(R.string.a_network_speed),
                                    trailing = {
                                        Text(
                                            text = stringResource(R.string.a_realtime),
                                            style = TextStyle(fontSize = 11.sp),
                                            color = p.muted,
                                        )
                                    },
                                )
                                Spacer(Modifier.height(12.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    SpeedBox(
                                        modifier = Modifier.weight(1f),
                                        label = "↑ " + stringResource(R.string.dashboard_upload),
                                        total = stringResource(
                                            R.string.a_upload_total,
                                            formatBytes(state.uploadTotal),
                                        ),
                                        bytesPerSecond = if (running) state.uploadBytesPerSecond else 0L,
                                        samples = uploadSamples,
                                        color = Color(0xFF7B8DF2),
                                    )
                                    SpeedBox(
                                        modifier = Modifier.weight(1f),
                                        label = "↓ " + stringResource(R.string.dashboard_download),
                                        total = stringResource(
                                            R.string.a_download_total,
                                            formatBytes(state.downloadTotal),
                                        ),
                                        bytesPerSecond = if (running) state.downloadBytesPerSecond else 0L,
                                        samples = downloadSamples,
                                        color = Color(0xFF4F8CFF),
                                    )
                                }
                            }
                        }
                    }

                    item(key = "mode") {
                        ModeCard(
                            currentMode = state.outboundMode,
                            availableModes = state.availableOutboundModes,
                            enabled = moduleAvailable && !state.loading,
                            onMode = viewModel::setMode,
                        )
                    }

                    item(key = "subscription") {
                        SubscriptionMiniCard(
                            subscription = activeSubscription,
                            selection = subscriptions.selection,
                            onClick = { showSubscriptionPicker = true },
                        )
                    }

                    item(key = "protection") {
                        ACard(
                            container = if (p.dark) p.field else Color(0xFFF4F8FF),
                            padding = PaddingValues(14.dp),
                            onClick = { navigator.push(Route.Recovery) },
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                AIconBox(
                                    icon = Icons.Rounded.Shield,
                                    size = 36.dp,
                                    iconSize = 18.dp,
                                    container = p.card,
                                    tint = p.accent,
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(
                                            if (failed) R.string.a_config_error else R.string.a_protection_on
                                        ),
                                        style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight(750)),
                                        color = if (failed) p.red else p.ink,
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = stringResource(
                                            if (failed) R.string.a_home_broken_sub else R.string.a_protection_sub
                                        ),
                                        style = TextStyle(fontSize = 10.sp),
                                        color = p.muted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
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
    SubscriptionPickerSheet(
        show = showSubscriptionPicker,
        groups = subscriptions.groups,
        selection = subscriptions.selection,
        busy = subscriptions.operation.isNotEmpty(),
        onDismissRequest = { showSubscriptionPicker = false },
        onActivateAll = subscriptionsViewModel::activateAll,
        onActivate = subscriptionsViewModel::activate,
        onManage = { selectMain?.invoke(AppDestination.Subscriptions) },
    )
}

@Composable
private fun HeroCard(
    nodeName: String,
    protocol: String,
    delay: Int,
    statusLabel: String,
    pillText: String,
    pillTone: PillTone,
    running: Boolean,
    starting: Boolean,
    connecting: Boolean,
    transitioning: Boolean,
    pulseStatus: Boolean,
    animationsActive: Boolean,
    enabled: Boolean,
    uptime: String,
    download: String,
    upload: String,
    broken: Boolean,
    onToggle: () -> Unit,
) {
    val p = appColors()
    val breath = rememberBreath(running && animationsActive)
    val spin = rememberSpin(transitioning && animationsActive)
    ACard(padding = PaddingValues(0.dp)) {
        Box(Modifier.fillMaxWidth().heightIn(min = 184.dp)) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 8.dp, bottom = 14.dp)
                    .size(96.dp)
                    .graphicsLayer {
                        val value = breath?.value ?: 0f
                        scaleX = 1f + 0.06f * value
                        scaleY = 1f + 0.06f * value
                        alpha = 0.72f + 0.28f * value
                    }
                    .clip(RoundedCornerShape(42.dp))
                    .background(p.accent.copy(alpha = if (p.dark) 0.18f else 0.09f)),
            )
            Column(modifier = Modifier.fillMaxWidth().padding(18.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AIconBox(icon = Icons.Rounded.Speed, size = 30.dp, iconSize = 17.dp)
                    Text(
                        text = statusLabel,
                        modifier = Modifier.weight(1f),
                        style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight(750)),
                        color = p.ink,
                    )
                    APill(
                        text = pillText,
                        tone = pillTone,
                        showDot = pillTone != PillTone.Neutral,
                        pulseDot = pulseStatus && animationsActive,
                    )
                }
                Spacer(Modifier.height(18.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = nodeName,
                            style = TextStyle(
                                fontSize = 20.sp,
                                fontWeight = FontWeight(850),
                                letterSpacing = (-0.5).sp,
                                lineHeight = 24.sp,
                            ),
                            color = p.ink,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!connecting) {
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                if (protocol.isNotBlank()) {
                                    HeroChip(protocol)
                                }
                                HeroChip(if (delay > 0) "$delay ms" else stringResource(R.string.a_unknown))
                                if (delay in 1..80) {
                                    HeroChip(stringResource(R.string.a_filter_low))
                                }
                            }
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Box(
                        modifier = Modifier
                            .size(68.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    broken -> p.red
                                    connecting || running || starting -> p.accent
                                    else -> p.switchOff
                                }
                            )
                            .clickable(enabled = enabled, onClick = onToggle),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = when {
                                transitioning || broken -> Icons.Rounded.Refresh
                                running -> Icons.Rounded.Pause
                                else -> Icons.Rounded.PlayArrow
                            },
                            contentDescription = null,
                            modifier = Modifier
                                .size(26.dp)
                                .then(
                                    if (transitioning && spin != null) {
                                        Modifier.graphicsLayer { rotationZ = spin.value }
                                    } else {
                                        Modifier
                                    }
                                ),
                            tint = Color.White,
                        )
                    }
                }
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(26.dp)) {
                    HeroMetric(stringResource(R.string.a_uptime), uptime)
                    HeroMetric(stringResource(R.string.dashboard_download), download)
                    HeroMetric(stringResource(R.string.dashboard_upload), upload)
                }
            }
        }
    }
}

@Composable
private fun rememberBreath(active: Boolean): State<Float>? {
    if (!active) return null
    val transition = rememberInfiniteTransition(label = "heroGlow")
    return transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "heroGlowValue",
    )
}

@Composable
private fun rememberSpin(active: Boolean): State<Float>? {
    if (!active) return null
    val transition = rememberInfiniteTransition(label = "heroTransitionSpin")
    return transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "heroTransitionSpinAngle",
    )
}

@Composable
private fun HeroChip(text: String) {
    val p = appColors()
    Box(
        Modifier.clip(CircleShape).background(p.chip).padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(
            text = text,
            style = TextStyle(fontSize = 10.sp, fontWeight = FontWeight(650)),
            color = p.chipInk,
            maxLines = 1,
        )
    }
}

@Composable
private fun HeroMetric(label: String, value: String) {
    val p = appColors()
    Column {
        Text(text = label, style = TextStyle(fontSize = 10.sp), color = p.muted)
        Spacer(Modifier.height(3.dp))
        Text(
            text = value,
            style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight(750)),
            color = p.ink,
            maxLines = 1,
        )
    }
}

@Composable
private fun SpeedBox(
    modifier: Modifier,
    label: String,
    total: String,
    bytesPerSecond: Long,
    samples: List<Long>,
    color: Color,
) {
    val p = appColors()
    val parts = remember(bytesPerSecond) { rateParts(bytesPerSecond) }
    Box(
        modifier = modifier
            .heightIn(min = 92.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(p.field),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = label,
                    modifier = Modifier.weight(1f),
                    style = TextStyle(fontSize = 10.sp),
                    color = p.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(text = total, style = TextStyle(fontSize = 10.sp), color = p.muted, maxLines = 1)
            }
            Spacer(Modifier.height(9.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = parts.first,
                    style = TextStyle(
                        fontSize = 22.sp,
                        fontWeight = FontWeight(850),
                        letterSpacing = (-1).sp,
                        lineHeight = 26.sp,
                    ),
                    color = p.ink,
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = parts.second,
                    modifier = Modifier.padding(bottom = 2.dp),
                    style = TextStyle(fontSize = 10.sp, fontWeight = FontWeight(700)),
                    color = p.muted,
                )
            }
        }
        ASparkline(
            values = samples,
            color = color,
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 6.dp, bottom = 6.dp).size(74.dp, 42.dp),
        )
    }
}

@Composable
private fun ModeCard(
    currentMode: String,
    availableModes: List<String>,
    enabled: Boolean,
    onMode: (String) -> Unit,
) {
    val p = appColors()
    val modes = availableModes.ifEmpty { listOf("Rule", "Proxy", "Direct") }.map { value ->
        when (value) {
            "Rule" -> Triple(value, Icons.Rounded.AltRoute, stringResource(R.string.a_mode_rule))
            "Proxy" -> Triple(value, Icons.Rounded.Public, stringResource(R.string.a_mode_proxy))
            "Direct" -> Triple(value, Icons.Rounded.Wifi, stringResource(R.string.a_mode_direct))
            "RuleAllowAds" -> Triple(value, Icons.Rounded.AltRoute, stringResource(R.string.a_mode_rule_allow_ads))
            else -> Triple(value, Icons.Rounded.AltRoute, value)
        }
    }
    val hint = when (currentMode) {
        "Rule" -> stringResource(R.string.a_mode_rule_hint)
        "Proxy" -> stringResource(R.string.a_mode_proxy_hint)
        "Direct" -> stringResource(R.string.a_mode_direct_hint)
        "RuleAllowAds" -> stringResource(R.string.a_mode_rule_allow_ads_hint)
        else -> stringResource(R.string.dashboard_mode_unknown)
    }
    ACard {
        Column {
            ASectionTitle(
                icon = Icons.Rounded.AltRoute,
                title = stringResource(R.string.a_network_mode),
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                modes.forEach { (value, icon, label) ->
                    val selected = currentMode == value
                    val clickable = enabled && value in availableModes
                    val selectedFraction by animateFloatAsState(
                        targetValue = if (selected) 1f else 0f,
                        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                        label = "modeChipSelection",
                    )
                    val background = lerp(p.field, p.accent, selectedFraction)
                    val foreground = lerp(p.muted, Color.White, selectedFraction)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 56.dp)
                            .clip(RoundedCornerShape(15.dp))
                            .background(background)
                            .clickable(enabled = clickable) { onMode(value) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = foreground,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = label,
                            style = TextStyle(
                                fontSize = 11.sp,
                                fontWeight = FontWeight(700),
                                lineHeight = 14.sp,
                            ),
                            color = foreground,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = hint,
                modifier = Modifier.padding(horizontal = 2.dp),
                style = TextStyle(fontSize = 11.sp, lineHeight = 16.sp),
                color = p.muted,
            )
        }
    }
}

@Composable
private fun SubscriptionMiniCard(
    subscription: CatalogGroupSummary?,
    selection: SubscriptionSelection,
    onClick: () -> Unit,
) {
    val p = appColors()
    val title = when {
        subscription != null -> subscription.profileTitle.takeIf { it.isNotBlank() } ?: subscription.name
        selection.mode == SubscriptionSelection.Mode.All -> stringResource(R.string.subscription_all)
        selection.mode == SubscriptionSelection.Mode.Provider && selection.provider.isNotBlank() -> selection.provider
        selection.mode == SubscriptionSelection.Mode.Custom -> stringResource(R.string.subscription_custom)
        else -> stringResource(R.string.a_subscription_none)
    }
    val updatedAt = subscription?.let { it.lastSuccessAt.ifBlank { it.updatedAt } }.orEmpty()
    ACard(onClick = onClick) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AIconBox(icon = Icons.Rounded.Description, size = 32.dp)
                    Column {
                        Text(
                            text = stringResource(R.string.a_subscription_current),
                            style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight(750)),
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
                }
                ARoundButton(
                    icon = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    onClick = onClick,
                    size = 36.dp,
                    iconSize = 16.dp,
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (updatedAt.isNotBlank()) {
                    Text(
                        text = stringResource(
                            R.string.subscription_updated_at,
                            stringResource(R.string.subscription_updated_label),
                            formatDate(updatedAt),
                        ),
                        style = TextStyle(fontSize = 10.sp),
                        color = p.muted,
                    )
                }
                subscription?.usage?.expire?.takeIf { it > 0 }?.let { expire ->
                    APill(
                        text = stringResource(R.string.a_expire_at, formatEpochDate(expire)),
                        tone = PillTone.Blue,
                    )
                }
                Spacer(Modifier.weight(1f))
                Text(
                    text = stringResource(R.string.subscription_switch) + " ›",
                    style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight(750)),
                    color = p.accent,
                )
            }
        }
    }
}

private fun formatClock(seconds: Long): String {
    val safe = seconds.coerceAtLeast(0)
    return String.format(Locale.US, "%02d:%02d:%02d", safe / 3600, safe % 3600 / 60, safe % 60)
}

private fun formatRateText(bytesPerSecond: Long): String {
    val parts = rateParts(bytesPerSecond)
    return "${parts.first} ${parts.second}"
}

private fun rateParts(bytesPerSecond: Long): Pair<String, String> {
    if (bytesPerSecond <= 0) return "0" to "B/s"
    val kb = bytesPerSecond / 1024.0
    val mb = kb / 1024.0
    val gb = mb / 1024.0
    return when {
        gb >= 1 -> String.format(Locale.US, "%.2f", gb) to "GB/s"
        mb >= 1 -> String.format(Locale.US, "%.1f", mb) to "MB/s"
        kb >= 1 -> String.format(Locale.US, if (kb >= 100) "%.0f" else "%.1f", kb) to "KB/s"
        else -> bytesPerSecond.toString() to "B/s"
    }
}

private val epochDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

private fun formatEpochDate(epochSeconds: Long): String = runCatching {
    epochDateFormatter
        .withZone(ZoneId.systemDefault())
        .format(Instant.ofEpochSecond(epochSeconds))
}.getOrElse { epochSeconds.toString() }
