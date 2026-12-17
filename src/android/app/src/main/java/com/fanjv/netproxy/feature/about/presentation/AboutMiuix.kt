package com.fanjv.netproxy.feature.about.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fanjv.netproxy.R
import com.fanjv.netproxy.core.ui.component.ACard
import com.fanjv.netproxy.core.ui.component.AListCard
import com.fanjv.netproxy.core.ui.component.APrimaryButton
import com.fanjv.netproxy.core.ui.component.ASettingRow
import com.fanjv.netproxy.core.ui.component.ATopBar
import com.fanjv.netproxy.core.ui.component.AppBackground
import com.fanjv.netproxy.core.ui.component.LocalModuleAvailability
import com.fanjv.netproxy.core.ui.theme.appColors
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text

/** 关于页：版本、模块状态、更新入口与 fork 项目链接。 */
@Composable
internal fun AboutScreenMiuix(
    state: AboutUiState,
    actions: AboutScreenActions,
) {
    val p = appColors()
    val moduleAvailable = LocalModuleAvailability.current?.available == true
    val projectLink = state.links.firstOrNull { it.url.contains("github.com", ignoreCase = true) }
    val downloadLink = state.links.firstOrNull { it != projectLink }
    val projectUrl = projectLink?.url ?: "https://github.com/huhao0208/NetProxy-Magisk"
    val releasesUrl = projectUrl.substringBefore("#").trimEnd('/') + "/releases"
    val licenseUrl = projectUrl.substringBefore("#").trimEnd('/') + "/blob/main/LICENSE"

    AppBackground(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            ATopBar(
                title = state.title,
                onBack = actions.onBack,
            )
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 40.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "header") {
                    ACard {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(p.accent),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Speed,
                                    contentDescription = null,
                                    modifier = Modifier.size(30.dp),
                                    tint = Color.White,
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = state.appName,
                                style = TextStyle(
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight(850),
                                    letterSpacing = (-0.4).sp,
                                ),
                                color = p.ink,
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = "Android ${state.versionName} · fork build",
                                style = TextStyle(fontSize = 11.sp),
                                color = p.muted,
                            )
                            Spacer(Modifier.height(16.dp))
                            APrimaryButton(
                                text = stringResource(R.string.a_about_check),
                                icon = Icons.Rounded.Refresh,
                                onClick = { actions.onOpenLink(releasesUrl) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                item(key = "links") {
                    AListCard {
                        ASettingRow(
                            icon = Icons.Rounded.Shield,
                            title = stringResource(R.string.a_about_module),
                            subtitle = "",
                            trailingText = stringResource(
                                if (moduleAvailable) R.string.a_about_normal
                                else R.string.a_about_unavailable
                            ),
                            divider = true,
                        )
                        ASettingRow(
                            icon = Icons.Rounded.Link,
                            title = stringResource(R.string.a_about_project),
                            subtitle = projectUrl.removePrefix("https://"),
                            showChevron = true,
                            divider = downloadLink != null,
                            onClick = { actions.onOpenLink(projectUrl) },
                        )
                        if (downloadLink != null) {
                            ASettingRow(
                                icon = Icons.Rounded.Description,
                                title = downloadLink.label,
                                subtitle = downloadLink.url.removePrefix("https://"),
                                showChevron = true,
                                divider = true,
                                onClick = { actions.onOpenLink(downloadLink.url) },
                            )
                        }
                        ASettingRow(
                            icon = Icons.Rounded.Shield,
                            title = stringResource(R.string.a_about_license),
                            subtitle = stringResource(R.string.a_about_license_sub),
                            showChevron = true,
                            divider = false,
                            onClick = { actions.onOpenLink(licenseUrl) },
                        )
                    }
                }
            }
        }
    }
}
