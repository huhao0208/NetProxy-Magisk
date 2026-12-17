package com.fanjv.netproxy.core.ui.component

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.NavigationItem
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextFieldColors
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.glass.*
import top.yukonga.miuix.kmp.glass.GlassTextFieldDefaults
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.More
import top.yukonga.miuix.kmp.layout.DialogDefaults
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.theme.MiuixTheme.textStyles
import top.yukonga.miuix.kmp.utils.MiuixPopupUtils.Companion.PopupLayout
import top.yukonga.miuix.kmp.utils.overScrollVertical

internal val LocalBarBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }
internal val LocalManagerBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }

internal enum class DialogActionRole { Normal, Primary, Destructive }

@Composable
internal fun dialogTextFieldColors(isError: Boolean = false): TextFieldColors {
    return GlassTextFieldDefaults.textFieldColors(
        borderColor = if (isError) colorScheme.error else colorScheme.primary,
    )
}

@Composable
internal fun AppDialogButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    enabled: Boolean = true, role: DialogActionRole = DialogActionRole.Normal,
) {
    GlassDialogButton(
        onClick, modifier, enabled = enabled,
        role = when (role) {
            DialogActionRole.Normal -> GlassDialogButtonRole.Normal
            DialogActionRole.Primary -> GlassDialogButtonRole.Primary
            DialogActionRole.Destructive -> GlassDialogButtonRole.Destructive
        },
        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(text, style = textStyles.button, textAlign = TextAlign.Center)
    }
}

internal fun Modifier.appBarOverscroll(scroll: ScrollBehavior) =
    overScrollVertical(onOffsetChanged = { scroll.state.overscrollOffset = it })

@Composable
internal fun AppDropdown(
    title: String, items: List<String>, selectedIndex: Int,
    modifier: Modifier = Modifier, enabled: Boolean = true, startAction: (@Composable () -> Unit)? = null,
    insideMargin: PaddingValues = BasicComponentDefaults.InsideMargin, onSelectedIndexChange: (Int) -> Unit,
) {
    GlassDropdownPreference(title = title, items = items, selectedIndex = selectedIndex,
        enabled = enabled, modifier = modifier, startAction = startAction, insideMargin = insideMargin,
        backdrop = glassBackdrop(LocalManagerBackdrop.current), onSelectedIndexChange = onSelectedIndexChange)
}

@Composable
internal fun AppBarButton(onClick: () -> Unit, enabled: Boolean = true, content: @Composable () -> Unit) {
    // GlassIconButton 不提供 enabled，保留点击保护和无障碍禁用语义。
    GlassIconButton(
        onClick = { if (enabled) onClick() },
        backdrop = glassBackdrop(LocalBarBackdrop.current),
        modifier = if (enabled) Modifier else Modifier.semantics { disabled() },
        content = content,
    )
}

@Composable
internal fun ManagerNavigationBar(items: List<NavigationItem>, selected: Int, onSelect: (Int) -> Unit,
    backdrop: LayerBackdrop?, modifier: Modifier) {
    val scene = glassBackdrop(backdrop)
    BoxWithConstraints(
        modifier.fillMaxWidth().padding(top = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        GlassNavigationBar(
            items.map { GlassNavigationItem(chromeIcon(it.icon), it.label, it.label) }, selected, onSelect,
            backdrop = scene,
            modifier = Modifier.padding(horizontal = if (maxWidth < 360.dp) 16.dp else 24.dp)
                .widthIn(max = 410.dp),
        )
    }
}

@Composable
internal fun AppTopAppBar(
    title: String, modifier: Modifier = Modifier, compact: Boolean = false,
    subtitle: String = "", scrollBehavior: ScrollBehavior? = null,
    navigationIcon: @Composable () -> Unit = {}, actions: @Composable RowScope.() -> Unit = {},
    bottomContent: @Composable () -> Unit = {},
    contentOffset: (() -> Float)? = null,
    titleAlpha: () -> Float = { 1f },
) {
    val p = com.fanjv.netproxy.core.ui.theme.appColors()
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .heightIn(min = 52.dp)
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            navigationIcon()
            Column(modifier = Modifier.weight(1f).padding(top = 4.dp)) {
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle.uppercase(),
                        style = TextStyle(fontSize = 10.sp, fontWeight = FontWeight(750), letterSpacing = 1.1.sp),
                        color = p.muted,
                    )
                    Spacer(Modifier.height(3.dp))
                }
                Text(
                    text = title,
                    style = TextStyle(
                        fontSize = 27.sp,
                        fontWeight = FontWeight(850),
                        letterSpacing = (-0.8).sp,
                        lineHeight = 32.sp,
                    ),
                    color = p.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                content = actions,
            )
        }
        bottomContent()
    }
}

