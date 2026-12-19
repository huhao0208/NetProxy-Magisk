package com.fanjv.netproxy.core.ui.component

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp

@Composable
fun AdaptiveTopAppBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    bottomContent: @Composable () -> Unit = {},
) {
    val containerSize = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    val isWideScreen = with(density) { containerSize.width.toDp() >= 600.dp }

    AppTopAppBar(
        title = title,
        modifier = modifier,
        compact = isWideScreen,
        subtitle = subtitle,
        navigationIcon = navigationIcon,
        actions = actions,
        bottomContent = bottomContent,
    )
}
