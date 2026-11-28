package com.vinda98.ytdlp

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.core.view.WindowCompat
import com.vinda98.ytdlp.ui.AppIcons
import com.vinda98.ytdlp.ui.AppTheme
import com.vinda98.ytdlp.ui.FormatSheet
import com.vinda98.ytdlp.ui.HomeScreen
import com.vinda98.ytdlp.ui.LibraryScreen
import com.vinda98.ytdlp.ui.LocalAppColors
import com.vinda98.ytdlp.ui.SettingsScreen
import com.vinda98.ytdlp.ui.TasksScreen
import com.vinda98.ytdlp.ui.pressable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.regex.Pattern

class MainActivity : ComponentActivity() {

    private val store: AppStore by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installCrashLoggerOn(this)
        // 内容画到系统条后面,状态栏/手势条由各屏自行避让(设计稿口径)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        // ffmpeg 的安装放在 AppStore 初始化(IO 线程,带保护),不阻塞开屏
        setContent {
            val settings by store.settings.collectAsWindowState()
            AppTheme(mode = settings.themeMode) {
                val dark = when (settings.themeMode) {
                    1 -> false
                    2 -> true
                    else -> isSystemInDarkTheme()
                }
                // 跟随应用内主题切换系统条图标深浅
                val window = (LocalContext.current as? Activity)?.window
                if (window != null) {
                    SideEffect {
                        WindowCompat.getInsetsController(window, window.decorView).apply {
                            isAppearanceLightStatusBars = !dark
                            isAppearanceLightNavigationBars = !dark
                        }
                    }
                }
                AppRoot(store)
            }
        }
    }
}

/**
 * 崩溃栈写入应用外部专属目录(Android/data/com.vinda98.ytdlp/files/crash.log),
 * 用户用文件管理器就能拿到,便于远程定位。
 */
private fun installCrashLoggerOn(activity: androidx.activity.ComponentActivity) {
    val prev = Thread.getDefaultUncaughtExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler { t, e ->
        runCatching {
            val dir = activity.getExternalFilesDir(null) ?: activity.filesDir
            java.io.File(dir, "crash.log").appendText(
                "\n==== ${System.currentTimeMillis()} thread=${t.name}\n" +
                    android.util.Log.getStackTraceString(e),
            )
        }
        prev?.uncaughtException(t, e)
    }
}

@Composable
private fun <T> StateFlow<T>.collectAsWindowState(): androidx.compose.runtime.State<T> = collectAsState()

