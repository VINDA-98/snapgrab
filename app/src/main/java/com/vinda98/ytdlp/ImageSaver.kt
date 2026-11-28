package com.vinda98.ytdlp

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 图集图片下载与相册保存。
 * Android 10+ 走 MediaStore(Pictures/闪抓),旧版本写公共 Pictures 目录(需写权限)。
 * 并发 2,支持取消;失败不中断整批,最后统一汇报。
 */
object ImageSaver {

    data class Progress(
        val done: Int,
        val total: Int,
        val currentUrl: String,
    )

    data class Result(
        val savedCount: Int,
        val totalCount: Int,
        val failedUrls: List<String>,
    )

    /** 平台对应的下载请求头:部分 CDN 对 UA/Referer 有校验。 */
    fun headersFor(url: String): Pair<String, String> = when {
        url.contains("douyinpic.com") || url.contains("douyin") ->
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36" to
                "https://www.douyin.com/"
        url.contains("xhscdn.com") || url.contains("xiaohongshu") ->
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36" to
                "https://www.xiaohongshu.com/"
        else -> Douyin.MOBILE_UA to ""
    }

    /** 保存一批图片;onProgress 在下载线程回调。取消后已保存的保留。 */
    suspend fun saveAlbum(
        context: Context,
        urls: List<String>,
        titlePrefix: String,
        cancelled: AtomicBoolean,
        onProgress: (Progress) -> Unit,
    ): Result {
        val total = urls.size
        var saved = 0
        val failed = mutableListOf<String>()
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val semaphore = Semaphore(2)
        var seq = 0

        withContext(Dispatchers.IO) {
            coroutineScope {
                val jobs = urls.map { url ->
                    async {
                        if (cancelled.get()) return@async
                        semaphore.withPermit {
                            if (cancelled.get()) return@withPermit
                            seq += 1
                            val index = seq
                            val ok = runCatching {
                                val bytes = download(url, cancelled)
                                val name = "${sanitize(titlePrefix)}_${stamp}_${index}"
                                saveImage(context, bytes, url, name)
                            }.isSuccess
                            synchronized(failed) {
                                if (ok) saved += 1 else failed += url
                            }
                            onProgress(Progress(done = saved + failed.size, total = total, currentUrl = url))
                        }
                    }
                }
                jobs.awaitAll()
            }
        }
        return Result(savedCount = saved, totalCount = total, failedUrls = failed)
    }

    private fun download(url: String, cancelled: AtomicBoolean): ByteArray {
        val conn = URL(url).openConnection() as HttpURLConnection
        val (ua, referer) = headersFor(url)
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", ua)
        if (referer.isNotBlank()) conn.setRequestProperty("Referer", referer)
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw RuntimeException("HTTP $code")
            val input = conn.inputStream
            val buffer = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(64 * 1024)
            while (true) {
                if (cancelled.get()) throw InterruptedException("cancelled")
                val n = input.read(chunk)
                if (n < 0) break
                buffer.write(chunk, 0, n)
            }
            return buffer.toByteArray()
        } finally {
            conn.disconnect()
        }
    }

    /** 写入系统相册;返回是否成功。文件名序号防重,重名由 MediaStore 自动处理。 */
    private fun saveImage(context: Context, bytes: ByteArray, url: String, displayName: String): Boolean {
        if (bytes.size < 16) return false
        val ext = extensionFor(url, bytes)
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "image/jpeg"
        return if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "$displayName.$ext")
                put(MediaStore.Images.Media.MIME_TYPE, mime)
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/闪抓")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
            try {
                resolver.openOutputStream(uri)?.use { it.write(bytes) } ?: return false
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                true
            } catch (t: Throwable) {
                resolver.delete(uri, null, null)
                false
            }
        } else {
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "闪抓")
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, "$displayName.$ext")
            try {
                file.writeBytes(bytes)
                // 刷新相册索引
                MediaStoreScanner.scan(context, file)
                true
            } catch (t: Throwable) {
                file.delete()
                false
            }
        }
    }

    private fun extensionFor(url: String, bytes: ByteArray): String = when {
        url.substringBefore('?').endsWith(".png") -> "png"
        url.substringBefore('?').endsWith(".webp") -> "webp"
        bytes.size >= 3 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte() -> "png"
        bytes.size >= 12 && String(bytes, 8, 4, Charsets.US_ASCII) == "WEBP" -> "webp"
        else -> "jpg"
    }

    private fun sanitize(name: String): String =
        name.replace(Regex("""[\\/:*?"<>|\s]+"""), "").take(24).ifBlank { "album" }
}

/** API<29 时刷新相册索引用的最小封装。 */
private object MediaStoreScanner {
    fun scan(context: Context, file: File) {
        runCatching {
            val paths = arrayOf(file.absolutePath)
            val mimes = arrayOf("image/jpeg")
            android.media.MediaScannerConnection.scanFile(context, paths, mimes, null)
        }
    }
}
