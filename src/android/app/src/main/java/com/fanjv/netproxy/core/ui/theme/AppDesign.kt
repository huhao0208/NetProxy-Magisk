package com.fanjv.netproxy.core.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color

/** A 方案设计稿的统一色板：浅色/深色与强调色都在这里派生。 */
@Immutable
data class AppPalette(
    val dark: Boolean,
    val ink: Color,
    val muted: Color,
    val line: Color,
    val card: Color,
    val backgroundTop: Color,
    val backgroundBottom: Color,
    val accent: Color,
    val accentSoft: Color,
    val green: Color,
    val greenSoft: Color,
    val amber: Color,
    val amberSoft: Color,
    val red: Color,
    val redSoft: Color,
    val chip: Color,
    val chipInk: Color,
    val field: Color,
    val fieldBorder: Color,
    val iconBox: Color,
    val iconBoxInk: Color,
    val cardStroke: Color,
    val switchOff: Color,
    val navBackground: Color,
    val scrim: Color,
)

val designAccentColors: List<Long> = listOf(
    0xFF2F6BFF,
    0xFF218A76,
    0xFF7A54D6,
    0xFFD06A2F,
)

fun appPalette(dark: Boolean, accentArgb: Int): AppPalette {
    val accentColor = if (accentArgb == 0) Color(0xFF2F6BFF) else Color(accentArgb)
    return if (dark) {
        AppPalette(
            dark = true,
            ink = Color(0xFFF5F7FB),
            muted = Color(0xFF98A3B7),
            line = Color(0x14FFFFFF),
            card = Color(0xFF171D29),
            backgroundTop = Color(0xFF0E131D),
            backgroundBottom = Color(0xFF0E131D),
            accent = accentColor,
            accentSoft = accentColor.copy(alpha = 0.18f),
            green = Color(0xFF4FC58C),
            greenSoft = Color(0xFF1E3A2C),
            amber = Color(0xFFF0B45C),
            amberSoft = Color(0xFF3A2E1B),
            red = Color(0xFFFF7B88),
            redSoft = Color(0xFF3D1E22),
            chip = Color(0xFF242D3C),
            chipInk = Color(0xFFAAB6C9),
            field = Color(0xFF1D2533),
            fieldBorder = Color(0xFF303A4D),
            iconBox = Color(0xFF222B3B),
            iconBoxInk = Color(0xFFDCE5F5),
            cardStroke = Color(0x10FFFFFF),
            switchOff = Color(0xFF3A4558),
            navBackground = Color(0xF2171D29),
            scrim = Color(0x66000000),
        )
    } else {
        AppPalette(
            dark = false,
            ink = Color(0xFF101828),
            muted = Color(0xFF667085),
            line = Color(0x12101828),
            card = Color(0xFFFFFFFF),
            backgroundTop = Color(0xFFEEF3FB),
            backgroundBottom = Color(0xFFF7F8FB),
            accent = accentColor,
            accentSoft = accentColor.copy(alpha = 0.10f),
            green = Color(0xFF2F9E68),
            greenSoft = Color(0xFFE9F7EF),
            amber = Color(0xFFC77B12),
            amberSoft = Color(0xFFFFF5E4),
            red = Color(0xFFCF3F4F),
            redSoft = Color(0xFFFFF0F1),
            chip = Color(0xFFF0F2F6),
            chipInk = Color(0xFF566176),
            field = Color(0xFFF7F9FC),
            fieldBorder = Color(0xFFDFE5EE),
            iconBox = Color(0xFFF1F4F9),
            iconBoxInk = Color(0xFF344054),
            cardStroke = Color(0x0A101828),
            switchOff = Color(0xFFCFD6E1),
            navBackground = Color(0xF5FFFFFF),
            scrim = Color(0x61101828),
        )
    }
}

val LocalAppPalette = compositionLocalOf { appPalette(false, 0xFF2F6BFF.toInt()) }

@Composable
@ReadOnlyComposable
fun appColors(): AppPalette = LocalAppPalette.current

@Composable
fun ProvideAppPalette(dark: Boolean, accentArgb: Int, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalAppPalette provides appPalette(dark, accentArgb), content = content)
}
