package com.vinda98.ytdlp.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 按压回弹(scale 0.97 → 1.0,spring),全部可点元素共用。 */
@Composable
fun Modifier.pressable(onClick: (() -> Unit)? = null): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "press-scale",
    )
    return this
        .scale(scale)
        .clickable(interactionSource = source, indication = null) { onClick?.invoke() }
}

/* ---------- 分组卡片 / 行 ---------- */

@Composable
fun GroupCard(content: @Composable ColumnScope.() -> Unit) {
    val c = LocalAppColors.current
    Surface(
        color = c.card,
        shape = AppShapes.card,
        border = BorderStroke(0.5.dp, c.cardBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(content = content)
    }
}

/**
 * Inset Grouped 行:高 ≥44dp,分隔线左缩进 16dp。
 * [showSeparator] 为 false 时用在最后一行。
 */
@Composable
fun GroupRow(
    modifier: Modifier = Modifier,
    minHeight: Dp = 44.dp,
    showSeparator: Boolean = true,
    onClick: (() -> Unit)? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val c = LocalAppColors.current
    val base = Modifier
        .fillMaxWidth()
        .heightIn(min = minHeight)
        .then(if (onClick != null) Modifier.pressable(onClick) else Modifier)
    Row(
        modifier = base.padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
    if (showSeparator) {
        Box(
            Modifier
                .padding(start = 16.dp)
                .fillMaxWidth()
                .height(0.5.dp)
                .background(c.separator),
        )
    }
}

/** 行主文本(15sp SemiBold)。 */
@Composable
fun RowTitle(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier = modifier, style = MaterialTheme.typography.bodyMedium, color = LocalAppColors.current.label)

/** 行辅助文本(13sp,次要色)。 */
@Composable
fun RowSub(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier = modifier, style = MaterialTheme.typography.bodySmall, color = LocalAppColors.current.labelSecondary)

/* ---------- iOS 开关 ---------- */

@Composable
fun IosSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = LocalAppColors.current
    val track by animateFloatAsState(if (checked) 1f else 0f, tween(250), label = "switch")
    val trackColor = if (track < 0.5f) c.fill else c.success
    Box(
        modifier = Modifier
            .size(width = 51.dp, height = 31.dp)
            .clip(CircleShape)
            .background(trackColor)
            .pressable { onChange(!checked) }
            .semantics { contentDescription = if (checked) "已开启" else "已关闭" },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .offset(x = 2.dp + (if (checked) 20.dp else 0.dp))
                .size(27.dp)
                .clip(CircleShape)
                .background(Color.White),
        )
    }
}

/* ---------- 分段控件 ---------- */

@Composable
fun SegmentedControl(
    options: List<String>,
    selected: Int,
    modifier: Modifier = Modifier,
    onSelect: (Int) -> Unit,
) {
    val c = LocalAppColors.current
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(9.dp))
            .background(c.fill)
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEachIndexed { i, label ->
            val active = i == selected
            Box(
                Modifier
                    .weight(1f)
                    .height(30.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(if (active) c.card else Color.Transparent)
                    .pressable { onSelect(i) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.label,
                )
            }
        }
    }
}

/* ---------- 徽章 / chips ---------- */

@Composable
fun SiteBadge(text: String) {
    val c = LocalAppColors.current
    Text(
        text,
        fontSize = 10.sp, fontWeight = FontWeight.Bold,
        color = c.accent,
        modifier = Modifier
            .clip(AppShapes.badge)
            .background(c.tintBg)
            .padding(horizontal = 7.dp, vertical = 2.dp),
    )
}

@Composable
fun Chip(text: String, selected: Boolean = false, onClick: (() -> Unit)? = null) {
    val c = LocalAppColors.current
    Text(
        text,
        fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        color = if (selected) c.accent else c.label,
        modifier = Modifier
            .clip(CircleShape)
            .background(when {
                selected -> c.tintBg
                else -> c.card
            })
            .border(0.5.dp, if (selected) Color.Transparent else c.separator, CircleShape)
            .padding(horizontal = 15.dp, vertical = 7.dp)
            .let { if (onClick != null) it.pressable(onClick) else it },
    )
}

/* ---------- 进度条(4dp 细圆角条) ---------- */

@Composable
fun ThinProgress(progress: Float, done: Boolean = false) {
    val c = LocalAppColors.current
    Box(
        Modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(c.fill),
    ) {
        Box(
            Modifier
                .fillMaxWidth(progress.coerceIn(0.02f, 1f))
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(if (done) c.success else c.accent),
        )
    }
}

/* ---------- 圆形操作按钮 ---------- */

enum class IconActionStyle { Plain, Primary, Success, Danger }

@Composable
fun IconActionCircle(
    icon: ImageVector,
    desc: String,
    style: IconActionStyle = IconActionStyle.Plain,
    size: Dp = 34.dp,
    iconSize: Dp = 17.dp,
    onClick: () -> Unit = {},
) {
    val c = LocalAppColors.current
    val (bg, fg) = when (style) {
        IconActionStyle.Plain -> c.fill to c.label
        IconActionStyle.Primary -> c.accent to c.onAccent
        IconActionStyle.Success -> c.success to Color.White
        IconActionStyle.Danger -> c.fill to c.danger
    }
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(bg)
            .pressable(onClick)
            .semantics { contentDescription = desc },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = fg, modifier = Modifier.size(iconSize))
    }
}

/* ---------- 缩略图占位(四色渐变 + 播放/音符) ---------- */

private val ThumbGradients = listOf(
    listOf(Color(0xFF0A84FF), Color(0xFF5E5CE6)),
    listOf(Color(0xFF34C759), Color(0xFF0A84FF)),
    listOf(Color(0xFFFF9F0A), Color(0xFFFF375F)),
    listOf(Color(0xFFBF5AF2), Color(0xFF5E5CE6)),
)

@Composable
fun ThumbPlaceholder(index: Int, modifier: Modifier = Modifier, audio: Boolean = false) {
    val g = ThumbGradients[index % ThumbGradients.size]
    Box(
        modifier
            .clip(AppShapes.thumb)
            .background(Brush.linearGradient(g)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (audio) AppIcons.Music else AppIcons.Play,
            null,
            tint = Color.White.copy(alpha = 0.95f),
            modifier = Modifier.size(20.dp),
        )
    }
}
