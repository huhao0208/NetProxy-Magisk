package com.fanjv.netproxy.core.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fanjv.netproxy.R
import com.fanjv.netproxy.core.ui.theme.AppPalette
import com.fanjv.netproxy.core.ui.theme.appColors
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text

/** A 方案设计系统的通用积木：卡片、章节标题、列表行、开关、按钮、输入框。 */

@Composable
fun AppBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val p = appColors()
    Box(
        modifier = modifier.background(
            Brush.verticalGradient(listOf(p.backgroundTop, p.backgroundBottom))
        ),
        content = content,
    )
}

@Composable
fun ACard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    padding: PaddingValues = PaddingValues(16.dp),
    container: Color = appColors().card,
    radius: Dp = 24.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val p = appColors()
    val shape = RoundedCornerShape(radius)
    val shadow = if (p.dark) Modifier else Modifier.shadow(3.dp, shape, clip = false)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(shadow)
            .clip(shape)
            .background(container)
            .border(1.dp, p.cardStroke, shape)
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(padding),
        content = content,
    )
}

@Composable
fun AListCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    ACard(modifier = modifier, padding = PaddingValues(0.dp)) {
        Column(content = content)
    }
}

@Composable
fun ARoundButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    iconModifier: Modifier = Modifier,
    size: Dp = 44.dp,
    iconSize: Dp = 20.dp,
    container: Color = appColors().card,
    tint: Color? = null,
    enabled: Boolean = true,
) {
    val p = appColors()
    Box(
        modifier = modifier
            .size(size)
            .then(if (p.dark) Modifier else Modifier.shadow(2.dp, CircleShape, clip = false))
            .clip(CircleShape)
            .background(container)
            .border(1.dp, p.cardStroke, CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = iconModifier.size(iconSize),
            tint = tint ?: if (enabled) p.ink else p.muted,
        )
    }
}

@Composable
fun ATopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val p = appColors()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (onBack != null) {
            ARoundButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = stringResource(R.string.back),
                onClick = onBack,
                size = 36.dp,
                iconSize = 18.dp,
            )
        }
        Column(modifier = Modifier.weight(1f).padding(top = 4.dp)) {
            if (!subtitle.isNullOrBlank()) {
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
}

@Composable
fun AIconBox(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    size: Dp = 30.dp,
    iconSize: Dp = 17.dp,
    container: Color = appColors().iconBox,
    tint: Color = appColors().iconBoxInk,
) {
    Box(
        modifier = modifier.size(size).clip(RoundedCornerShape(10.dp)).background(container),
        contentAlignment = Alignment.Center,
    ) {
        Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(iconSize), tint = tint)
    }
}

enum class PillTone { Green, Blue, Amber, Red, Neutral }

@Composable
fun APill(
    text: String,
    tone: PillTone = PillTone.Neutral,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    showDot: Boolean = false,
    pulseDot: Boolean = false,
) {
    val p = appColors()
    val background = when (tone) {
        PillTone.Green -> p.greenSoft
        PillTone.Blue -> p.accentSoft
        PillTone.Amber -> p.amberSoft
        PillTone.Red -> p.redSoft
        PillTone.Neutral -> p.chip
    }
    val foreground = when (tone) {
        PillTone.Green -> p.green
        PillTone.Blue -> p.accent
        PillTone.Amber -> p.amber
        PillTone.Red -> p.red
        PillTone.Neutral -> p.muted
    }
    Row(
        modifier = modifier.clip(CircleShape).background(background).padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (showDot) {
            if (pulseDot) {
                PulsingStatusDot(foreground)
            } else {
                Box(Modifier.size(6.dp).clip(CircleShape).background(foreground))
            }
        }
        if (icon != null) {
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(12.dp), tint = foreground)
        }
        Text(
            text = text,
            style = TextStyle(fontSize = 10.sp, fontWeight = FontWeight(750), lineHeight = 12.sp),
            color = foreground,
            maxLines = 1,
        )
    }
}

