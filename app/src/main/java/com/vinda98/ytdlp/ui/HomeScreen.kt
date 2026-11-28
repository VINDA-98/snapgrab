package com.vinda98.ytdlp.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.vinda98.ytdlp.ParsedInfo
import com.vinda98.ytdlp.QualityOption

/** 支持的站点 chips —— 抖音走内置浏览器通道,其余走 yt-dlp。 */
val SUPPORTED_SITES = listOf("抖音", "B站", "YouTube", "小红书", "X")

/* ==================== ① 首页 · 下载 ==================== */

@Composable
fun HomeScreen(
    recents: List<com.vinda98.ytdlp.RecentItem>,
    clipboardUrl: String?,
    parsing: Boolean,
    parseError: String?,
    onPaste: () -> Unit,
    onParseRecent: (String) -> Unit,
    onDismissClipboard: () -> Unit,
) {
    val c = LocalAppColors.current
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        LargeTitleRow("下载") {
            IconActionCircle(AppIcons.Plus, "新建下载", IconActionStyle.Plain, size = 36.dp, iconSize = 19.dp) { onPaste() }
        }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 104.dp),
        ) {
            // 粘贴输入条
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(CircleShape)
                    .background(c.card)
                    .border(0.5.dp, c.separator, CircleShape)
                    .pressable(onPaste)
                    .padding(horizontal = 18.dp, vertical = 13.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(AppIcons.Link, null, tint = c.labelTertiary, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        if (parsing) "正在解析…" else "粘贴视频链接,自动识别…",
                        fontSize = 15.sp, fontWeight = FontWeight.Medium,
                        color = if (parsing) c.accent else c.labelTertiary,
                    )
                }
            }

            // 站点 chips
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SUPPORTED_SITES.forEach { Chip(it) { onPaste() } }
            }

            // 剪贴板识别 tip 卡
            if (clipboardUrl != null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 14.dp)
                        .clip(AppShapes.tip)
                        .background(c.tintBg)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(11.dp),
                ) {
                    Icon(AppIcons.Link, null, tint = c.accent, modifier = Modifier.size(20.dp))
                    Column(Modifier.weight(1f)) {
                        Text("检测到剪贴板链接", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = c.label)
                        Text(
                            clipboardUrl, fontSize = 13.sp, color = c.labelSecondary,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        "解析",
                        fontSize = 14.sp, fontWeight = FontWeight.Bold, color = c.accent,
                        modifier = Modifier
                            .clip(RoundedShapesPill)
                            .pressable { onPaste() }
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                    )
                }
            }

            // 解析失败提示
            if (parseError != null) {
                Text(
                    parseError,
                    fontSize = 13.sp, color = c.danger,
                    modifier = Modifier.padding(top = 14.dp, start = 4.dp),
                )
            }

            if (recents.isNotEmpty()) {
                SectionHeader("最近解析", Modifier.padding(top = 20.dp))
                GroupCard {
                    recents.take(6).forEachIndexed { i, item ->
                        GroupRow(showSeparator = i < minOf(recents.size, 6) - 1, onClick = { onParseRecent(item.url) }) {
                            RecentThumb(item.thumbnail, item.site)
                            Column(Modifier.weight(1f)) {
                                Text(
                                    item.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                                    color = c.label, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 19.sp,
                                )
                                Row(
                                    Modifier.padding(top = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    SiteBadge(item.site)
                                    if (item.uploader.isNotBlank()) {
                                        Text(item.uploader, fontSize = 12.sp, color = c.labelSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                            IconActionCircle(AppIcons.Download, "下载", IconActionStyle.Primary) { onParseRecent(item.url) }
                        }
                    }
                }
            } else {
                SectionHeader("最近解析", Modifier.padding(top = 20.dp))
                Text(
                    "解析过的视频会出现在这里",
                    fontSize = 13.sp, color = c.labelTertiary,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                )
            }
        }
    }
}

val RoundedShapesPill = CircleShape

@Composable
private fun RecentThumb(url: String, site: String) {
    val c = LocalAppColors.current
    val index = remember(url) { url.hashCode().mod(4) }
    if (url.isNotBlank()) {
        AsyncImage(
            model = url, contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .width(96.dp)
                .aspectRatio(16f / 9f)
                .clip(AppShapes.thumb)
                .background(c.fill),
        )
    } else {
        Box(
            Modifier
                .width(96.dp)
                .aspectRatio(16f / 9f),
        ) { ThumbPlaceholder(index, Modifier.fillMaxSize()) }
    }
}

/* ==================== ⑤ 格式选择 Sheet ==================== */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FormatSheet(
    info: ParsedInfo,
    defaultQualityId: String,
    onDismiss: () -> Unit,
    onDownload: (qualityId: String, qualityLabel: String, audioOnly: Boolean, subLang: String) -> Unit,
) {
    val c = LocalAppColors.current
    var mode by remember(info) { mutableStateOf(0) } // 0 视频 / 1 纯音频 / 2 字幕
    var qualityId by remember(info) {
        mutableStateOf(
            info.qualities.firstOrNull { it.id == defaultQualityId }?.id
                ?: info.qualities.firstOrNull()?.id ?: "",
        )
    }
    var subLang by remember(info) { mutableStateOf<String?>(null) }
    var subOnly by remember(info) { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = c.bgGrouped,
        shape = AppShapes.sheet,
        dragHandle = {
            Box(
                Modifier
                    .padding(top = 8.dp, bottom = 12.dp)
                    .size(width = 36.dp, height = 5.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(c.labelTertiary),
            )
        },
    ) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            // 预览
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                RecentThumb(info.thumbnail, info.site)
                RecentThumb(info.thumbnail, info.site) // 120x68 变体见下
                Column(Modifier.weight(1f)) {
                    Text(
                        info.title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = c.label,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 19.sp,
                    )
                    Text(
                        buildString {
                            append(info.site)
                            if (info.uploader.isNotBlank()) append(" · ${info.uploader}")
                            if (info.duration > 0) append(" · ${formatDuration(info.duration)}")
                        },
                        fontSize = 12.sp, color = c.labelSecondary, modifier = Modifier.padding(top = 3.dp),
                    )
                }
                IconActionCircle(AppIcons.X, "关闭", size = 34.dp, iconSize = 16.dp) { onDismiss() }
            }

            Spacer(Modifier.height(14.dp))

            if (info.type == "images") {
                ImageAlbumPanel(info) { onDownload("images", "图片 ${info.images.size} 张", false, "") }
                Spacer(Modifier.height(30.dp))
                return@ModalBottomSheet
            }

            SegmentedControl(listOf("视频", "纯音频", "字幕"), mode) { mode = it }
            Spacer(Modifier.height(4.dp))

            when (mode) {
                0 -> {
                    SectionHeader("清晰度", Modifier.padding(top = 12.dp))
                    GroupCard {
                        info.qualities.forEachIndexed { i, q ->
                            GroupRow(showSeparator = i < info.qualities.size - 1, onClick = { qualityId = q.id }) {
                                Radio(selected = qualityId == q.id)
                                Text(q.label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.label, modifier = Modifier.weight(1f))
                                if (q.sizeBytes > 0) {
                                    Text(
                                        humanSize(q.sizeBytes), fontSize = 13.sp, color = c.labelSecondary,
                                        style = LocalTnum,
                                    )
                                }
                            }
                        }
                    }
                    if (info.subLangs.isNotEmpty()) {
                        SectionHeader("字幕", Modifier.padding(top = 12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Chip("不下载", subLang == null) { subLang = null }
                            info.subLangs.take(3).forEach { lang ->
                                Chip(subLangLabel(lang), subLang == lang) { subLang = lang }
                            }
                        }
                    }
                    SheetCta("下载 · " + selectedSize(info, qualityId)) {
                        val q = info.qualities.firstOrNull { it.id == qualityId }
                        onDownload(q?.id ?: "best", q?.label ?: "最佳", false, subLang ?: "")
                    }
                }
                1 -> {
                    Text(
                        "提取音轨,保存为 M4A(最高音质)",
                        fontSize = 13.sp, color = c.labelSecondary,
                        modifier = Modifier.padding(top = 12.dp, start = 4.dp),
                    )
                    SheetCta("下载音频") {
                        onDownload("audio", "音频 M4A", true, "")
                    }
                }
                2 -> {
                    if (info.subLangs.isEmpty()) {
                        Text(
                            "这个视频没有可下载的字幕",
                            fontSize = 13.sp, color = c.labelSecondary,
                            modifier = Modifier.padding(top = 12.dp, start = 4.dp),
                        )
                    } else {
                        SectionHeader("选择语言", Modifier.padding(top = 12.dp))
                        GroupCard {
                            info.subLangs.forEachIndexed { i, lang ->
                                GroupRow(showSeparator = i < info.subLangs.size - 1, onClick = { subOnly = lang }) {
                                    Radio(selected = subOnly == lang)
                                    Text(subLangLabel(lang), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.label, modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                    SheetCta(
                        "下载字幕",
                        enabled = subOnly != null,
                    ) {
                        onDownload("subs", "字幕 ${subOnly ?: ""}", false, subOnly ?: "")
                    }
                }
            }
            Spacer(Modifier.height(30.dp))
        }
    }
}

/* ==================== 图集面板(抖音/小红书图文作品) ==================== */

@Composable
private fun ImageAlbumPanel(info: ParsedInfo, onSaveAll: () -> Unit) {
    val c = LocalAppColors.current
    val hasLive = info.images.any { it.live }
    Text(
        buildString {
            append("共 ${info.images.size} 张图片,无水印保存到系统相册")
            if (hasLive) append(";实况图片会保存静态画面")
        },
        fontSize = 13.sp, color = c.labelSecondary,
        modifier = Modifier.padding(top = 4.dp, start = 4.dp),
    )
    Spacer(Modifier.height(12.dp))
    // 前 9 张缩略图,3 列
    val thumbs = info.images.take(9)
    val rows = thumbs.chunked(3)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { img ->
                    AsyncImage(
                        model = img.url, contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(1f)
                            .clip(AppShapes.thumb)
                            .background(c.fill),
                    )
                }
                repeat(3 - row.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
    if (info.images.size > 9) {
        Text(
            "…等 ${info.images.size} 张",
            fontSize = 12.sp, color = c.labelTertiary,
            modifier = Modifier.padding(top = 8.dp, start = 4.dp),
        )
    }
    SheetCta("保存全部 · ${info.images.size} 张") { onSaveAll() }
}

@Composable
fun Radio(selected: Boolean) {    val c = LocalAppColors.current
    Box(
        Modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(Color.Transparent)
            .border(2.dp, if (selected) c.accent else c.labelTertiary, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Box(
                Modifier
                    .size(11.dp)
                    .clip(CircleShape)
                    .background(c.accent),
            )
        }
    }
}

@Composable
private fun SheetCta(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    val c = LocalAppColors.current
    Box(
        Modifier
            .fillMaxWidth()
            .padding(top = 16.dp)
            .height(50.dp)
            .clip(CircleShape)
            .background(if (enabled) c.accent else c.fill)
            .pressable { if (enabled) onClick() }
            .semantics { contentDescription = text },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text, fontSize = 17.sp, fontWeight = FontWeight.Bold,
            color = if (enabled) c.onAccent else c.labelSecondary,
        )
    }
}

/* ==================== 公共小件 ==================== */

@Composable
fun LargeTitleRow(title: String, actions: @Composable () -> Unit = {}) {
    val c = LocalAppColors.current
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(56.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            title,
            fontSize = 34.sp, fontWeight = FontWeight.Bold, color = c.label,
            letterSpacing = (-0.6).sp,
            modifier = Modifier.padding(vertical = 4.dp),
        )
        actions()
    }
}

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    val c = LocalAppColors.current
    Text(
        text, modifier = modifier.padding(horizontal = 4.dp),
        fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = c.labelSecondary,
    )
}

val LocalTnum = androidx.compose.ui.text.TextStyle(
    fontFeatureSettings = FONT_FEATURE_TNUM,
    fontSize = 13.sp,
)

fun formatDuration(sec: Int): String {
    val s = sec.coerceAtLeast(0)
    val h = s / 3600
    val m = s % 3600 / 60
    val ss = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, ss) else "%02d:%02d".format(m, ss)
}

fun humanSize(bytes: Long): String = when {
    bytes >= 1L shl 30 -> "%.1f GB".format(bytes.toDouble() / (1L shl 30))
    bytes >= 1L shl 20 -> "%.1f MB".format(bytes.toDouble() / (1L shl 20))
    bytes >= 1L shl 10 -> "%.0f KB".format(bytes.toDouble() / (1L shl 10))
    bytes > 0 -> "$bytes B"
    else -> ""
}

fun subLangLabel(lang: String): String = when {
    lang.startsWith("zh") -> if (lang.contains("Hant")) "中文繁体" else "中文"
    lang.startsWith("en") -> "English"
    lang.startsWith("ja") -> "日本語"
    lang.startsWith("ko") -> "한국어"
    else -> lang
}

private fun selectedSize(info: ParsedInfo, qualityId: String): String {
    val q: QualityOption? = info.qualities.firstOrNull { it.id == qualityId }
    return if (q != null && q.sizeBytes > 0) humanSize(q.sizeBytes) else "自动"
}
