package com.fanjv.netproxy.feature.theme.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fanjv.netproxy.R
import com.fanjv.netproxy.core.ui.component.ACard
import com.fanjv.netproxy.core.ui.component.AColorDot
import com.fanjv.netproxy.core.ui.component.AHint
import com.fanjv.netproxy.core.ui.component.AOptionCard
import com.fanjv.netproxy.core.ui.component.ASectionTitle
import com.fanjv.netproxy.core.ui.component.ATopBar
import com.fanjv.netproxy.core.ui.component.AppBackground
import com.fanjv.netproxy.core.ui.theme.appColors
import com.fanjv.netproxy.core.ui.theme.designAccentColors
import com.fanjv.netproxy.navigation.LocalNavigator
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.SliderDefaults
import top.yukonga.miuix.kmp.basic.Text

/** 外观页：显示模式、强调色与界面缩放。 */
@Composable
internal fun ThemeSettingsScreen(viewModel: ThemeViewModel) {
    val navigator = LocalNavigator.current
    val theme by viewModel.state.collectAsStateWithLifecycle()
    val p = appColors()
    var sliderValue by remember(theme.pageScale) { mutableFloatStateOf(theme.pageScale) }

    AppBackground(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            ATopBar(
                title = stringResource(R.string.settings_theme),
                onBack = { navigator.pop() },
            )
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 40.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "display") {
                    ACard {
                        Column {
                            ASectionTitle(
                                icon = Icons.Rounded.Palette,
                                title = stringResource(R.string.a_theme_display),
                            )
                            Spacer(Modifier.height(12.dp))
                            AOptionCard(
                                title = stringResource(R.string.a_theme_light),
                                subtitle = stringResource(R.string.a_theme_light_sub),
                                selected = theme.themeMode == "light",
                                icon = Icons.Rounded.LightMode,
                                onClick = { viewModel.setThemeMode("light") },
                            )
                            Spacer(Modifier.height(8.dp))
                            AOptionCard(
                                title = stringResource(R.string.a_theme_dark),
                                subtitle = stringResource(R.string.a_theme_dark_sub),
                                selected = theme.themeMode == "dark",
                                icon = Icons.Rounded.DarkMode,
                                onClick = { viewModel.setThemeMode("dark") },
                            )
                            Spacer(Modifier.height(8.dp))
                            AOptionCard(
                                title = stringResource(R.string.a_theme_system),
                                subtitle = stringResource(R.string.a_theme_system_sub),
                                selected = theme.themeMode == "system",
                                icon = Icons.Rounded.BrightnessAuto,
                                onClick = { viewModel.setThemeMode("system") },
                            )
                        }
                    }
                }
                item(key = "accent") {
                    ACard {
                        Column {
                            ASectionTitle(
                                icon = Icons.Rounded.Palette,
                                title = stringResource(R.string.a_theme_accent),
                            )
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                designAccentColors.forEach { color ->
                                    val argb = color.toInt()
                                    AColorDot(
                                        color = Color(argb),
                                        selected = theme.keyColor == argb,
                                        onClick = { viewModel.setKeyColor(argb) },
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            AHint(stringResource(R.string.a_theme_accent_hint))
                        }
                    }
                }
                item(key = "scale") {
                    ACard {
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                            ) {
                                com.fanjv.netproxy.core.ui.component.AIconBox(
                                    icon = Icons.Rounded.AspectRatio,
                                    size = 32.dp,
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.settings_page_scale),
                                        style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight(720)),
                                        color = p.ink,
                                    )
                                    Text(
                                        text = stringResource(R.string.settings_page_scale_summary),
                                        style = TextStyle(fontSize = 10.sp),
                                        color = p.muted,
                                    )
                                }
                                Text(
                                    text = stringResource(
                                        R.string.percentage_value,
                                        (sliderValue * 100).toInt(),
                                    ),
                                    style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight(700)),
                                    color = p.muted,
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Slider(
                                value = sliderValue,
                                onValueChange = { sliderValue = it },
                                onValueChangeFinished = { viewModel.setPageScale(sliderValue) },
                                valueRange = 0.8f..1.1f,
                                showKeyPoints = true,
                                keyPoints = listOf(0.8f, 0.9f, 1f, 1.1f),
                                magnetThreshold = 0.01f,
                                hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                            )
                        }
                    }
                }
            }
        }
    }
}
