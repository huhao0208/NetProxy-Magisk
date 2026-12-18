package com.fanjv.netproxy.feature.proxy.presentation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.fanjv.netproxy.R
import com.fanjv.netproxy.core.ui.component.AppBottomSheet
import com.fanjv.netproxy.core.ui.component.AppOverlayList
import com.fanjv.netproxy.core.ui.component.AppOverlayListDivider
import com.fanjv.netproxy.core.ui.component.chromeIcon
import com.fanjv.netproxy.core.ui.theme.appColors
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme

/** 节点页布局选择器：用示意图区分四种节点布局。 */
@Composable
internal fun NodeLayoutPickerSheet(
    show: Boolean,
    layout: NodeLayout,
    onDismissRequest: () -> Unit,
    onSelect: (NodeLayout) -> Unit,
) {
    AppBottomSheet(
        show = show,
        title = stringResource(R.string.node_layout_picker),
        onDismissRequest = onDismissRequest,
    ) {
        AppOverlayList(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 520.dp)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 8.dp)
        ) {
            NodeLayout.entries.forEachIndexed { index, option ->
                BasicComponent(
                    title = stringResource(option.titleRes),
                    summary = stringResource(option.summaryRes),
                    startAction = { LayoutPreview(option) },
                    endActions = { if (option == layout) SelectedMark() },
                    onClick = {
                        onSelect(option)
                        onDismissRequest()
                    },
                )
                if (index != NodeLayout.entries.lastIndex) {
                    AppOverlayListDivider()
                }
            }
        }
    }
}

@Composable
private fun LayoutPreview(layout: NodeLayout) {
    val p = appColors()
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(p.accentSoft),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(22.dp)) {
            val ink = p.accent
            val gap = size.width * 0.12f
            when (layout) {
                NodeLayout.Grid -> {
                    val cellWidth = (size.width - gap) / 2f
                    val cellHeight = (size.height - gap) / 2f
                    val radius = CornerRadius(cellWidth * 0.22f)
                    drawRoundRect(ink, Offset(0f, 0f), Size(cellWidth, cellHeight), radius)
                    drawRoundRect(ink, Offset(cellWidth + gap, 0f), Size(cellWidth, cellHeight), radius)
                    drawRoundRect(ink, Offset(0f, cellHeight + gap), Size(cellWidth, cellHeight), radius)
                    drawRoundRect(
                        ink,
                        Offset(cellWidth + gap, cellHeight + gap),
                        Size(cellWidth, cellHeight),
                        radius,
                    )
                }

                NodeLayout.Dense -> {
                    val columns = 3
                    val rows = 2
                    val cellWidth = (size.width - gap * (columns - 1)) / columns
                    val cellHeight = (size.height - gap * (rows - 1)) / rows
                    val radius = CornerRadius(cellWidth * 0.22f)
                    repeat(rows) { row ->
                        repeat(columns) { column ->
                            drawRoundRect(
                                ink,
                                Offset(column * (cellWidth + gap), row * (cellHeight + gap)),
                                Size(cellWidth, cellHeight),
                                radius,
                            )
                        }
                    }
                }

                NodeLayout.Single -> {
                    val rowHeight = (size.height - gap) / 2f
                    val radius = CornerRadius(rowHeight * 0.3f)
                    drawRoundRect(ink, Offset.Zero, Size(size.width, rowHeight), radius)
                    drawRoundRect(ink, Offset(0f, rowHeight + gap), Size(size.width, rowHeight), radius)
                }

                NodeLayout.List -> {
                    val rows = 3
                    val rowHeight = size.height / rows
                    val dot = size.width * 0.16f
                    val dotRadius = CornerRadius(dot / 2f)
                    repeat(rows) { index ->
                        val centerY = rowHeight * index + rowHeight / 2f
                        drawRoundRect(
                            ink,
                            Offset(0f, centerY - dot / 2f),
                            Size(dot, dot),
                            dotRadius,
                        )
                        drawRoundRect(
                            ink.copy(alpha = 0.7f),
                            Offset(dot + gap, centerY - rowHeight * 0.16f),
                            Size(size.width - dot - gap, rowHeight * 0.32f),
                            CornerRadius(rowHeight * 0.16f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectedMark() {
    Icon(
        imageVector = chromeIcon(Icons.Rounded.Check),
        contentDescription = null,
        tint = colorScheme.primary,
    )
}