@Composable
private fun PulsingStatusDot(color: Color) {
    val transition = rememberInfiniteTransition(label = "pillDot")
    val pulse = transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pillDotPulse",
    )
    Box(
        modifier = Modifier
            .size(6.dp)
            .graphicsLayer {
                val value = pulse.value
                alpha = value
                scaleX = 0.85f + 0.3f * value
                scaleY = 0.85f + 0.3f * value
            }
            .clip(CircleShape)
            .background(color),
    )
}

@Composable
fun ASectionTitle(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit = {},
) {
    val p = appColors()
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AIconBox(icon)
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight(750), lineHeight = 20.sp),
            color = p.ink,
        )
        trailing()
    }
}

@Composable
fun ASettingRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    trailingText: String? = null,
    onClick: (() -> Unit)? = null,
    showChevron: Boolean = false,
    divider: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
) {
    val p = appColors()
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 62.dp)
                .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            AIconBox(icon = icon, size = 32.dp, iconSize = 17.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight(720), lineHeight = 17.sp),
                    color = p.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = TextStyle(fontSize = 10.sp, lineHeight = 14.sp),
                        color = p.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (trailing != null) {
                trailing()
            } else if (!trailingText.isNullOrBlank()) {
                Text(
                    text = trailingText,
                    style = TextStyle(fontSize = 10.sp, fontWeight = FontWeight(600)),
                    color = p.muted,
                    maxLines = 1,
                )
            }
            if (showChevron) {
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = p.muted,
                )
            }
        }
        if (divider) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(1.dp).background(p.line))
        }
    }
}

@Composable
fun AToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val p = appColors()
    val thumbOffset by animateDpAsState(if (checked) 18.dp else 0.dp, label = "appToggle")
    Box(
        modifier = modifier
            .width(44.dp)
            .height(26.dp)
            .clip(CircleShape)
            .background(if (checked) p.accent else p.switchOff)
            .clickable(enabled = enabled) { onCheckedChange(!checked) },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .padding(3.dp)
                .offset(x = thumbOffset)
                .size(20.dp)
                .shadow(1.dp, CircleShape)
                .clip(CircleShape)
                .background(Color.White),
        )
    }
}

@Composable
fun ASwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    divider: Boolean = true,
) {
    val p = appColors()
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 62.dp)
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            AIconBox(icon = icon, size = 32.dp, iconSize = 17.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight(720), lineHeight = 17.sp),
                    color = p.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = TextStyle(fontSize = 10.sp, lineHeight = 14.sp),
                    color = p.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            AToggle(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
        }
        if (divider) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(1.dp).background(p.line))
        }
    }
}

@Composable
fun APrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    val p = appColors()
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = modifier
            .height(46.dp)
            .clip(shape)
            .background(if (enabled) p.accent else p.accent.copy(alpha = 0.35f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(17.dp), tint = Color.White)
            Spacer(Modifier.width(7.dp))
        }
        Text(
            text = text,
            style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight(750)),
            color = Color.White,
            maxLines = 1,
        )
    }
}

@Composable
fun ASecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    danger: Boolean = false,
    enabled: Boolean = true,
) {
    val p = appColors()
    val foreground = if (danger) p.red else p.accent
    Row(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(15.dp))
            .background(if (danger) p.redSoft else p.accentSoft)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(16.dp), tint = foreground)
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text,
            style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight(750)),
            color = foreground,
            maxLines = 1,
        )
    }
}

@Composable
fun AAddCard(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Rounded.Add,
) {
    val p = appColors()
    val shape = RoundedCornerShape(17.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(shape)
            .background(p.card.copy(alpha = if (p.dark) 0.5f else 0.6f))
            .border(1.dp, p.accent.copy(alpha = 0.4f), shape)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, Modifier.size(17.dp), tint = p.accent)
        Spacer(Modifier.width(6.dp))
        Text(
            text = text,
            style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight(750)),
            color = p.accent,
            maxLines = 1,
        )
    }
}

