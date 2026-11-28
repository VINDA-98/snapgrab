package com.vinda98.ytdlp.ui

import android.content.Intent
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.vinda98.ytdlp.AppStore
import com.vinda98.ytdlp.LibraryItem
import com.vinda98.ytdlp.Settings
import com.vinda98.ytdlp.TaskItem
import com.vinda98.ytdlp.TaskStatus

/* ==================== ② 任务 ==================== */

@Composable
fun TasksScreen(tasks: List<TaskItem>, onPause: (String) -> Unit, onResume: (String) -> Unit, onRemove: (String) -> Unit) {
    val active = tasks.filter { it.status in setOf(TaskStatus.Queued, TaskStatus.Connecting, TaskStatus.Downloading, TaskStatus.Merging, TaskStatus.Paused) }
    val finished = tasks.filter { it.status in setOf(TaskStatus.Done, TaskStatus.Cancelled, TaskStatus.Error) }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        LargeTitleRow("任务")
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
        ) {
            if (active.isNotEmpty()) {
                SectionHeader("进行中 · ${active.size}")
                GroupCard {
                    active.forEachIndexed { i, t ->
                        GroupRow(showSeparator = i < active.size - 1) {
                            Box(Modifier.width(96.dp)) { ThumbPlaceholder(t.id.hashCode().mod(4), Modifier.fillMaxSize(), audio = t.audioOnly) }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    t.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                                    color = LocalAppColors.current.label,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 19.sp,
                                )
                                when (t.status) {
                                    TaskStatus.Queued -> RowSub("排队中…", Modifier.padding(top = 4.dp))
                                    TaskStatus.Connecting -> RowSub("连接中…", Modifier.padding(top = 4.dp))
                                    TaskStatus.Merging -> RowSub("合并音视频…", Modifier.padding(top = 4.dp))
                                    TaskStatus.Paused -> RowSub("已暂停,可继续", Modifier.padding(top = 4.dp))
                                    else -> {
                                        Box(Modifier.padding(top = 6.dp)) { ThinProgress(t.progress) }
                                        RowSub(
                                            buildString {
                                                append("${(t.progress * 100).toInt()}%")
                                                if (t.speed.isNotBlank()) append(" · ${t.speed}")
                                                if (t.eta.isNotBlank()) append(" · 剩余 ${t.eta}")
                                            },
                                            Modifier.padding(top = 5.dp),
                                        )
                                    }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (t.status == TaskStatus.Paused) {
                                    IconActionCircle(AppIcons.Play, "继续") { onResume(t.id) }
                                } else {
                                    IconActionCircle(AppIcons.Pause, "暂停") { onPause(t.id) }
                                }
                                IconActionCircle(AppIcons.X, "取消", IconActionStyle.Danger) { onRemove(t.id) }
                            }
                        }
                    }
                }
            }

            if (finished.isNotEmpty()) {
                SectionHeader("已完成", Modifier.padding(top = 16.dp))
                GroupCard {
                    finished.forEachIndexed { i, t ->
                        GroupRow(showSeparator = i < finished.size - 1) {
                            when (t.status) {
                                TaskStatus.Done -> IconActionCircle(AppIcons.Check, "完成", IconActionStyle.Success)
                                else -> IconActionCircle(AppIcons.X, "失败", IconActionStyle.Danger)
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    t.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                                    color = LocalAppColors.current.label,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 19.sp,
                                )
                                val meta = when (t.status) {
                                    TaskStatus.Done -> buildString {
                                        append(if (t.audioOnly) "M4A" else t.qualityLabel)
                                        if (t.sizeBytes > 0) append(" · ${humanSize(t.sizeBytes)}")
                                        if (t.error.isNotBlank()) append(" · ${t.error}")
                                    }
                                    TaskStatus.Error -> t.error.ifBlank { "下载失败" }
                                    else -> "已取消"
                                }
                                RowSub(meta, Modifier.padding(top = 3.dp))
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (t.status == TaskStatus.Done && t.filePath.isNotBlank()) {
                                    ShareButton(t)
                                }
                                IconActionCircle(AppIcons.Trash, "删除", IconActionStyle.Danger) { onRemove(t.id) }
                            }
                        }
                    }
                }
            }

            if (tasks.isEmpty()) {
                Text(
                    "还没有任务。回「下载」页粘贴一个链接试试。",
                    fontSize = 13.sp, color = LocalAppColors.current.labelTertiary,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 10.dp),
                )
            }
            Spacer(Modifier.height(104.dp))
        }
    }
}

@Composable
private fun ShareButton(t: TaskItem) {
    val ctx = LocalContext.current
    IconActionCircle(AppIcons.Share, "分享") {
        runCatching {
            val file = java.io.File(t.filePath)
            val uri = FileProvider.getUriForFile(ctx, "com.vinda98.ytdlp.files", file)
            val mime = if (t.audioOnly || t.filePath.endsWith(".srt")) "audio/*" else "video/*"
            val send = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ctx.startActivity(Intent.createChooser(send, "分享「${t.title.take(20)}」"))
        }
    }
}

