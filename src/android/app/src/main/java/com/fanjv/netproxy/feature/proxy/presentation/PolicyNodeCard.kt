package com.fanjv.netproxy.feature.proxy.presentation

import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fanjv.netproxy.R
import com.fanjv.netproxy.core.ui.theme.appColors
import java.util.Locale
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text

/** 节点页布局：双列、三列紧凑、单列宽卡片与紧凑列表。 */
internal enum class NodeLayout(
    val storageKey: String,
    @StringRes val titleRes: Int,
    @StringRes val summaryRes: Int,
) {
    Grid("grid", R.string.node_layout_grid, R.string.node_layout_grid_summary),
    Dense("dense", R.string.node_layout_dense, R.string.node_layout_dense_summary),
    Single("single", R.string.node_layout_single, R.string.node_layout_single_summary),
    List("list", R.string.node_layout_compact, R.string.node_layout_compact_summary),
    ;

    companion object {
        fun fromKey(key: String?): NodeLayout? = entries.firstOrNull { it.storageKey == key }
    }
}

@Immutable
internal class TestMotion(val sweep: State<Float>, val pulse: State<Float>)

@Composable
internal fun rememberTestMotion(active: Boolean): TestMotion? {
    if (!active) return null
    val sweepTransition = rememberInfiniteTransition(label = "nodeSweep")
    val sweep = sweepTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1350, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "nodeSweepProgress",
    )
    val pulseTransition = rememberInfiniteTransition(label = "nodePulse")
    val pulse = pulseTransition.animateFloat(
        initialValue = 0.3f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 620, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "nodePulseAlpha",
    )
    return remember(sweep, pulse) { TestMotion(sweep, pulse) }
}

