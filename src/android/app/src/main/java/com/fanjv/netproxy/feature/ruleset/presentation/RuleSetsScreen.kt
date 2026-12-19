package com.fanjv.netproxy.feature.ruleset.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.runtime.Composable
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
import com.fanjv.netproxy.R
import com.fanjv.netproxy.core.di.netProxyViewModel
import com.fanjv.netproxy.core.ui.component.ACard
import com.fanjv.netproxy.core.ui.component.AEmptyState
import com.fanjv.netproxy.core.ui.component.AHint
import com.fanjv.netproxy.core.ui.component.AIconBox
import com.fanjv.netproxy.core.ui.component.APrimaryButton
import com.fanjv.netproxy.core.ui.component.ARoundButton
import com.fanjv.netproxy.core.ui.component.ASecondaryButton
import com.fanjv.netproxy.core.ui.component.ASectionLabel
import com.fanjv.netproxy.core.ui.component.ATopBar
import com.fanjv.netproxy.core.ui.component.AppBackground
import com.fanjv.netproxy.core.ui.component.AppSnackbarHost
import com.fanjv.netproxy.core.ui.component.ContentStatus
import com.fanjv.netproxy.core.ui.component.SnackbarNoticeEffect
import com.fanjv.netproxy.core.ui.component.rememberAppSnackbarHostState
import com.fanjv.netproxy.core.ui.resolve
import com.fanjv.netproxy.core.ui.theme.appColors
import com.fanjv.netproxy.core.ui.UiText
import com.fanjv.netproxy.feature.ruleset.data.RuleSet
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import top.yukonga.miuix.kmp.basic.Text

/** 远程规则集状态与手动更新页，不创建额外的后台轮询。 */
@Composable
internal fun RuleSetsScreen(
    viewModel: RuleSetsViewModel = netProxyViewModel(),
    onBack: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = rememberAppSnackbarHostState()
    val palette = appColors()
    val timeFormatter = remember { DateTimeFormatter.ofPattern("MM-dd HH:mm") }
    val zone = remember { ZoneId.systemDefault() }

    fun formatTime(value: String): String = runCatching {
        val parsed = OffsetDateTime.parse(value)
        if (parsed.year <= 1) "—" else timeFormatter.format(parsed.toInstant().atZone(zone))
    }.getOrNull() ?: value.ifBlank { "—" }

    LifecycleResumeEffect(viewModel) {
        viewModel.refresh()
        onPauseOrDispose { }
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
                    title = stringResource(R.string.rulesets),
                    onBack = onBack,
                    actions = {
                        ARoundButton(
                            icon = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.a_group_refresh),
                            onClick = viewModel::refresh,
                            enabled = !state.loading && !state.isUpdating,
                            size = 36.dp,
                            iconSize = 18.dp,
                        )
                    },
                )
                when {
                    state.items.isEmpty() && state.loading -> {
                        ContentStatus(
                            padding = PaddingValues(0.dp),
                            text = "",
                            loading = true,
                        )
                    }

                    state.items.isEmpty() && state.loadError != UiText.Empty -> {
                        Box(
                            modifier = Modifier.fillMaxSize().padding(14.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            ACard {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    AIconBox(Icons.Rounded.Warning, size = 36.dp, iconSize = 20.dp)
                                    Text(
                                        text = stringResource(R.string.rulesets_read_failed),
                                        style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight(750)),
                                        color = palette.ink,
                                    )
                                    Text(
                                        text = state.loadError.resolve(),
                                        style = TextStyle(fontSize = 11.sp, lineHeight = 16.sp),
                                        color = palette.muted,
                                        textAlign = TextAlign.Center,
                                    )
                                    ASecondaryButton(
                                        text = stringResource(R.string.a_group_refresh),
                                        icon = Icons.Rounded.Refresh,
                                        onClick = viewModel::refresh,
                                    )
                                }
                            }
                        }
                    }

                    else -> {
                        val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = 14.dp,
                                end = 14.dp,
                                top = 4.dp,
                                bottom = navBarBottom + 24.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            item(key = "summary") {
                                ACard {
                                    Column {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            AIconBox(
                                                icon = Icons.Rounded.CloudSync,
                                                size = 36.dp,
                                                iconSize = 20.dp,
                                            )
                                            Column {
                                                Text(
                                                    text = stringResource(R.string.rulesets_summary),
                                                    style = TextStyle(
                                                        fontSize = 14.sp,
                                                        fontWeight = FontWeight(750),
                                                    ),
                                                    color = palette.ink,
                                                )
                                                Text(
                                                    text = stringResource(
                                                        R.string.rulesets_count,
                                                        state.items.size,
                                                    ),
                                                    style = TextStyle(fontSize = 11.sp, lineHeight = 15.sp),
                                                    color = palette.muted,
                                                )
                                            }
                                        }
                                        Spacer(Modifier.height(12.dp))
                                        APrimaryButton(
                                            text = stringResource(
                                                if (state.updatingAll) {
                                                    R.string.rulesets_updating
                                                } else {
                                                    R.string.rulesets_update_all
                                                }
                                            ),
                                            icon = Icons.Rounded.CloudSync,
                                            enabled = !state.isUpdating && !state.loading && state.items.isNotEmpty(),
                                            onClick = viewModel::updateAll,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                        Spacer(Modifier.height(8.dp))
                                        AHint(stringResource(R.string.rulesets_hint))
                                    }
                                }
                            }
                            item(key = "label") {
                                ASectionLabel(stringResource(R.string.rulesets_summary))
                            }
                            if (state.items.isEmpty()) {
                                item(key = "empty") {
                                    ACard {
                                        AEmptyState(stringResource(R.string.rulesets_empty))
                                    }
                                }
                            } else {
                                items(state.items, key = { it.name }) { item ->
                                    RuleSetRow(
                                        item = item,
                                        updating = state.updating == item.name,
                                        enabled = !state.isUpdating && !state.loading,
                                        updatedAt = remember(item.updatedAt) { formatTime(item.updatedAt) },
                                        onUpdate = { viewModel.update(item.name) },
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
}

@Composable
private fun RuleSetRow(
    item: RuleSet,
    updating: Boolean,
    enabled: Boolean,
    updatedAt: String,
    onUpdate: () -> Unit,
) {
    val palette = appColors()
    ACard(padding = PaddingValues(14.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight(720), lineHeight = 17.sp),
                    color = palette.ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(
                        R.string.rulesets_item_meta,
                        item.behavior.ifBlank { item.type }.ifBlank { "—" },
                        item.ruleCount,
                        updatedAt,
                    ),
                    style = TextStyle(fontSize = 10.sp, lineHeight = 14.sp),
                    color = palette.muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(2.dp))
            ASecondaryButton(
                text = stringResource(
                    if (updating) R.string.rulesets_updating else R.string.rulesets_update
                ),
                enabled = enabled,
                onClick = onUpdate,
            )
        }
    }
}
