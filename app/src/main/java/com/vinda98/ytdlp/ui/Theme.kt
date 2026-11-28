package com.vinda98.ytdlp.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/* ---------- 语义色:与 design-system/ytdlp-android/MASTER.md 一一对应 ---------- */

@Immutable
data class AppColors(
    val bgGrouped: Color,
    val card: Color,
    val cardBorder: Color,
    val label: Color,
    val labelSecondary: Color,
    val labelTertiary: Color,
    val accent: Color,
    val onAccent: Color,
    val separator: Color,
    val fill: Color,
    val fillSoft: Color,
    val glass: Color,
    val glassBorder: Color,
    val danger: Color,
    val success: Color,
    val tintBg: Color,
    val onGlass: Color,
)

private val LightColors = AppColors(
    bgGrouped = Color(0xFFF2F2F7),
    card = Color(0xFFFFFFFF),
    cardBorder = Color(0x0D000000),
    label = Color(0xFF000000),
    labelSecondary = Color(0x993C3C43),
    labelTertiary = Color(0x473C3C43),
    accent = Color(0xFF007AFF),
    onAccent = Color(0xFFFFFFFF),
    separator = Color(0x1F000000),
    fill = Color(0x29787880),
    fillSoft = Color(0x14787880),
    glass = Color(0xB8FFFFFF),
    glassBorder = Color(0x0F000000),
    danger = Color(0xFFFF3B30),
    success = Color(0xFF34C759),
    tintBg = Color(0x1A007AFF),
    onGlass = Color(0xFF000000),
)

private val DarkColors = AppColors(
    bgGrouped = Color(0xFF050506),
    card = Color(0xFF0A0A0C),
    cardBorder = Color(0x14FFFFFF),
    label = Color(0xFFEDEDEF),
    labelSecondary = Color(0x99EBEBF5),
    labelTertiary = Color(0x4DEBEBF5),
    accent = Color(0xFF0A84FF),
    onAccent = Color(0xFFFFFFFF),
    separator = Color(0x14FFFFFF),
    fill = Color(0x3D787880),
    fillSoft = Color(0x1F787880),
    glass = Color(0x9E0C0C0E),
    glassBorder = Color(0x14FFFFFF),
    danger = Color(0xFFFF453A),
    success = Color(0xFF30D158),
    tintBg = Color(0x240A84FF),
    onGlass = Color(0xFFEDEDEF),
)

private val LightScheme = lightColorScheme(
    primary = LightColors.accent,
    onPrimary = LightColors.onAccent,
    background = LightColors.bgGrouped,
    surface = LightColors.bgGrouped,
    surfaceContainerLowest = LightColors.card,
    onSurface = LightColors.label,
    onSurfaceVariant = LightColors.labelSecondary,
    outline = LightColors.labelTertiary,
    outlineVariant = LightColors.separator,
    error = LightColors.danger,
    surfaceContainerHighest = LightColors.fill,
)

private val DarkScheme = darkColorScheme(
    primary = DarkColors.accent,
    onPrimary = DarkColors.onAccent,
    background = DarkColors.bgGrouped,
    surface = DarkColors.bgGrouped,
    surfaceContainerLowest = DarkColors.card,
    onSurface = DarkColors.label,
    onSurfaceVariant = DarkColors.labelSecondary,
    outline = DarkColors.labelTertiary,
    outlineVariant = DarkColors.separator,
    error = DarkColors.danger,
    surfaceContainerHighest = DarkColors.fill,
)

/** 圆角 token:卡片 16 / Sheet 20 / 缩略图 8,按钮全圆另计。 */
object AppShapes {
    val card = RoundedCornerShape(16.dp)
    val sheet = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    val thumb = RoundedCornerShape(8.dp)
    val tip = RoundedCornerShape(14.dp)
    val badge = RoundedCornerShape(6.dp)
}

/* ---------- 字阶:Large Title 34 / Title 22 / Body 17 / Secondary 15 / Footnote 13 / Caption 12 ---------- */

private val lineHeightStyle = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.None,
)

private fun style(size: Int, weight: FontWeight, line: Double) = TextStyle(
    fontSize = size.sp,
    fontWeight = weight,
    lineHeight = (size * line).sp,
    lineHeightStyle = lineHeightStyle,
)

private val AppTypography = Typography(
    displayLarge = style(34, FontWeight.Bold, 1.15),   // Large Title
    titleLarge = style(22, FontWeight.Bold, 1.15),     // Title
    bodyLarge = style(17, FontWeight.Normal, 1.5),     // Body
    bodyMedium = style(15, FontWeight.SemiBold, 1.4),  // Secondary
    bodySmall = style(13, FontWeight.Normal, 1.45),    // Footnote
    labelSmall = style(12, FontWeight.Medium, 1.3),    // Caption
)

/** 主题入口;mode:0 跟随系统 / 1 浅色 / 2 深色。 */
@Composable
fun AppTheme(mode: Int, content: @Composable () -> Unit) {
    val dark = when (mode) {
        1 -> false
        2 -> true
        else -> isSystemInDarkTheme()
    }
    val colors = if (dark) DarkColors else LightColors
    androidx.compose.runtime.CompositionLocalProvider(LocalAppColors provides colors) {
        MaterialTheme(
            colorScheme = if (dark) DarkScheme else LightScheme,
            typography = AppTypography,
            content = content,
        )
    }
}

val LocalAppColors = androidx.compose.runtime.staticCompositionLocalOf { LightColors }

/** 数字统一 tabular figures,进度/速度/大小不跳动。 */
const val FONT_FEATURE_TNUM = "tnum"