/** 节点卡片：四种布局共用选中、测速动效、延迟与带宽配色。 */
@Composable
internal fun PolicyNodeCard(
    title: String,
    protocol: String,
    latency: String?,
    measuring: Boolean,
    selected: Boolean,
    enabled: Boolean,
    canTest: Boolean,
    layout: NodeLayout,
    motion: TestMotion? = null,
    speedBytesPerSecond: Long? = null,
    speedTesting: Boolean = false,
    onClick: () -> Unit,
    onTest: () -> Unit,
) {
    val p = appColors()
    val shape = RoundedCornerShape(17.dp)
    val activeMeasuring = measuring || speedTesting
    val background = if (selected) p.accentSoft else p.field
    val borderColor = when {
        activeMeasuring -> p.accent.copy(alpha = 0.38f)
        selected -> p.accent.copy(alpha = 0.30f)
        else -> Color.Transparent
    }
    val latencyText = latencyLabel(latency, measuring)
    val tint = latencyColor(latency, measuring)
    val speedText = speedLabel(speedBytesPerSecond, speedTesting)
    val speedTint = speedColor(speedBytesPerSecond, speedTesting)
    val sweep = if (activeMeasuring) motion?.sweep else null
    val pulse = if (activeMeasuring) motion?.pulse else null
    val pop = remember { Animatable(1f) }
    var lastLatency by remember { mutableStateOf(latency) }
    LaunchedEffect(latency) {
        if (latency != lastLatency) {
            lastLatency = latency
            pop.snapTo(1.16f)
            pop.animateTo(1f, tween(durationMillis = 240, easing = FastOutSlowInEasing))
        }
    }
    val sweepColor = p.accent.copy(alpha = 0.16f)
    val base = Modifier
        .fillMaxWidth()
        .clip(shape)
        .background(background)
        .border(1.dp, borderColor, shape)
        .then(
            if (sweep != null) {
                Modifier.drawWithContent {
                    drawContent()
                    val width = size.width
                    val band = width * 0.45f
                    val x = -band + (width + band) * sweep.value
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(Color.Transparent, sweepColor, Color.Transparent),
                            startX = x,
                            endX = x + band,
                        ),
                    )
                }
            } else {
                Modifier
            }
        )
        .semantics { this.selected = selected }
        .clickable(enabled = enabled, onClick = onClick)

    when (layout) {
        NodeLayout.Dense -> {
            Box(
                modifier = base
                    .heightIn(min = 78.dp)
                    .padding(horizontal = 10.dp, vertical = 10.dp),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 58.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = title,
                        modifier = Modifier.fillMaxWidth().padding(end = if (selected) 16.dp else 0.dp),
                        style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight(750), lineHeight = 14.sp),
                        color = if (selected) p.accent else p.ink,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = protocol.uppercase(),
                            modifier = Modifier.weight(1f),
                            style = TextStyle(fontSize = 9.sp),
                            color = p.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Column(horizontalAlignment = Alignment.End) {
                            if (speedText != null) {
                                SpeedBadge(
                                    speedText = speedText,
                                    tint = speedTint,
                                    measuring = speedTesting,
                                    pulse = pulse,
                                    fontSize = 9.sp,
                                    dotSize = 4.dp,
                                )
                            }
                            if (latencyText != null) {
                                LatencyAction(
                                    latencyText = latencyText,
                                    tint = tint,
                                    pop = pop,
                                    measuring = measuring,
                                    pulse = pulse,
                                    enabled = canTest,
                                    onClick = onTest,
                                    fontSize = 9.sp,
                                    dotSize = 4.dp,
                                )
                            }
                        }
                    }
                }
                if (selected) {
                    Box(Modifier.align(Alignment.TopEnd)) { Checkmark(size = 16.dp, iconSize = 10.dp) }
                }
            }
        }

        NodeLayout.List -> {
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
                    if (speedText != null || latencyText != null) {
                        Spacer(Modifier.height(2.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (speedText != null) {
                                SpeedBadge(
                                    speedText = speedText,
                                    tint = speedTint,
                                    measuring = speedTesting,
                                    pulse = pulse,
                                )
                            }
                            if (latencyText != null) {
                                LatencyAction(
                                    latencyText = latencyText,
                                    tint = tint,
                                    pop = pop,
                                    measuring = measuring,
                                    pulse = pulse,
                                    enabled = canTest,
                                    onClick = onTest,
                                )
                            }
                        }
                    }
                }
                if (selected) {
                    Checkmark()
                }
            }
        }

        NodeLayout.Single -> {
            Box(
                modifier = base
                    .heightIn(min = 82.dp)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = title,
                        modifier = Modifier.fillMaxWidth().padding(end = if (selected) 24.dp else 0.dp),
                        style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight(750), lineHeight = 17.sp),
                        color = if (selected) p.accent else p.ink,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = protocol.uppercase(),
                            modifier = Modifier.weight(1f),
                            style = TextStyle(fontSize = 10.sp),
                            color = p.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (speedText != null) {
                            SpeedBadge(
                                speedText = speedText,
                                tint = speedTint,
                                measuring = speedTesting,
                                pulse = pulse,
                                fontSize = 11.sp,
                                pill = true,
                            )
                        }
                        if (latencyText != null) {
                            LatencyAction(
                                latencyText = latencyText,
                                tint = tint,
                                pop = pop,
                                measuring = measuring,
                                pulse = pulse,
                                enabled = canTest,
                                onClick = onTest,
                                fontSize = 11.sp,
                                pill = latencyText != "—",
                            )
                        }
                    }
                }
                if (selected) {
                    Box(Modifier.align(Alignment.TopEnd)) { Checkmark() }
                }
            }
        }

        NodeLayout.Grid -> {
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
                        verticalAlignment = Alignment.Bottom,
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
                        Column(horizontalAlignment = Alignment.End) {
                            if (speedText != null) {
                                SpeedBadge(
                                    speedText = speedText,
                                    tint = speedTint,
                                    measuring = speedTesting,
                                    pulse = pulse,
                                )
                            }
                            if (latencyText != null) {
                                LatencyAction(
                                    latencyText = latencyText,
                                    tint = tint,
                                    pop = pop,
                                    measuring = measuring,
                                    pulse = pulse,
                                    enabled = canTest,
                                    onClick = onTest,
                                )
                            }
                        }
                    }
                }
                if (selected) {
                    Box(Modifier.align(Alignment.TopEnd)) { Checkmark() }
                }
            }
        }
    }
}

@Composable
private fun TestingDot(pulse: State<Float>?, size: Dp = 5.dp) {
    val p = appColors()
    Box(
        modifier = Modifier
            .size(size)
            .graphicsLayer { alpha = pulse?.value ?: 1f }
            .clip(CircleShape)
            .background(p.accent),
    )
}

@Composable
private fun SpeedBadge(
    speedText: String,
    tint: Color,
    measuring: Boolean,
    pulse: State<Float>?,
    fontSize: TextUnit = 10.sp,
    dotSize: Dp = 5.dp,
    pill: Boolean = false,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(if (pill) tint.copy(alpha = 0.12f) else Color.Transparent)
            .padding(horizontal = if (pill) 8.dp else 3.dp, vertical = if (pill) 3.dp else 1.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        if (measuring) {
            TestingDot(pulse, size = dotSize)
        } else {
            Icon(
                imageVector = Icons.Rounded.Speed,
                contentDescription = null,
                modifier = Modifier.size(if (fontSize < 10.sp) 10.dp else 11.dp),
                tint = tint,
            )
        }
        Text(
            text = speedText,
            style = TextStyle(fontSize = fontSize, fontWeight = FontWeight(750)),
            color = tint,
            maxLines = 1,
        )
    }
}

