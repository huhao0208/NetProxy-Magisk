package com.fanjv.netproxy.feature.proxy.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fanjv.netproxy.R
import com.fanjv.netproxy.core.ui.theme.appColors
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text

/** 节点卡片：双列卡片与单列列表共用一套选中、测速与延迟配色。 */
@Composable
internal fun PolicyNodeCard(
    title: String,
    protocol: String,
    latency: String?,
    measuring: Boolean,
    selected: Boolean,
    enabled: Boolean,
    listMode: Boolean,
    onClick: () -> Unit,
) {
    val p = appColors()
    val shape = RoundedCornerShape(17.dp)
    val background = if (selected) p.accentSoft else p.field
    val borderColor = if (selected) p.accent.copy(alpha = 0.30f) else Color.Transparent
    val latencyText = latencyLabel(latency, measuring)
    val latencyTint = latencyColor(latency, measuring)
    val base = Modifier
        .fillMaxWidth()
        .clip(shape)
        .background(background)
        .border(1.dp, borderColor, shape)
        .semantics { this.selected = selected }
        .clickable(enabled = enabled, onClick = onClick)

    if (listMode) {
        Row(
            modifier = base
                .heightIn(min = 66.dp)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = title,
                modifier = Modifier.weight(1f),
                style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight(750), lineHeight = 16.sp),
                color = if (selected) p.accent else p.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Column(horizontalAlignment = Alignment.End) {
                if (protocol.isNotBlank()) {
                    Text(
                        text = protocol.uppercase(),
                        style = TextStyle(fontSize = 10.sp),
                        color = p.muted,
                        maxLines = 1,
                    )
                }
                if (latencyText != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = latencyText,
                        style = TextStyle(fontSize = 10.sp, fontWeight = FontWeight(750)),
                        color = latencyTint,
                        maxLines = 1,
                    )
                }
            }
            if (selected) {
                Checkmark()
            }
        }
    } else {
        Box(
            modifier = base
                .heightIn(min = 96.dp)
                .padding(12.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(min = 70.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = title,
                    modifier = Modifier.fillMaxWidth().padding(end = 18.dp),
                    style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight(750), lineHeight = 16.sp),
                    color = if (selected) p.accent else p.ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = protocol.uppercase(),
                        modifier = Modifier.weight(1f),
                        style = TextStyle(fontSize = 10.sp),
                        color = p.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (latencyText != null) {
                        Text(
                            text = latencyText,
                            style = TextStyle(fontSize = 10.sp, fontWeight = FontWeight(750)),
                            color = latencyTint,
                            maxLines = 1,
                        )
                    }
                }
            }
            if (selected) {
                Box(Modifier.align(Alignment.TopEnd)) { Checkmark() }
            }
        }
    }
}

@Composable
private fun Checkmark() {
    val p = appColors()
    Box(
        modifier = Modifier.size(19.dp).clip(CircleShape).background(p.accent),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.Check, null, Modifier.size(12.dp), tint = Color.White)
    }
}

@Composable
private fun latencyLabel(value: String?, measuring: Boolean): String? = when {
    measuring -> stringResource(R.string.latency_testing)
    value.isNullOrBlank() || value == "0" -> "—"
    value == "testing..." -> stringResource(R.string.latency_testing)
    value == "failed" -> stringResource(R.string.latency_failed)
    value == "timeout" -> stringResource(R.string.latency_timeout)
    else -> "$value ms"
}

@Composable
private fun latencyColor(value: String?, measuring: Boolean): Color {
    val p = appColors()
    return when {
        measuring || value == "testing..." -> p.accent
        value == "failed" || value == "timeout" -> p.red
        else -> when (value?.toIntOrNull() ?: return p.muted) {
            in 0..799 -> p.green
            in 800..1499 -> p.amber
            else -> p.red
        }
    }
}
