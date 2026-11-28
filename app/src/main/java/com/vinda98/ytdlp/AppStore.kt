package com.vinda98.ytdlp

import android.app.Application
import android.content.SharedPreferences
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class TaskStatus { Queued, Connecting, Downloading, Merging, Paused, Done, Cancelled, Error }

data class TaskItem(
    val id: String,
    val url: String,
    val title: String,
    val site: String,
    val thumb: String,
    val qualityId: String,
    val qualityLabel: String,
    val audioOnly: Boolean,
    val status: TaskStatus,
    val progress: Float = 0f,
    val speed: String = "",
    val eta: String = "",
    val error: String = "",
    val filePath: String = "",
    val sizeBytes: Long = 0,
    val directUrl: String = "",   // 抖音直链通道;非空则不走 yt-dlp 解析
    val imageCount: Int = 0,      // 图集任务:>0 表示图片保存任务,progress 为完成张数比例
)

data class RecentItem(
    val url: String,
    val title: String,
    val site: String,
    val uploader: String,
    val duration: Int,
    val thumbnail: String,
)

data class LibraryItem(
    val path: String,
    val name: String,
    val isVideo: Boolean,
    val sizeBytes: Long,
    val site: String,
    val qualityLabel: String,
)

data class Settings(
    val themeMode: Int = 0,          // 0 跟随系统 / 1 浅色 / 2 深色
    val defaultQualityId: String = "best",
    val concurrent: Int = 2,
    val proxyOn: Boolean = false,
    val proxyUrl: String = "127.0.0.1:7890",
)

class AppStore(app: Application) : AndroidViewModel(app) {

    private val prefs: SharedPreferences = app.getSharedPreferences("app_state", 0)
    private val outDir: File = app.getExternalFilesDir(null) ?: app.filesDir
    private val pollScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pollJobs = mutableMapOf<String, Job>()
    private val slotMutex = kotlinx.coroutines.sync.Mutex()
    private val _active = MutableStateFlow(0)

    private val _tasks = MutableStateFlow(loadCompleted())
    val tasks: StateFlow<List<TaskItem>> = _tasks

    private val _recents = MutableStateFlow(loadRecents())
    val recents: StateFlow<List<RecentItem>> = _recents

    private val _library = MutableStateFlow<List<LibraryItem>>(emptyList())
    val library: StateFlow<List<LibraryItem>> = _library

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<Settings> = _settings

    private val _ytdlpVersion = MutableStateFlow("")
    val ytdlpVersion: StateFlow<String> = _ytdlpVersion