@Composable
fun AOptionCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    showRadio: Boolean = true,
    enabled: Boolean = true,
) {
    val p = appColors()
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .clip(shape)
            .background(if (selected) p.accentSoft else p.field)
            .border(1.dp, if (selected) p.accent.copy(alpha = 0.32f) else Color.Transparent, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(20.dp), tint = if (selected) p.accent else p.muted)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight(750), lineHeight = 16.sp),
                color = if (selected) p.accent else p.ink,
                maxLines = 1,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = TextStyle(fontSize = 10.sp, lineHeight = 14.sp),
                color = p.muted,
                maxLines = 2,
            )
        }
        if (showRadio) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(if (selected) p.accent else Color.Transparent)
                    .border(2.dp, if (selected) p.accent else p.switchOff, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) {
                    Icon(Icons.Rounded.Check, null, Modifier.size(12.dp), tint = Color.White)
                }
            }
        }
    }
}

@Composable
fun AMetricCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    val p = appColors()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 78.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(p.field)
            .padding(13.dp),
    ) {
        Text(
            text = label,
            style = TextStyle(fontSize = 10.sp, lineHeight = 13.sp),
            color = p.muted,
            maxLines = 1,
        )
        Spacer(Modifier.height(7.dp))
        Text(
            text = value,
            style = TextStyle(fontSize = 19.sp, fontWeight = FontWeight(800), letterSpacing = (-0.5).sp, lineHeight = 23.sp),
            color = p.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun AFilterChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = appColors()
    Box(
        modifier = modifier
            .height(38.dp)
            .clip(CircleShape)
            .background(if (selected) p.accent else p.card)
            .border(1.dp, if (selected) Color.Transparent else p.cardStroke, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight(700)),
            color = if (selected) Color.White else p.muted,
            maxLines = 1,
        )
    }
}

@Composable
fun ASearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    icon: ImageVector,
) {
    val p = appColors()
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(shape)
            .background(p.card)
            .border(1.dp, p.cardStroke, shape)
            .padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, null, Modifier.size(17.dp), tint = p.muted)
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.weight(1f),
            textStyle = TextStyle(fontSize = 13.sp, color = p.ink),
            singleLine = true,
            cursorBrush = SolidColor(p.accent),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder,
                            style = TextStyle(fontSize = 13.sp),
                            color = p.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    inner()
                }
            },
        )
    }
}

@Composable
fun AField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    singleLine: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Text,
    enabled: Boolean = true,
    isError: Boolean = false,
) {
    val p = appColors()
    Column(modifier = modifier.fillMaxWidth()) {
        if (label.isNotBlank()) {
            Text(
                text = label,
                style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight(750)),
                color = p.muted,
            )
            Spacer(Modifier.height(6.dp))
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(13.dp))
                .background(p.field)
                .border(1.dp, if (isError) p.red else p.fieldBorder, RoundedCornerShape(13.dp))
                .padding(horizontal = 12.dp, vertical = 11.dp),
            textStyle = TextStyle(
                fontSize = 12.sp,
                color = if (enabled) p.ink else p.muted,
                lineHeight = 17.sp,
            ),
            singleLine = singleLine,
            enabled = enabled,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            cursorBrush = SolidColor(if (enabled) p.accent else p.muted),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty() && placeholder.isNotEmpty()) {
                        Text(
                            text = placeholder,
                            style = TextStyle(fontSize = 12.sp),
                            color = if (isError) p.red.copy(alpha = 0.75f) else p.muted,
                            maxLines = 1,
                        )
                    }
                    inner()
                }
            },
        )
    }
}

