package com.fanjv.netproxy.core.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeColorSpec
import top.yukonga.miuix.kmp.theme.ThemePaletteStyle
import top.yukonga.miuix.kmp.theme.ThemeController as MiuixThemeController

object AppThemeDefaults {
    const val miuixMonet = false
    val keyColor = 0xFF2F6BFF.toInt()
    val paletteStyle = ThemePaletteStyle.TonalSpot
    val colorSpec = ThemeColorSpec.Spec2025
}

@Composable
internal fun NetProxyTheme(
    miuixMonet: Boolean,
    keyColor: Int,
    paletteStyle: ThemePaletteStyle,
    colorSpec: ThemeColorSpec,
    isDark: Boolean,
    content: @Composable () -> Unit,
) {
    val controller = remember(miuixMonet, keyColor, isDark, paletteStyle, colorSpec) {
        MiuixThemeController(
            if (miuixMonet) ColorSchemeMode.MonetSystem else ColorSchemeMode.System,
            keyColor = Color(if (keyColor == 0) AppThemeDefaults.keyColor else keyColor),
            isDark = isDark,
            paletteStyle = paletteStyle,
            colorSpec = colorSpec,
        )
    }

    MiuixTheme(controller = controller, content = content)
}

@Composable
@ReadOnlyComposable
fun isInDarkTheme(): Boolean = appColors().dark

/** 主题设置中可选的预设关键色。 */
val keyColorOptions = designAccentColors.map { Color(it.toInt()).toArgb() }
