package com.vinda98.ytdlp

import com.chaquo.python.Python
import org.json.JSONArray
import org.json.JSONObject

/**
 * yt-dlp 的 Chaquopy 桥接层。
 * 与 Python 的全部往来都是 JSON 文本(原因见 bridge.py 模块注释)。
 * 所有方法都必须在后台线程调用(Chaquopy 调用是阻塞的)。
 */
object YtdlpEngine {

    private fun bridge() = Python.getInstance().getModule("bridge")

    /** 初始化 ffmpeg 路径;在 Python 首次使用前调用一次。 */
    fun setup(ffmpegBin: String, ffmpegLdPath: String) {
        bridge().callAttr("set_ffmpeg", ffmpegBin, ffmpegLdPath)
    }

    /** yt-dlp 版本号,如 "2026.10.26"。 */
    fun version(): String = bridge().callAttr("version").toString()

    /**
     * 解析视频信息。
     * 失败抛 PythonException;[friendlyError] 会把常见报错翻成人话。
     */
    fun extractInfo(url: String, proxy: String): ParsedInfo {
        val json = bridge().callAttr("extract_info_json", url, proxy).toString()
        return ParsedInfo.fromJson(JSONObject(json))
    }

    /** 在 Python 后台线程启动下载,立即返回。 */
    fun startDownload(
        url: String, outDir: String, taskId: String,
        qualityId: String, audioOnly: Boolean, subLang: String, proxy: String,
    ): Boolean = bridge().callAttr(
        "start_download", url, outDir, taskId, qualityId, audioOnly, subLang, proxy,
    ).toBoolean()

    /** 直链下载(抖音 WebView 通道),不解析直接下。 */
    fun downloadDirect(
        url: String, outDir: String, taskId: String,
        filename: String, audioOnly: Boolean, proxy: String,
    ): Boolean = bridge().callAttr(
        "download_direct", url, outDir, taskId, filename, audioOnly, proxy,
    ).toBoolean()

    /**
     * 抖音纯接口解析:身份 cookie 由 WebView 铸造后传入。
     * 身份缺失时抛 ParseError("__need_bootstrap__"),由调用方转入面板引导。
     */
    fun douyinApiDetail(url: String, cookie: String, proxy: String): ParsedInfo {
        return try {
            val json = bridge().callAttr("douyin_api_detail_json", url, cookie, proxy).toString()
            ParsedInfo.fromJson(JSONObject(json))
        } catch (t: Throwable) {
            val last = t.message?.lines()?.lastOrNull { it.isNotBlank() } ?: ""
            val msg = last.substringAfter("ValueError: ", last).trim()
            throw com.vinda98.ytdlp.ParseError(msg.ifBlank { "抖音解析失败" })
        }
    }

    fun state(taskId: String): TaskSnapshot {
        val o = JSONObject(bridge().callAttr("get_state", taskId).toString())
        return TaskSnapshot(
            status = o.optString("status", "idle"),
            progress = o.optDouble("progress", 0.0),
            speed = o.optString("speed", ""),
            eta = o.optString("eta", ""),
            error = o.optString("error", ""),
        )
    }

    fun cancel(taskId: String) = bridge().callAttr("cancel", taskId)

    /** 把 Python 异常翻成用户能懂的中文。 */
    fun friendlyError(t: Throwable): String {
        val raw = t.message ?: return "出了点问题,再试一次"
        val low = raw.lowercase()
        return when {
            "没找到链接" in raw || "没有视频" in raw || "接口没有开放" in raw -> raw
            "unsupported url" in low -> "暂不支持这个链接"
            "unsupported" in low && "url" in low -> "暂不支持这个链接"
            "not found" in low || "404" in low || "unavailable" in low || "removed" in low ->
                "视频不存在或已下架"
            "private" in low || "login" in low || "cookies" in low || "sign in" in low ->
                "这个视频需要登录才能看"
            "timed out" in low || "timeout" in low || "connection" in low && "reset" in low ->
                "连接超时,检查一下网络"
            "network" in low || "unreachable" in low || "resolve" in low ->
                "网络不通,检查一下网络"
            "http error 403" in low || "forbidden" in low -> "对方网站拒绝了这次请求,稍后再试"
            "http error 429" in low || "too many requests" in low -> "请求太频繁了,等一会儿再试"
            "no video formats" in low -> "这个链接里没有视频,可能是图文内容"
            "fresh cookies" in low -> "抖音解析通道需要更新应用"
            "ffmpeg" in low -> "下载工具缺少解码组件,请重新安装应用"
            "abort" in low -> "已取消"
            else -> "解析失败,链接可能不被支持"
        }
    }
}

/** 站点来源名,直接用中文展示。 */
private fun siteName(extractorKey: String): String = when {
    extractorKey.contains("bilibili", true) || extractorKey.contains("Bili", true) -> "B站"
    extractorKey.contains("youtube", true) -> "YouTube"
    extractorKey.contains("twitter", true) -> "X"
    "xiaohongshu" in extractorKey.lowercase() -> "小红书"
    "weibo" in extractorKey.lowercase() -> "微博"
    extractorKey.contains("generic", true) -> "网页"
    extractorKey.isBlank() -> "未知"
    else -> extractorKey
}

data class QualityOption(
    val id: String,
    val label: String,
    val sizeBytes: Long,
)

data class ParsedInfo(
    val url: String,
    val title: String,
    val uploader: String,
    val duration: Int,
    val thumbnail: String,
    val site: String,
    val qualities: List<QualityOption>,
    val subLangs: List<String>,
    /** 直链映射:清晰度 id → 媒体直链(抖音 WebView 通道)。 */
    val directUrls: Map<String, String> = emptyMap(),
) {
    companion object {
        fun fromJson(o: JSONObject): ParsedInfo {
            val qualities = mutableListOf<QualityOption>()
            val arr: JSONArray = o.optJSONArray("qualities") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val q = arr.getJSONObject(i)
                qualities += QualityOption(
                    id = q.getString("id"),
                    label = q.getString("label"),
                    sizeBytes = q.optLong("size", 0),
                )
            }
            val subs = mutableListOf<String>()
            val sarr = o.optJSONArray("subLangs") ?: JSONArray()
            for (i in 0 until sarr.length()) subs += sarr.getString(i)
            val direct = mutableMapOf<String, String>()
            val dobj = o.optJSONObject("direct")
            dobj?.let { d ->
                for (key in d.keys()) direct[key] = d.getString(key)
            }
            return ParsedInfo(
                url = o.getString("url"),
                title = o.getString("title"),
                uploader = o.optString("uploader", ""),
                duration = o.optInt("duration", 0),
                thumbnail = o.optString("thumbnail", ""),
                site = siteName(o.optString("site", "")),
                qualities = qualities,
                subLangs = subs,
                directUrls = direct,
            )
        }
    }
}

data class TaskSnapshot(
    val status: String,
    val progress: Double,
    val speed: String,
    val eta: String,
    val error: String,
)