@Composable
internal fun AppDialog(
    show: Boolean, title: String? = null, summary: String? = null,
    onDismissRequest: (() -> Unit)? = null, onDismissFinished: (() -> Unit)? = null,
    insideMargin: DpSize? = null, content: @Composable () -> Unit,
) {
    GlassDialog(onDismissRequest = { onDismissRequest?.invoke() }, show = show,
        backdrop = glassBackdrop(LocalManagerBackdrop.current), title = title, summary = summary,
        onDismissFinished = onDismissFinished, insideMargin = insideMargin ?: DialogDefaults.insideMargin,
        content = content)
}

@Composable
internal fun AppBottomSheet(
    show: Boolean, title: String? = null, onDismissRequest: () -> Unit,
    allowDismiss: Boolean = true, onDismissFinished: (() -> Unit)? = null,
    startAction: (@Composable () -> Unit)? = null, endAction: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    GlassBottomSheet(
        onDismissRequest = onDismissRequest,
        show = show,
        backdrop = glassBackdrop(LocalManagerBackdrop.current),
        title = title,
        allowDismiss = allowDismiss,
        onDismissFinished = onDismissFinished,
        startAction = startAction,
        endAction = endAction,
        modifier = Modifier.windowInsetsPadding(
            WindowInsets.tappableElement.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
        ),
    ) {
        // 玻璃延伸至手势栏，控件留在安全区内。
        Box(Modifier.navigationBarsPadding()) { content() }
    }
}

@Composable
internal fun AppSheetMoreMenu(entry: DropdownEntry, description: String) {
    val expanded = remember { mutableStateOf(false) }
    val anchor = rememberGlassPopupAnchor()
    val icon = MiuixIcons.Symbol.More.toImageVector()
    val backdrop = glassBackdrop(LocalManagerBackdrop.current)
    GlassIconButton(
        onClick = { expanded.value = !expanded.value },
        modifier = Modifier.glassPopupAnchor(anchor, GlassTopAppBarDefaults.ButtonSize / 2, floating = true),
    ) {
        Icon(icon, description, Modifier.glassPopupAnchorContent(anchor), tint = colorScheme.onSurface)
    }
    // 在弹窗外承载菜单，避免被标题按钮的尺寸裁剪。
    PopupLayout(visible = expanded, enableWindowDim = false, enableBackHandler = false) {
        Box(Modifier.fillMaxSize()) {
            GlassIconDropdownMenu(
                show = expanded.value, onDismissRequest = { expanded.value = false }, anchor = anchor,
                anchorContent = { Icon(icon, null, tint = colorScheme.onSurface) },
                entries = listOf(entry), backdrop = backdrop,
            )
        }
    }
}

@Composable
internal fun ManagerMenu(entries: List<DropdownEntry>, description: String, page: @Composable (@Composable () -> Unit) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val anchor = rememberGlassPopupAnchor()
    val scene = rememberBlurBackdrop()
    Box(Modifier.fillMaxSize()) {
        // 采样只包含页面和锚点，不包含浮层本身。
        Box(Modifier.fillMaxSize().then(if (scene == null) Modifier else Modifier.layerBackdrop(scene))) {
            page {
                GlassIconButton(onClick = { expanded = !expanded },
                    modifier = Modifier.glassPopupAnchor(anchor, GlassTopAppBarDefaults.ButtonSize / 2, floating = true)) {
                    Icon(MiuixIcons.Symbol.More.toImageVector(), description, Modifier.glassPopupAnchorContent(anchor), tint = colorScheme.onSurface)
                }
            }
        }
        GlassIconDropdownMenu(show = expanded, onDismissRequest = { expanded = false }, anchor = anchor,
            anchorContent = { Icon(MiuixIcons.Symbol.More.toImageVector(), null, tint = colorScheme.onSurface) },
            entries = entries, backdrop = glassBackdrop(scene),
            collapseOnSelection = true)
    }
}

private fun glassBackdrop(backdrop: LayerBackdrop?): LayerBackdrop? = backdrop?.takeIf { Build.VERSION.SDK_INT >= 33 }