@Composable
fun AHint(text: String, modifier: Modifier = Modifier) {
    val p = appColors()
    Text(
        text = text,
        modifier = modifier.padding(horizontal = 2.dp),
        style = TextStyle(fontSize = 11.sp, lineHeight = 16.sp),
        color = p.muted,
    )
}

@Composable
fun AEmptyState(text: String, modifier: Modifier = Modifier) {
    val p = appColors()
    Box(
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 22.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = TextStyle(fontSize = 12.sp, lineHeight = 17.sp),
            color = p.muted,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun ASectionLabel(text: String, modifier: Modifier = Modifier) {
    val p = appColors()
    Text(
        text = text,
        modifier = modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 4.dp),
        style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight(750), letterSpacing = 0.4.sp),
        color = p.muted,
    )
}

/** 首页/运行详情使用的迷你流量折线。 */
@Composable
fun ASparkline(
    values: List<Long>,
    color: Color,
    modifier: Modifier = Modifier,
) {
    var from by remember { mutableStateOf(values) }
    var target by remember { mutableStateOf(values) }
    val progress = remember { Animatable(1f) }
    // 复用绘制路径与渐变色数组，避免首页每秒插值动画期间每帧分配临时 Path 与集合。
    val strokePath = remember { Path() }
    val fillPath = remember { Path() }
    val fillColors = remember(color) { listOf(color.copy(alpha = 0.18f), Color.Transparent) }
    LaunchedEffect(values) {
        if (values == target) return@LaunchedEffect
        from = target
        target = values
        if (from.size == target.size && target.isNotEmpty()) {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(durationMillis = 420, easing = FastOutSlowInEasing))
        } else {
            progress.snapTo(1f)
        }
    }
    Canvas(modifier = modifier) {
        val count = target.size
        if (count == 0) return@Canvas
        val fraction = progress.value.coerceIn(0f, 1f)
        val interpolate = fraction < 1f && from.size == count
        fun sampleAt(index: Int): Float = if (interpolate) {
            val start = from[index].toFloat()
            (start + (target[index] - start) * fraction).coerceAtLeast(0f)
        } else {
            target[index].toFloat().coerceAtLeast(0f)
        }
        var max = 1f
        for (index in 0 until count) {
            val sample = sampleAt(index)
            if (sample > max) max = sample
        }
        val stepX = if (count > 1) size.width / (count - 1) else size.width
        val padY = 2.dp.toPx()
        val usableHeight = size.height - 4.dp.toPx()
        strokePath.reset()
        var firstX = 0f
        var firstY = 0f
        var lastX = 0f
        var lastY = 0f
        for (index in 0 until count) {
            val x = index * stepX
            val y = size.height - (sampleAt(index) / max) * usableHeight - padY
            if (index == 0) {
                strokePath.moveTo(x, y)
                firstX = x
                firstY = y
            } else {
                strokePath.lineTo(x, y)
            }
            lastX = x
            lastY = y
        }
        if (count == 1) {
            strokePath.lineTo(size.width, firstY)
        }
        if (count > 1) {
            fillPath.reset()
            fillPath.addPath(strokePath)
            fillPath.lineTo(lastX, size.height)
            fillPath.lineTo(firstX, size.height)
            fillPath.close()
            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = fillColors,
                    startY = 0f,
                    endY = size.height,
                ),
            )
        }
        drawPath(
            path = strokePath,
            color = color,
            style = Stroke(
                width = 2.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
        if (count > 1) {
            val lastPoint = Offset(lastX, lastY)
            drawCircle(color = color.copy(alpha = 0.25f), radius = 4.dp.toPx(), center = lastPoint)
            drawCircle(color = color, radius = 2.dp.toPx(), center = lastPoint)
        }
    }
}

@Composable
fun AColorDot(color: Color, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val p = appColors()
    Box(
        modifier = modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(if (selected) p.ink else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(if (selected) 3.dp else 0.dp)
            .clip(CircleShape)
            .background(color),
    )
}