/** 剪贴板里的候选链接(与 bridge.py 的清洗口径一致,仅用于识别,最终仍由 Python 清洗)。 */
private val CLIP_URL: Pattern = Pattern.compile(
    "(?:https?://)?(?:v\\.douyin\\.com|xhslink\\.com|xhslink\\.cn|v\\.kuaishou\\.com)/[\\w-]+|(?:https?://)[^\\s，。,、】\\]」』\"'）)+]+",
    Pattern.CASE_INSENSITIVE,
)

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun AppRoot(store: AppStore) {
    val c = LocalAppColors.current
    val tasks by store.tasks.collectAsWindowState()
    val recents by store.recents.collectAsWindowState()
    val library by store.library.collectAsWindowState()
    val settings by store.settings.collectAsWindowState()
    val scope = rememberCoroutineScope()

    var tab by remember { mutableStateOf(0) }
    var parsing by remember { mutableStateOf(false) }
    var parseError by remember { mutableStateOf<String?>(null) }
    var sheetInfo by remember { mutableStateOf<ParsedInfo?>(null) }
    var clipboardUrl by remember { mutableStateOf<String?>(null) }
    var lastHandledClip by remember { mutableStateOf<String?>(null) }
    var douyinReqId by remember { mutableStateOf(0) }
    var douyinVideoId by remember { mutableStateOf("") }
    var douyinRawUrl by remember { mutableStateOf<String?>(null) }
    val clipboard = LocalClipboardManager.current

    // 剪贴板自动识别:前台轮询,识别到新链接弹 tip 卡(设计稿①)
    LaunchedEffect(tab) {
        if (tab != 0) return@LaunchedEffect
        while (isActive) {
            delay(1200)
            val text = clipboard.getText()?.text ?: continue
            val m = CLIP_URL.matcher(text)
            val candidate = if (m.find()) m.group() else continue
            if (candidate != lastHandledClip && candidate != clipboardUrl) {
                clipboardUrl = candidate
            }
        }
    }

    fun doParse(rawUrl: String) {
        if (parsing) return
        if (rawUrl.contains("xiaohongshu.com") || rawUrl.contains("xhslink.com") || rawUrl.contains("xhslink.cn")) {
            // 小红书:图集走专用通道,视频交回 yt-dlp
            scope.launch {
                parsing = true
                parseError = null
                try {
                    val info = store.xhsNoteParse(rawUrl)
                    if (info.type == "images") {
                        sheetInfo = info
                        lastHandledClip = rawUrl
                        clipboardUrl = null
                    } else {
                        try {
                            val vinfo = store.parse(rawUrl)
                            sheetInfo = vinfo
                            lastHandledClip = rawUrl
                            clipboardUrl = null
                        } catch (e: ParseError) {
                            parseError = e.message
                        }
                    }
                } catch (e: ParseError) {
                    try {
                        val vinfo = store.parse(rawUrl)
                        sheetInfo = vinfo
                        lastHandledClip = rawUrl
                        clipboardUrl = null
                    } catch (e2: ParseError) {
                        parseError = e.message.takeIf { it != "小红书解析失败" } ?: e2.message
                    }
                } finally {
                    parsing = false
                }
            }
            return
        }
        if (Douyin.isDouyinUrl(rawUrl)) {
            scope.launch {
                parsing = true
                parseError = null
                val id = Douyin.resolveVideoId(rawUrl)
                if (id == null) {
                    parseError = "没有找到抖音视频,确认分享的是作品链接"
                    parsing = false
                    return@launch
                }
                // 快速路径:身份 cookie 已铸造 → 纯接口秒解析,不弹面板
                val cookie = android.webkit.CookieManager.getInstance().getCookie("https://www.douyin.com")
                if (!cookie.isNullOrBlank() && cookie.contains("UIFID")) {
                    try {
                        val info = store.douyinApiParse("https://www.douyin.com/video/$id", cookie)
                        sheetInfo = info
                        lastHandledClip = rawUrl
                        clipboardUrl = null
                        parsing = false
                        return@launch
                } catch (e: ParseError) {
                    if (e.message != "__need_bootstrap__") {
                        // 接口通道失败:图集作品先试匿名分享页兜底
                        try {
                            val note = store.douyinShareNoteParse(id)
                            if (note.type == "images") {
                                sheetInfo = note
                                lastHandledClip = rawUrl
                                clipboardUrl = null
                                parsing = false
                                return@launch
                            }
                        } catch (_: ParseError) {
                        }
                        parseError = e.message
                        parsing = false
                        return@launch
                    }
                }
                }
                // 慢路径:面板引导(铸造身份 + 页面拦截兜底)
                douyinRawUrl = rawUrl
                douyinVideoId = id
                douyinReqId += 1
            }
            return
        }
        scope.launch {
            parsing = true
            parseError = null
            try {
                val info = store.parse(rawUrl)
                sheetInfo = info
                lastHandledClip = rawUrl
                clipboardUrl = null
            } catch (e: ParseError) {
                parseError = e.message
            } finally {
                parsing = false
            }
        }
    }

    fun onDouyinResult(info: ParsedInfo?) {
        if (!parsing) return // 面板已被用户取消,忽略迟到结果
        if (info != null) {
            parsing = false
            sheetInfo = info
            store.admitParsed(info)
            lastHandledClip = douyinRawUrl
            clipboardUrl = null
            douyinRawUrl = null
            return
        }
        // 面板未拦截到数据;但页面访问通常已铸造身份 → 最后一次纯接口尝试
        scope.launch {
            val cookie = android.webkit.CookieManager.getInstance().getCookie("https://www.douyin.com")
            if (!cookie.isNullOrBlank() && cookie.contains("UIFID")) {
                try {
                    val info2 = store.douyinApiParse("https://www.douyin.com/video/$douyinVideoId", cookie)
                    if (!parsing) return@launch
                    parsing = false
                    sheetInfo = info2
                    store.admitParsed(info2)
                    lastHandledClip = douyinRawUrl
                    clipboardUrl = null
                    douyinRawUrl = null
                    return@launch
                } catch (e: ParseError) {
                    if (!parsing) return@launch
                    if (e.message != "__need_bootstrap__") {
                        parsing = false
                        parseError = e.message
                        douyinRawUrl = null
                        return@launch
                    }
                }
            }
            if (!parsing) return@launch
            parsing = false
            parseError = "抖音页面没有返回视频数据,请稍后再试或换一条链接"
            douyinRawUrl = null
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(c.bgGrouped),
    ) {
        when (tab) {
            0 -> HomeScreen(
                recents = recents,
                clipboardUrl = clipboardUrl,
                parsing = parsing,
                parseError = parseError,
                onPaste = {
                    val raw = clipboardUrl ?: clipboard.getText()?.text.orEmpty()
                    val m = CLIP_URL.matcher(raw)
                    if (raw.isBlank() || !m.find()) {
                        parseError = "剪贴板里没有链接,先去复制一个视频链接"
                    } else {
                        doParse(m.group())
                    }
                },
                onParseRecent = { doParse(it) },
                onDismissClipboard = {
                    lastHandledClip = clipboardUrl
                    clipboardUrl = null
                },
            )
            1 -> TasksScreen(
                tasks = tasks,
                onPause = store::pause,
                onResume = store::resume,
                onRemove = store::removeTask,
            )
            2 -> LibraryScreen(library = library, onDelete = store::deleteLibraryItem)
            3 -> SettingsScreen(
                settings = settings,
                ytdlpVersion = store.ytdlpVersion.collectAsWindowState().value,
                downloadDir = store.downloadDir(),
                onChange = { transform -> store.updateSettings(transform) },
            )
        }
        GlassTabBar(
            selected = tab,
            onSelect = { tab = it },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding(),
        )

        sheetInfo?.let { info ->
            FormatSheet(
                info = info,
                defaultQualityId = settings.defaultQualityId,
                onDismiss = { sheetInfo = null },
                onDownload = { qualityId, qualityLabel, audioOnly, subLang ->
                    if (info.type == "images") {
                        store.enqueueImages(info)
                    } else {
                        store.enqueue(info, qualityId, qualityLabel, audioOnly, subLang)
                    }
                    sheetInfo = null
                    tab = 1
                },
            )
        }

        // 抖音解析面板:内嵌可见 WebView,出现验证时用户当场完成,成功后自动关闭
        if (douyinReqId > 0 && parsing) {
            com.vinda98.ytdlp.DouyinCaptureSheet(
                requestId = douyinReqId,
                videoId = douyinVideoId,
                onResult = ::onDouyinResult,
                onCancel = {
                    parsing = false
                    parseError = "已取消解析"
                },
            )
        }
    }
}

/* ---------- 毛玻璃 TabBar(设计稿:毛玻璃 + 0.5dp 细分隔线,≤5 项) ---------- */

private data class TabSpec(val icon: ImageVector, val label: String)

@Composable
private fun GlassTabBar(selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val c = LocalAppColors.current
    val tabs = remember {
        listOf(
            TabSpec(AppIcons.Download, "下载"),
            TabSpec(AppIcons.Tasks, "任务"),
            TabSpec(AppIcons.Folder, "媒体库"),
            TabSpec(AppIcons.Settings, "设置"),
        )
    }
    Row(
        modifier
            .fillMaxWidth()
            .height(86.dp)
            .background(c.glass)
            .drawBehind {
                drawLine(
                    color = c.glassBorder,
                    start = Offset(0f, 0f),
                    end = Offset(size.width, 0f),
                    strokeWidth = 0.5.dp.toPx(),
                )
            },
        verticalAlignment = Alignment.Top,
    ) {
        tabs.forEachIndexed { i, t ->
            val active = i == selected
            Column(
                Modifier
                    .weight(1f)
                    .padding(top = 9.dp)
                    .pressable { onSelect(i) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Icon(
                    t.icon, null,
                    tint = if (active) c.accent else c.labelSecondary,
                    modifier = Modifier.size(24.dp),
                )
                Text(
                    t.label, fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
                    color = if (active) c.accent else c.labelSecondary,
                )
            }
        }
    }
}