/* ==================== ③ 媒体库 ==================== */

@Composable
fun LibraryScreen(
    library: List<LibraryItem>,
    onDelete: (String) -> Unit,
) {
    var tab by remember { mutableStateOf(0) }
    val videos = library.filter { it.isVideo }
    val audios = library.filterNot { it.isVideo }
    val shown = if (tab == 0) videos else audios
    val c = LocalAppColors.current

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        LargeTitleRow("媒体库")
        Column(Modifier.padding(horizontal = 16.dp)) {
            SegmentedControl(
                listOf("视频 ${videos.size}", "音频 ${audios.size}"), tab,
            ) { tab = it }
        }
        if (shown.isEmpty()) {
            Text(
                "下载完成的文件会出现在这里",
                fontSize = 13.sp, color = c.labelTertiary,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
            )
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp, 12.dp, 16.dp, 104.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(shown, key = { it.path }) { item ->
                MediaCard(item, onDelete)
            }
        }
    }
}

@Composable
private fun MediaCard(item: LibraryItem, onDelete: (String) -> Unit) {
    val c = LocalAppColors.current
    val ctx = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    Column(
        Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(c.card)
            .border(0.5.dp, c.cardBorder, RoundedCornerShape(14.dp))
            .pressable {
                runCatching {
                    val uri = FileProvider.getUriForFile(ctx, "com.vinda98.ytdlp.files", java.io.File(item.path))
                    ctx.startActivity(
                        Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(uri, if (item.isVideo) "video/*" else "audio/*")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        },
                    )
                }
            },
    ) {
        Box(Modifier.aspectRatio(16f / 9f)) {
            ThumbPlaceholder(item.path.hashCode().mod(4), Modifier.fillMaxSize(), audio = !item.isVideo)
            Box(Modifier.align(Alignment.TopEnd).padding(6.dp)) {
                IconActionCircle(AppIcons.More, "更多", size = 26.dp, iconSize = 15.dp) { menu = true }
            }
        }
        Column(Modifier.padding(9.dp, 9.dp, 11.dp, 12.dp)) {
            Text(
                item.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = c.label,
                maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 17.sp,
            )
            Text(
                buildString {
                    append(if (item.isVideo) "MP4" else "M4A")
                    if (item.qualityLabel.isNotBlank()) append(" · ${item.qualityLabel.removePrefix("(推荐)")}")
                    if (item.sizeBytes > 0) append(" · ${humanSize(item.sizeBytes)}")
                },
                fontSize = 11.sp, color = c.labelSecondary, modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
    if (menu) {
        AlertDialog(
            onDismissRequest = { menu = false },
            title = { Text(item.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                SelectionContainer { Text("文件保存在应用目录,删除后不可恢复。", fontSize = 14.sp) }
            },
            confirmButton = {
                TextButton(onClick = { menu = false; onDelete(item.path) }) { Text("删除", color = LocalAppColors.current.danger) }
            },
            dismissButton = {
                TextButton(onClick = { menu = false }) { Text("取消") }
            },
        )
    }
}

/* ==================== ④ 设置 ==================== */

@Composable
fun SettingsScreen(
    settings: Settings,
    ytdlpVersion: String,
    downloadDir: String,
    onChange: (Settings.() -> Settings) -> Unit,
) {
    var themeDialog by remember { mutableStateOf(false) }
    var qualityDialog by remember { mutableStateOf(false) }
    var concurrentDialog by remember { mutableStateOf(false) }
    var proxyDialog by remember { mutableStateOf(false) }
    var licenseDialog by remember { mutableStateOf(false) }
    val c = LocalAppColors.current

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        LargeTitleRow("设置")
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            SectionHeader("外观", Modifier.padding(top = 8.dp))
            GroupCard {
                GroupRow(showSeparator = false, onClick = { themeDialog = true }) {
                    RowTitle("主题", Modifier.weight(1f))
                    Text(
                        when (settings.themeMode) {
                            1 -> "浅色"; 2 -> "深色"; else -> "跟随系统"
                        },
                        fontSize = 13.sp, color = c.labelSecondary,
                    )
                    Icon(AppIcons.Chevron, null, tint = c.labelTertiary, modifier = Modifier.size(16.dp))
                }
            }

            SectionHeader("下载", Modifier.padding(top = 16.dp))
            GroupCard {
                GroupRow(showSeparator = true, onClick = { qualityDialog = true }) {
                    RowTitle("默认清晰度", Modifier.weight(1f))
                    Text(qualityName(settings.defaultQualityId), fontSize = 13.sp, color = c.labelSecondary)
                    Icon(AppIcons.Chevron, null, tint = c.labelTertiary, modifier = Modifier.size(16.dp))
                }
                GroupRow(showSeparator = true) {
                    RowTitle("下载目录", Modifier.weight(1f))
                    Text("应用专属目录", fontSize = 13.sp, color = c.labelSecondary)
                }
                GroupRow(showSeparator = false, onClick = { concurrentDialog = true }) {
                    RowTitle("同时下载数", Modifier.weight(1f))
                    Text("${settings.concurrent}", fontSize = 13.sp, color = c.labelSecondary)
                    Icon(AppIcons.Chevron, null, tint = c.labelTertiary, modifier = Modifier.size(16.dp))
                }
            }

            SectionHeader("网络", Modifier.padding(top = 16.dp))
            GroupCard {
                GroupRow(showSeparator = settings.proxyOn) {
                    RowTitle("启用代理", Modifier.weight(1f))
                    IosSwitch(settings.proxyOn) { onChange { copy(proxyOn = it) } }
                }
                if (settings.proxyOn) {
                    GroupRow(showSeparator = false, onClick = { proxyDialog = true }) {
                        RowTitle("代理服务器", Modifier.weight(1f))
                        Text(settings.proxyUrl, fontSize = 13.sp, color = c.labelSecondary)
                        Icon(AppIcons.Chevron, null, tint = c.labelTertiary, modifier = Modifier.size(16.dp))
                    }
                }
            }

            SectionHeader("关于", Modifier.padding(top = 16.dp))
            GroupCard {
                GroupRow(showSeparator = true) {
                    RowTitle("yt-dlp 版本", Modifier.weight(1f))
                    Text(ytdlpVersion, fontSize = 13.sp, color = c.labelSecondary)
                }
                GroupRow(showSeparator = true, onClick = { licenseDialog = true }) {
                    RowTitle("开源许可", Modifier.weight(1f))
                    Icon(AppIcons.Chevron, null, tint = c.labelTertiary, modifier = Modifier.size(16.dp))
                }
                GroupRow(showSeparator = false) {
                    RowTitle("版本", Modifier.weight(1f))
                    Text("0.2.6", fontSize = 13.sp, color = c.labelSecondary)
                }
            }
            Spacer(Modifier.height(104.dp))
        }
    }

    if (themeDialog) {
        PickDialog(
            title = "主题",
            options = listOf("跟随系统" to 0, "浅色" to 1, "深色" to 2),
            selected = settings.themeMode,
            onSelect = { onChange { copy(themeMode = it) }; themeDialog = false },
            onDismiss = { themeDialog = false },
        )
    }
    if (qualityDialog) {
        val opts = listOf(
            "跟随每次选择" to "best", "2160p 4K" to "v2160", "1080p" to "v1080",
            "720p" to "v720", "480p" to "v480",
        )
        PickDialog(
            title = "默认清晰度",
            options = opts,
            selected = opts.firstOrNull { it.second == settings.defaultQualityId }?.second ?: "best",
            onSelect = { id -> onChange { copy(defaultQualityId = id) }; qualityDialog = false },
            onDismiss = { qualityDialog = false },
        )
    }
    if (concurrentDialog) {
        PickDialog(
            title = "同时下载数",
            options = listOf("1" to 1, "2" to 2, "3" to 3),
            selected = settings.concurrent,
            onSelect = { onChange { copy(concurrent = it) }; concurrentDialog = false },
            onDismiss = { concurrentDialog = false },
        )
    }
    if (proxyDialog) {
        TextDialog(
            title = "代理服务器",
            initial = settings.proxyUrl,
            hint = "格式 IP:端口,如 127.0.0.1:7890",
            onConfirm = { onChange { copy(proxyUrl = it) }; proxyDialog = false },
            onDismiss = { proxyDialog = false },
        )
    }
    if (licenseDialog) {
        AlertDialog(
            onDismissRequest = { licenseDialog = false },
            title = { Text("开源许可") },
            text = {
                Text(
                    "yt-dlp(Unlicense)· FFmpeg(LGPL-2.1)· Coil(Apache-2.0)· Chaquopy(Apache-2.0)· Jetpack Compose(Apache-2.0)",
                    fontSize = 14.sp, lineHeight = 21.sp,
                )
            },
            confirmButton = { TextButton(onClick = { licenseDialog = false }) { Text("好") } },
        )
    }
}

private fun qualityName(id: String): String = when (id) {
    "best" -> "跟随每次选择"
    "v2160" -> "2160p 4K"
    "v1080" -> "1080p"
    "v720" -> "720p"
    "v480" -> "480p"
    else -> "跟随每次选择"
}

@Composable
private fun <T> PickDialog(
    title: String,
    options: List<Pair<String, T>>,
    selected: T,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = LocalAppColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEach { (label, value) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .pressable { onSelect(value) }
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Radio(selected == value)
                        Text(label, fontSize = 16.sp, color = c.label)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {},
    )
}

@Composable
private fun TextDialog(
    title: String,
    initial: String,
    hint: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    val c = LocalAppColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                androidx.compose.material3.OutlinedTextField(
                    value = text, onValueChange = { text = it }, singleLine = true,
                    placeholder = { Text(hint, fontSize = 14.sp) },
                )
                Text(hint, fontSize = 12.sp, color = c.labelSecondary, modifier = Modifier.padding(top = 6.dp))
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(text.trim()) }) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