    init {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                if (!Python.isStarted()) Python.start(AndroidPlatform(getApplication()))
                val (bin, ld) = FfmpegInstaller.install(getApplication())
                YtdlpEngine.setup(bin, ld)
            }
            _ytdlpVersion.value = runCatching { YtdlpEngine.version() }.getOrDefault("未知")
            refreshLibrary()
        }
    }

    fun downloadDir(): String = outDir.absolutePath

    fun updateSettings(transform: (Settings) -> Settings) {
        val next = transform(_settings.value)
        _settings.value = next
        prefs.edit()
            .putInt("themeMode", next.themeMode)
            .putString("defaultQuality", next.defaultQualityId)
            .putInt("concurrent", next.concurrent)
            .putBoolean("proxyOn", next.proxyOn)
            .putString("proxyUrl", next.proxyUrl)
            .apply()
    }

    private fun loadSettings(): Settings = Settings(
        themeMode = prefs.getInt("themeMode", 0),
        defaultQualityId = prefs.getString("defaultQuality", "best") ?: "best",
        concurrent = prefs.getInt("concurrent", 2),
        proxyOn = prefs.getBoolean("proxyOn", false),
        proxyUrl = prefs.getString("proxyUrl", "127.0.0.1:7890") ?: "127.0.0.1:7890",
    )

    private fun proxy(): String =
        _settings.value.let { if (it.proxyOn) it.proxyUrl.trim() else "" }

    /* ---------- 解析 ---------- */

    /** 解析失败抛 [ParseError],message 已是人话。 */
    suspend fun parse(url: String): ParsedInfo = withContext(Dispatchers.IO) {
        try {
            val info = YtdlpEngine.extractInfo(url, proxy())
            rememberRecent(info)
            info
        } catch (t: Throwable) {
            throw ParseError(YtdlpEngine.friendlyError(t))
        }
    }

    private fun rememberRecent(info: ParsedInfo) {
        val list = listOf(
            RecentItem(info.url, info.title, info.site, info.uploader, info.duration, info.thumbnail),
        ) + _recents.value.filterNot { it.url == info.url }
        val trimmed = list.take(20)
        _recents.value = trimmed
        prefs.edit().putString("recents", JSONArray().apply {
            trimmed.forEach {
                put(JSONObject().put("url", it.url).put("title", it.title).put("site", it.site)
                    .put("uploader", it.uploader).put("duration", it.duration).put("thumbnail", it.thumbnail))
            }
        }.toString()).apply()
    }

    private fun loadRecents(): List<RecentItem> = runCatching {
        val arr = JSONArray(prefs.getString("recents", "[]") ?: "[]")
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            RecentItem(o.getString("url"), o.getString("title"), o.getString("site"),
                o.optString("uploader"), o.optInt("duration"), o.optString("thumbnail"))
        }
    }.getOrDefault(emptyList())

    /* ---------- 下载队列 ---------- */

    /** 抖音 WebView 通道产出的解析结果入库(去重 + 记最近解析)。 */
    fun admitParsed(info: ParsedInfo) {
        rememberRecent(info)
    }

    /** 抖音纯接口解析(身份 cookie 已铸造时),失败抛 ParseError。 */
    suspend fun douyinApiParse(url: String, cookie: String): ParsedInfo = withContext(Dispatchers.IO) {
        try {
            YtdlpEngine.douyinApiDetail(url, cookie, proxy())
        } catch (e: ParseError) {
            throw e
        } catch (t: Throwable) {
            throw ParseError(YtdlpEngine.friendlyError(t))
        }
    }

    /** 抖音图集匿名通道(免 cookie 兜底),失败抛 ParseError。 */
    suspend fun douyinShareNoteParse(videoId: String): ParsedInfo = withContext(Dispatchers.IO) {
        YtdlpEngine.douyinShareNote(videoId, proxy())
    }

    /**
     * 小红书笔记解析。图集返回 type="images";
     * 视频笔记返回 type="video",由调用方转回 [parse] 走 yt-dlp。
     */
    suspend fun xhsNoteParse(url: String): ParsedInfo = withContext(Dispatchers.IO) {
        YtdlpEngine.xhsNoteImages(url, proxy())
    }

    fun enqueue(
        info: ParsedInfo, qualityId: String, qualityLabel: String,
        audioOnly: Boolean, subLang: String,
    ) {
        val id = "t${System.currentTimeMillis()}_${(0..999).random()}"
        val task = TaskItem(
            id = id, url = info.url, title = info.title, site = info.site, thumb = info.thumbnail,
            qualityId = qualityId,
            qualityLabel = if (audioOnly) "音频 M4A" else qualityLabel,
            audioOnly = audioOnly, status = TaskStatus.Queued,
            directUrl = info.directUrls[qualityId].orEmpty(),
        )
        _tasks.value = listOf(task) + _tasks.value
        startTask(task, info, qualityId, audioOnly, subLang)
    }

    private fun startTask(task: TaskItem, info: ParsedInfo, qualityId: String, audioOnly: Boolean, subLang: String) {
        pollJobs[task.id]?.cancel()
        pollJobs[task.id] = pollScope.launch {
            // 等并发额度(互斥,避免同时占两个槽)
            while (true) {
                slotMutex.lock()
                if (_active.value < _settings.value.concurrent) {
                    _active.value += 1
                    slotMutex.unlock()
                    break
                }
                slotMutex.unlock()
                delay(400)
            }
            try {
                patch(task.id) { it.copy(status = TaskStatus.Connecting) }
                val ok = runCatching {
                    if (task.directUrl.isNotBlank()) {
                        YtdlpEngine.downloadDirect(
                            task.directUrl, outDir.absolutePath, task.id,
                            sanitizeFilename(task.title), audioOnly, proxy(),
                        )
                    } else {
                        YtdlpEngine.startDownload(
                            task.url, outDir.absolutePath, task.id, qualityId, audioOnly, subLang, proxy(),
                        )
                    }
                }.getOrDefault(false)
                if (!ok) {
                    patch(task.id) { it.copy(status = TaskStatus.Error, error = "任务没能开始") }
                    return@launch
                }
                while (true) {
                    val st = YtdlpEngine.state(task.id)
                    when (st.status) {
                        "downloading" -> patch(task.id) {
                            it.copy(status = TaskStatus.Downloading, progress = st.progress.toFloat(), speed = st.speed, eta = st.eta)
                        }
                        "merging" -> patch(task.id) { it.copy(status = TaskStatus.Merging, progress = 1f) }
                        "done" -> {
                            finalizeDone(task)
                            return@launch
                        }
                        "cancelled" -> {
                            patch(task.id) { it.copy(status = TaskStatus.Paused) }
                            return@launch
                        }
                        "error" -> {
                            android.util.Log.e("H1Task", "原始错误: ${st.error}")
                            patch(task.id) {
                                it.copy(status = TaskStatus.Error, error = humanize(st.error))
                            }
                        }
                    }
                    delay(500)
                }
            } finally {
                _active.value -= 1
            }
        }
    }

    /** 图集保存任务:批量下图片进系统相册,不走 yt-dlp。 */
    fun enqueueImages(info: ParsedInfo) {
        val urls = info.images.map { it.url }
        if (urls.isEmpty()) return
        val id = "t${System.currentTimeMillis()}_${(0..999).random()}"
        val task = TaskItem(
            id = id, url = info.url, title = info.title, site = info.site,
            thumb = info.thumbnail, qualityId = "images", qualityLabel = "图片 ${urls.size} 张",
            audioOnly = false, status = TaskStatus.Queued, imageCount = urls.size,
        )
        _tasks.value = listOf(task) + _tasks.value
        startImagesTask(task, urls)
    }

    private val imageCancelFlags = mutableMapOf<String, java.util.concurrent.atomic.AtomicBoolean>()

    private fun startImagesTask(task: TaskItem, urls: List<String>) {
        pollJobs[task.id]?.cancel()
        val cancelFlag = java.util.concurrent.atomic.AtomicBoolean(false)
        imageCancelFlags[task.id] = cancelFlag
        pollJobs[task.id] = pollScope.launch {
            while (_active.value >= _settings.value.concurrent) delay(400)
            _active.value += 1
            try {
                patch(task.id) { it.copy(status = TaskStatus.Downloading) }
                val context = getApplication<Application>()
                val result = ImageSaver.saveAlbum(
                    context, urls, task.title, cancelFlag,
                ) { p ->
                    patch(task.id) {
                        it.copy(
                            status = TaskStatus.Downloading,
                            progress = if (p.total > 0) p.done.toFloat() / p.total else 0f,
                            speed = "${p.done}/${p.total} 张",
                        )
                    }
                }
                imageCancelFlags.remove(task.id)
                if (cancelledTasks.remove(task.id)) {
                    patch(task.id) { it.copy(status = TaskStatus.Cancelled, speed = "") }
                } else if (result.savedCount == 0) {
                    patch(task.id) {
                        it.copy(status = TaskStatus.Error, error = "一张都没保存成功,检查网络后再试", speed = "")
                    }
                } else {
                    val note = if (result.failedUrls.isEmpty()) "" else "${result.failedUrls.size} 张失败"
                    patch(task.id) {
                        it.copy(
                            status = TaskStatus.Done, progress = 1f, speed = "",
                            error = note, sizeBytes = 0,
                        )
                    }
                }
                persistCompleted()
            } catch (t: Throwable) {
                patch(task.id) { it.copy(status = TaskStatus.Error, error = humanize("${t.message ?: t}")) }
            } finally {
                _active.value -= 1
            }
        }
    }

    /** 图集任务标记取消;正在下载的张完成后停止。 */
    private val cancelledTasks = mutableSetOf<String>()

    /** 暂停:保留 .part 文件,继续时同一任务重新入队(yt-dlp 会续传)。图集任务不可续传,暂停即取消。 */
    fun pause(taskId: String) {
        val task = _tasks.value.find { it.id == taskId }
        if ((task?.imageCount ?: 0) > 0) {
            cancelledTasks.add(taskId)
            imageCancelFlags[taskId]?.set(true)
            patch(taskId) { it.copy(status = TaskStatus.Cancelled) }
            return
        }
        pollScope.launch { YtdlpEngine.cancel(taskId) }
        patch(taskId) { it.copy(status = TaskStatus.Paused) }
    }

    /** 继续被暂停的任务,同一清晰度续传。图集任务不可续传,忽略。 */
    fun resume(taskId: String) {
        val task = _tasks.value.find { it.id == taskId } ?: return
        if (task.imageCount > 0) return
        val info = ParsedInfo(
            url = task.url, title = task.title, uploader = "", duration = 0,
            thumbnail = task.thumb, site = task.site, qualities = emptyList(), subLangs = emptyList(),
        )
        startTask(task, info, task.qualityId, task.audioOnly, "")
    }

    private fun finalizeDone(task: TaskItem) {
        pollScope.launch {
            // 找出最新产出的文件
            val exts = when {
                task.qualityId == "subs" -> listOf("srt", "vtt")
                task.audioOnly -> listOf("m4a", "mp3", "opus", "webm")
                else -> listOf("mp4", "mkv", "webm")
            }
            val file = outDir.listFiles()
                ?.filter { !it.name.endsWith(".part") && it.extension.lowercase() in exts }
                ?.maxByOrNull { it.lastModified() }
            patch(task.id) {
                it.copy(
                    status = TaskStatus.Done, progress = 1f,
                    filePath = file?.absolutePath ?: "", sizeBytes = file?.length() ?: 0,
                )
            }
            persistCompleted()
            refreshLibrary()
        }
    }

    fun removeTask(taskId: String) {
        val task = _tasks.value.find { it.id == taskId }
        if (task?.status in listOf(TaskStatus.Downloading, TaskStatus.Connecting, TaskStatus.Merging)) {
            if ((task?.imageCount ?: 0) > 0) {
                cancelledTasks.add(taskId)
                imageCancelFlags[taskId]?.set(true)
            } else {
                pollScope.launch { YtdlpEngine.cancel(taskId) }
            }
        }
        task?.filePath?.takeIf { it.isNotBlank() }?.let { File(it).takeIf { f -> f.exists() }?.delete() }
        _tasks.value = _tasks.value.filterNot { it.id == taskId }
        persistCompleted()
    }

    private fun patch(taskId: String, transform: (TaskItem) -> TaskItem) {
        _tasks.value = _tasks.value.map { if (it.id == taskId) transform(it) else it }
    }

    /** 文件名只留安全字符,长度封顶,空则回退。 */
    private fun sanitizeFilename(title: String): String {
        val cleaned = title.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), " ")
            .replace(Regex("""\s+"""), " ").trim()
            .take(80)
        return cleaned.ifBlank { "douyin" }
    }

    private fun humanize(raw: String): String {        val low = raw.lowercase()
        return when {
            "downloadcancelled" in low -> "已取消"
            "timed out" in low || "timeout" in low -> "连接超时,检查一下网络"
            "unreachable" in low || "resolve" in low || "network" in low -> "网络不通"
            "403" in low || "forbidden" in low -> "对方网站拒绝了请求"
            "429" in low -> "请求太频繁,等一会儿再试"
            "http error 404" in low || "not found" in low || "unavailable" in low -> "视频不存在或已下架"
            "no video formats" in low -> "链接里没有视频"
            "ffmpeg" in low -> "合成失败,缺少解码组件"
            "unable to download" in low -> "下载中断,可试试继续"
            else -> "下载失败,可重新试一次"
        }
    }

    /* ---------- 已完成任务持久化 ---------- */

    private fun persistCompleted() {
        val done = _tasks.value.filter { it.status == TaskStatus.Done || it.status == TaskStatus.Error }.take(50)
        prefs.edit().putString("completed", JSONArray().apply {
            done.forEach {
                put(JSONObject()
                    .put("id", it.id).put("url", it.url).put("title", it.title).put("site", it.site)
                    .put("thumb", it.thumb).put("qualityId", it.qualityId).put("quality", it.qualityLabel)
                    .put("audio", it.audioOnly)
                    .put("status", it.status.name).put("error", it.error)
                    .put("file", it.filePath).put("size", it.sizeBytes)
                    .put("direct", it.directUrl))
            }
        }.toString()).apply()
    }

    private fun loadCompleted(): List<TaskItem> = runCatching {
        val arr = JSONArray(prefs.getString("completed", "[]") ?: "[]")
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            TaskItem(
                id = o.getString("id"), url = o.getString("url"), title = o.getString("title"),
                site = o.getString("site"), thumb = o.optString("thumb"),
                qualityId = o.optString("qualityId", "best"),
                qualityLabel = o.getString("quality"), audioOnly = o.getBoolean("audio"),
                status = TaskStatus.valueOf(o.getString("status")), error = o.optString("error"),
                filePath = o.optString("file"), sizeBytes = o.optLong("size"),
                directUrl = o.optString("direct", ""),
            )
        }
    }.getOrDefault(emptyList())

    /* ---------- 媒体库 ---------- */

    fun refreshLibrary() {
        val meta = _tasks.value.associate { it.filePath to (it.site to it.qualityLabel) }
        val items = outDir.listFiles()
            ?.filter { !it.name.endsWith(".part") && it.isFile }
            ?.filter { it.extension.lowercase() in setOf("mp4", "mkv", "webm", "m4a", "mp3", "opus", "flac") }
            ?.sortedByDescending { it.lastModified() }
            ?.map { f ->
                val (site, quality) = meta[f.absolutePath] ?: ("" to "")
                LibraryItem(
                    path = f.absolutePath, name = f.nameWithoutExtension,
                    isVideo = f.extension.lowercase() !in setOf("m4a", "mp3", "opus", "flac"),
                    sizeBytes = f.length(), site = site, qualityLabel = quality,
                )
            } ?: emptyList()
        _library.value = items
    }

    fun deleteLibraryItem(path: String) {
        File(path).delete()
        refreshLibrary()
    }

    companion object {
        fun humanSize(bytes: Long): String = when {
            bytes >= 1L shl 30 -> "%.1f GB".format(bytes.toDouble() / (1L shl 30))
            bytes >= 1L shl 20 -> "%.1f MB".format(bytes.toDouble() / (1L shl 20))
            bytes >= 1L shl 10 -> "%.0f KB".format(bytes.toDouble() / (1L shl 10))
            else -> "$bytes B"
        }
    }
}

class ParseError(message: String) : Exception(message)