@Composable
private fun LatencyAction(
    latencyText: String?,
    tint: Color,
    pop: Animatable<Float, AnimationVector1D>,
    measuring: Boolean,
    pulse: State<Float>?,
    enabled: Boolean,
    onClick: () -> Unit,
    fontSize: TextUnit = 10.sp,
    dotSize: Dp = 5.dp,
    pill: Boolean = false,
) {
    val p = appColors()
    val active = enabled && !measuring
    val clickModifier = if (active) Modifier.clickable(onClick = onClick) else Modifier
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(if (pill) tint.copy(alpha = 0.12f) else Color.Transparent)
            .then(clickModifier)
            .padding(horizontal = if (pill) 8.dp else 3.dp, vertical = if (pill) 3.dp else 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        if (measuring) {
            TestingDot(pulse, size = dotSize)
        } else {
            Icon(
                imageVector = Icons.Rounded.Bolt,
                contentDescription = stringResource(R.string.node_test_single),
                modifier = Modifier.size(if (fontSize < 10.sp) 10.dp else 12.dp),
                tint = p.muted,
            )
        }
        if (latencyText != null) LatencyText(latencyText, tint, pop, fontSize)
    }
}

@Composable
private fun LatencyText(
    text: String,
    color: Color,
    pop: Animatable<Float, AnimationVector1D>,
    fontSize: TextUnit = 10.sp,
) {
    Text(
        text = text,
        modifier = Modifier.graphicsLayer {
            scaleX = pop.value
            scaleY = pop.value
        },
        style = TextStyle(fontSize = fontSize, fontWeight = FontWeight(750)),
        color = color,
        maxLines = 1,
    )
}

@Composable
private fun Checkmark(size: Dp = 19.dp, iconSize: Dp = 12.dp) {
    val p = appColors()
    Box(
        modifier = Modifier.size(size).clip(CircleShape).background(p.accent),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.Check, null, Modifier.size(iconSize), tint = Color.White)
    }
}

internal fun formatSpeedRate(bytesPerSecond: Long): String = when {
    bytesPerSecond >= 1_048_576L -> String.format(Locale.US, "%.1f MB/s", bytesPerSecond / 1_048_576.0)
    bytesPerSecond >= 1_024L -> String.format(Locale.US, "%.0f KB/s", bytesPerSecond / 1_024.0)
    else -> "$bytesPerSecond B/s"
}

@Composable
private fun speedLabel(bytesPerSecond: Long?, measuring: Boolean): String? = when {
    measuring -> stringResource(R.string.speed_testing)
    bytesPerSecond == null || bytesPerSecond == 0L -> null
    bytesPerSecond < 0L -> stringResource(R.string.speed_failed)
    else -> formatSpeedRate(bytesPerSecond)
}

@Composable
private fun speedColor(bytesPerSecond: Long?, measuring: Boolean): Color {
    val p = appColors()
    return when {
        measuring -> p.accent
        bytesPerSecond == null || bytesPerSecond == 0L -> p.muted
        bytesPerSecond < 0L -> p.red
        bytesPerSecond >= 5L * 1_048_576L -> p.green
        bytesPerSecond >= 1_048_576L -> p.amber
        else -> p.red
    }
}

@Composable
private fun latencyLabel(value: String?, measuring: Boolean): String? = when {
    measuring && !hasLatencyValue(value) -> stringResource(R.string.latency_testing)
    value.isNullOrBlank() || value == "0" -> "—"
    value == "testing..." -> stringResource(R.string.latency_testing)
    value == "failed" -> stringResource(R.string.latency_failed)
    value == "timeout" -> stringResource(R.string.latency_timeout)
    else -> "$value ms"
}

private fun hasLatencyValue(value: String?): Boolean =
    !value.isNullOrBlank() && value != "0" && value != "testing..."

@Composable
private fun latencyColor(value: String?, measuring: Boolean): Color {
    val p = appColors()
    val numeric = value?.toIntOrNull()
    return when {
        value == "testing..." || measuring && (numeric == null || numeric <= 0) -> p.accent
        value == "failed" || value == "timeout" -> p.red
        numeric == null || numeric <= 0 -> p.muted
        else -> when (numeric) {
            in 0..799 -> p.green
            in 800..1499 -> p.amber
            else -> p.red
        }
    }
}
