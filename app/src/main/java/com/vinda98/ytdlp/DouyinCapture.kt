package com.vinda98.ytdlp

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * 抖音解析通道:不与签名算法赛跑。
 * 原理:隐藏 WebView 打开 www.douyin.com/video/{id},页面自身的 JS 会带着合法
 * a_bogus 签名请求 detail 接口;注入的 fetch/XHR 钩子把响应原文交回 Kotlin,
 * 解析出各清晰度直链后交给下载器(直链下载,无需再解析)。
 * 只要抖音网页版能播,这条通道就能用;抖音改签名算法也不受影响。
 */
object Douyin {

    // 桌面版页面必须用桌面系统 UA,否则 www.douyin.com 会 302 到纯引导页的 m 站
    const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

    const val MOBILE_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

    private val ID_RE = Regex("""/(?:video|note)/(\d+)""")

    fun isDouyinUrl(url: String): Boolean =
        url.contains("douyin.com") || url.contains("iesdouyin.com")

    /** 直接从 URL 提取视频 id(www.douyin.com/video/xxx 等)。 */
    fun extractId(url: String): String? = ID_RE.find(url)?.groupValues?.get(1)

    /** 分享短链 → 视频 id:手动跟随重定向(跨协议更稳),中间页内容兜底。IO 线程调用。 */
    suspend fun resolveVideoId(shareUrl: String): String? = withContext(Dispatchers.IO) {
        extractId(shareUrl)?.let { return@withContext it }
        runCatching {
            var current = shareUrl
            var id: String? = null
            // 手动跟随最多 5 次重定向,记录每一跳
            repeat(5) {
                android.util.Log.d("H1Web", "短链跳转: $current")
                val conn = URL(current).openConnection() as HttpURLConnection
                conn.instanceFollowRedirects = false
                conn.connectTimeout = 10_000
                conn.readTimeout = 10_000
                conn.setRequestProperty("User-Agent", DESKTOP_UA)
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (loc.isNullOrBlank()) return@repeat
                    current = if (loc.startsWith("http")) loc
                              else URL(URL(current), loc).toString()
                    id = extractId(current)
                    return@repeat
                }
                // 非 3xx:读内容找 id
                val html = conn.inputStream.use { String(it.readBytes(), Charsets.UTF_8) }
                conn.disconnect()
                val haystack = current + " " + html.take(200_000)
                id = extractId(haystack)
                    ?: Regex("modal_id=(\\d+)").find(haystack)?.groupValues?.get(1)
                    ?: Regex("aweme_id[\"'=:\\\\s]+(\\d{15,})").find(haystack)?.groupValues?.get(1)
                return@repeat
            }
            android.util.Log.d("H1Web", "短链解析结果: id=${id ?: "未找到"}")
            id
        }.onFailure {
            android.util.Log.d("H1Web", "短链解析异常: ${it.javaClass.simpleName}: ${it.message}")
        }.getOrNull()
    }

    /** detail/feed 响应 → ParsedInfo(直链映射);拿不到视频字段返回 null。 */
    fun parseDetail(text: String, pageUrl: String, videoId: String = ""): ParsedInfo? = runCatching {
        val root = JSONObject(text)
        val detail = findAweme(root, videoId) ?: return@runCatching null

        // 图集作品:images 非空即图文,产出图集结果
        detail.optJSONArray("images")?.let { iarr ->
            if (iarr.length() > 0) return@runCatching parseNoteDetail(detail, pageUrl)
        }

        val video = detail.optJSONObject("video") ?: return@runCatching null

        data class Q(val height: Int, val label: String, val size: Long, val h265: Boolean, val url: String)
        val found = mutableListOf<Q>()

        fun addrUrls(addr: JSONObject?): List<String> {
            val arr = addr?.optJSONArray("url_list") ?: return emptyList()
            return (0 until arr.length()).mapNotNull { i ->
                arr.optString(i).takeIf { it.isNotBlank() }?.let {
                    if (it.startsWith("//")) "https:$it" else it
                }
            }
        }

        val rates = video.optJSONArray("bit_rate") ?: JSONArray()
        for (i in 0 until rates.length()) {
            val br = rates.optJSONObject(i) ?: continue
            val urls = addrUrls(br.optJSONObject("play_addr"))
            if (urls.isEmpty()) continue
            val gear = br.optString("gear_name", "")
            val height = Regex("""(\d{3,4})""").find(gear)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val label = when {
                height >= 2160 -> "2160p 4K"
                height >= 1080 -> "1080p 全高清"
                height >= 720 -> "720p 高清"
                height >= 480 -> "480p 标清"
                height > 0 -> "${height}p 流畅"
                else -> "高清"
            }
            found += Q(height, label, br.optLong("data_size", 0), br.optBoolean("is_h265", false), urls.first())
        }
        if (found.isEmpty()) {
            // 兜底:默认 play_addr / download_addr
            val urls = addrUrls(video.optJSONObject("play_addr"))
                .ifEmpty { addrUrls(video.optJSONObject("download_addr")) }
            if (urls.isNotEmpty()) found += Q(0, "高清", 0, false, urls.first())
        }
        if (found.isEmpty()) return@runCatching null

        // 同一高度去重:H264 优先(兼容性),体积大的优先
        val byHeight = found.groupBy { it.height }.map { (_, group) ->
            group.minWithOrNull(compareBy({ it.h265 }, { -it.size })) ?: group.first()
        }.sortedByDescending { it.height }

        val direct = LinkedHashMap<String, String>()
        val qualities = byHeight.map { q ->
            val id = if (q.height > 0) "d${q.height}" else "d0"
            direct[id] = q.url
            QualityOption(id = id, label = q.label, sizeBytes = q.size)
        }

        val cover = video.optJSONObject("cover") ?: video.optJSONObject("origin_cover")
        val thumb = (cover?.optJSONArray("url_list")?.optString(0) ?: "")
            .let { if (it.startsWith("//")) "https:$it" else it }

        ParsedInfo(
            url = pageUrl,
            title = detail.optString("desc", "抖音视频").ifBlank { "抖音视频" },
            uploader = detail.optJSONObject("author")?.optString("nickname", "").orEmpty(),
            duration = (detail.optLong("duration", 0) / 1000).toInt(),
            thumbnail = thumb,
            site = "抖音",
            qualities = qualities,
            subLangs = emptyList(),
            directUrls = direct,
        )
    }.getOrNull()

    /** 图集作品 → ParsedInfo(images);与 bridge.py 同一套清洗口径。 */
    private fun parseNoteDetail(detail: JSONObject, pageUrl: String): ParsedInfo {
        val iarr = detail.optJSONArray("images") ?: JSONArray()
        val images = mutableListOf<ParseImage>()
        for (i in 0 until iarr.length()) {
            val im = iarr.optJSONObject(i) ?: continue
            val urls = im.optJSONArray("url_list") ?: JSONArray()
            // url_list[-1] 是未套水印模板的原图
            var url = urls.optString(urls.length() - 1, "")
            if (url.startsWith("//")) url = "https:$url"
            url = url.substringBefore("?")   // 去水印参数
            if (url.isBlank()) continue
            images += ParseImage(
                url = url,
                width = im.optInt("width", 0),
                height = im.optInt("height", 0),
                live = im.has("video"),
            )
        }
        val cover = images.firstOrNull()?.url ?: ""
        return ParsedInfo(
            url = pageUrl,
            title = detail.optString("desc", "抖音图集").ifBlank { "抖音图集" },
            uploader = detail.optJSONObject("author")?.optString("nickname", "").orEmpty(),
            duration = 0,
            thumbnail = cover,
            site = "抖音",
            qualities = emptyList(),
            subLangs = emptyList(),
            type = "images",
            images = images,
        )
    }

    /**
     * 在响应 JSON 里定位作品对象:抖音各接口的包裹层不一
     * (aweme_detail / aweme_list[] / item_list[] / 再套一层 data)。
     * 严格优先 aweme_id == videoId 的对象 —— 目标被删/无权时页面会推推荐流,
     * 绝不能把推荐视频当解析结果;找不到目标对象返回 null。
     */
    private fun findAweme(node: Any?, videoId: String): JSONObject? {
        if (node !is JSONObject && node !is JSONArray) return null
        val seen = HashSet<Any>()
        val queue = ArrayDeque<Any>()
        queue.add(node)
        var visited = 0
        while (queue.isNotEmpty() && visited < 600) {
            val cur = queue.removeFirst()
            if (!seen.add(cur)) continue
            visited++
            when (cur) {
                is JSONObject -> {
                    if (videoId.isNotEmpty() && cur.optString("aweme_id") == videoId) return cur
                    for (key in cur.keys()) {
                        val child = cur.opt(key) ?: continue
                        if (child is JSONObject || child is JSONArray) queue.add(child)
                    }
                }
                is JSONArray -> {
                    for (i in 0 until cur.length()) {
                        val child = cur.opt(i) ?: continue
                        if (child is JSONObject || child is JSONArray) queue.add(child)
                    }
                }
            }
        }
        // 没有带 aweme_id 的对象时,退回旧口径:单作品响应的顶层 detail
        val fallback = if (node is JSONObject) node.optJSONObject("aweme_detail") else null
        if (fallback != null && fallback.optString("desc").isNotBlank()) return fallback
        return null
    }

    /** 注入页面的钩子:捕获 detail/feed 响应文本,交给 H1Bridge。带日志便于远程诊断。 */
    val HOOK_JS = """
        (function(){
          if (window.__h1hook) { H1Bridge.onLog('hook-already'); return; } window.__h1hook = true;
          try { H1Bridge.onLog('hook-installed@' + location.href.slice(0, 80)); } catch(e) {}
          function send(t){ if(t && t.length > 10){ try { H1Bridge.onLog('send ' + t.length); H1Bridge.onDetail(t); } catch(e){} } }
          function match(u){ u = u || '';
            return (u.indexOf('aweme') >= 0 && (u.indexOf('detail') >= 0 || u.indexOf('feed') >= 0 || u.indexOf('iteminfo') >= 0)); }
          var of = window.fetch;
          if (of) {
            window.fetch = function(){
              var u = arguments[0];
              if (u && typeof u === 'object') u = u.url;
              if (match(u)) { try { H1Bridge.onLog('fetch-match ' + (u+'').slice(0, 100)); } catch(e) {}
                var p = of.apply(this, arguments);
                p.then(function(r){
                  try { r.clone().text().then(send).catch(function(){}); } catch(e){}
                }).catch(function(){});
                return p;
              }
              return of.apply(this, arguments);
            };
          }
          var oo = XMLHttpRequest.prototype.open;
          XMLHttpRequest.prototype.open = function(m, u){
            try {
              if (match(u)) {
                try { H1Bridge.onLog('xhr-match ' + (u+'').slice(0, 100)); } catch(e) {}
                this.addEventListener('load', function(){ try { send(this.responseText); } catch(e){} });
              }
            } catch(e){}
            return oo.apply(this, arguments);
          };
        })();
    """.trimIndent()

    /** 页面加载完成后的兜底读取表达式。 */
    const val FALLBACK_JS =
        "try{ H1Bridge.onDetail(JSON.stringify(window._ROUTER_DATA||window.__INITIAL_STATE__||null)) }catch(e){}"
}

/**
 * 解析抖音的面板:内嵌可见 WebView,遇到人机验证时用户当场完成(完成后自动继续);
 * 抓到数据后面板自动关闭。cookie 由 WebView CookieManager 持久化,通常只需验证一次。
 * [onStatus] 驱动面板里的实时状态文案。
 */
@androidx.compose.material3.ExperimentalMaterial3Api
@Composable
fun DouyinCaptureSheet(
    requestId: Int,
    videoId: String,
    onResult: (ParsedInfo?) -> Unit,
    onCancel: () -> Unit,
) {
    val c = com.vinda98.ytdlp.ui.LocalAppColors.current
    val status = remember { mutableStateOf("正在打开抖音页面…") }
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onCancel,
        containerColor = c.bgGrouped,
        shape = com.vinda98.ytdlp.ui.AppShapes.sheet,
        dragHandle = null,
    ) {
        androidx.compose.foundation.layout.Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        ) {
            androidx.compose.foundation.layout.Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                    androidx.compose.material3.Text(
                        "打开抖音页面",
                        fontSize = 17.sp,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                        color = c.label,
                    )
                    androidx.compose.material3.Text(
                        status.value,
                        fontSize = 12.sp,
                        color = c.labelSecondary,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                com.vinda98.ytdlp.ui.IconActionCircle(
                    com.vinda98.ytdlp.ui.AppIcons.X, "取消",
                    size = 34.dp, iconSize = 16.dp,
                ) { onCancel() }
            }
            DouyinCaptureWebView(
                requestId = requestId,
                videoId = videoId,
                onResult = onResult,
                onStatus = { status.value = it },
            )
            androidx.compose.foundation.layout.Spacer(Modifier.height(14.dp))
        }
    }
}

/**
 * 解析抖音的 WebView:轮换三种访问形态(原生 UA 桌面页 / 桌面 UA 桌面页 / 原生 UA 移动分享页),
 * 双通道捕获 —— ①页面发出的 detail/feed 接口响应(fetch/XHR 钩子);
 * ②页面播放器直接命中的视频 CDN 请求(shouldInterceptRequest)。
 * [onResult] 恰好回调一次(成功或全部未命中时 null)。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun DouyinCaptureWebView(
    requestId: Int,
    videoId: String,
    onResult: (ParsedInfo?) -> Unit,
    onStatus: (String) -> Unit = {},
) {
    var delivered by remember { mutableStateOf(false) }
    var attempt by remember { mutableStateOf(0) } // 1/2/3,由协程驱动
    val matchSeen = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    val mediaUrl = remember { java.util.concurrent.atomic.AtomicReference<String?>(null) }
    val nativeUa = remember { java.util.concurrent.atomic.AtomicReference<String?>(null) }
    val appCtx = androidx.compose.ui.platform.LocalContext.current.applicationContext

    data class Attempt(val useDesktopUa: Boolean, val url: String, val label: String)
    val attempts = remember(videoId) {
        listOf(
            Attempt(false, "https://www.douyin.com/video/$videoId?from=share", "桌面页(本机指纹)"),
            Attempt(true, "https://www.douyin.com/video/$videoId?from=share", "桌面页(桌面指纹)"),
            Attempt(false, "https://m.douyin.com/share/video/$videoId/", "移动分享页"),
        )
    }

    fun looksLikeVideo(u: String): Boolean =
        u.contains("douyinvod.com") ||
            u.contains("/aweme/v1/play") ||
            u.contains("playwm") ||
            (u.contains("video/tos") && u.contains(".mp4"))

    LaunchedEffect(requestId, videoId) {
        if (requestId == 0) return@LaunchedEffect
        delivered = false
        android.util.Log.d("H1Web", "开始解析 videoId=$videoId")
        val result = withTimeoutOrNull(55_000L) {
            withContext(Dispatchers.IO) {
                var r: ParsedInfo? = null
                matchSeen.set(false)
                mediaUrl.set(null)
                delay(500) // 等 update 触发第一次加载
                for ((index, at) in attempts.withIndex()) {
                    attempt = index + 1
                    onStatus("正在用${at.label}打开视频页…")
                    var deadline = System.currentTimeMillis() + 22_000L
                    while (System.currentTimeMillis() < deadline) {
                        // 通道 ①:接口响应 JSON
                        TakeQueue.poll()?.let { text ->
                            Douyin.parseDetail(text, "https://www.douyin.com/video/$videoId", videoId)
                                ?.let {
                                    r = it
                                    return@withContext it
                                }
                        }
                        // 通道 ②:页面播放器直接命中的视频直链
                        mediaUrl.getAndSet(null)?.let { u ->
                            android.util.Log.d("H1Web", "媒体直链命中: ${u.take(110)}")
                            r = ParsedInfo(
                                url = "https://www.douyin.com/video/$videoId",
                                title = "抖音视频",
                                uploader = "", duration = 0, thumbnail = "", site = "抖音",
                                qualities = listOf(QualityOption("d0", "高清(页面取流)", 0)),
                                subLangs = emptyList(),
                                directUrls = mapOf("d0" to u),
                            )
                            return@withContext r
                        }
                        // 页面已发出数据请求但响应未回:延长等待,别把页面切走
                        if (matchSeen.getAndSet(false)) {
                            deadline = System.currentTimeMillis() + 8_000L
                        }
                        delay(200)
                    }
                    if (r != null) break
                    android.util.Log.d("H1Web", "${at.label} 未命中,换下一形态")
                }
                r
            }
        }
        if (!delivered) {
            delivered = true
            android.util.Log.d("H1Web", "解析结果: ${if (result != null) "成功" else "全部形态未命中"}")
            onResult(result)
        }
    }

    AndroidView(
        factory = { ctx ->
            WebView(ctx).apply {
                layoutParams = android.view.ViewGroup.LayoutParams(1, 1)
                nativeUa.set(settings.userAgentString)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.blockNetworkImage = false // 验证码与封面需要图片
                settings.mediaPlaybackRequiresUserGesture = true
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): android.webkit.WebResourceResponse? {
                        val u = request?.url?.toString()
                        if (u != null && looksLikeVideo(u)) {
                            android.util.Log.d("H1Web", "拦截到媒体请求: ${u.take(110)}")
                            mediaUrl.compareAndSet(null, u)
                        }
                        // 调试:记录页面自己发出的完整 detail 请求(含全部签名参数)
                        if (u != null && u.contains("aweme/v1/web/aweme/detail")) {
                            android.util.Log.d("H1Web", "PAGE_DETAIL_URL: $u")
                        }
                        return null
                    }

                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                        val u = request?.url?.toString() ?: return false
                        android.util.Log.d("H1Web", "跳转: ${u.take(110)}")
                        return !(u.contains("douyin.com") || u.contains("iesdouyin.com"))
                    }

                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                        android.util.Log.d("H1Web", "开始加载: ${url?.take(110)}")
                        view?.evaluateJavascript(Douyin.HOOK_JS, null)
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        android.util.Log.d("H1Web", "加载完成: ${url?.take(110)}")
                        view?.evaluateJavascript(Douyin.HOOK_JS, null)
                        view?.postDelayed({
                            view.evaluateJavascript(Douyin.FALLBACK_JS, null)
                        }, 4_000)
                    }
                }
                webChromeClient = object : android.webkit.WebChromeClient() {
                    override fun onConsoleMessage(message: android.webkit.ConsoleMessage?): Boolean {
                        android.util.Log.d("H1Web", "js: ${message?.message()?.take(150)}")
                        return true
                    }
                }
                addJavascriptInterface(object {
                    @JavascriptInterface
                    fun onDetail(text: String?) {
                        if (!text.isNullOrBlank() && text.length > 10) {
                            android.util.Log.d("H1Web", "onDetail len=${text.length} head=${text.take(200)}")
                            runCatching {
                                val name = if (text.length > 10_000) "douyin_capture_big.json" else "douyin_capture.json"
                                java.io.File(appCtx.filesDir, name).writeText(text)
                            }
                            TakeQueue.put(text)
                        }
                    }

                    @JavascriptInterface
                    fun onLog(msg: String?) {
                        android.util.Log.d("H1Web", "hook: ${msg?.take(150)}")
                        if (msg != null && (msg.startsWith("fetch-match") || msg.startsWith("xhr-match"))) {
                            matchSeen.set(true)
                        }
                    }
                }, "H1Bridge")
            }
        },
        update = { web ->
            if (attempt > 0) {
                TakeQueue.clear()
                // 形态 1/3 用 WebView 原生 UA(真实指纹,不做伪装);形态 2 伪装桌面
                web.settings.userAgentString = if (attempts.getOrNull(attempt - 1)?.useDesktopUa == true) {
                    Douyin.DESKTOP_UA
                } else {
                    nativeUa.get() ?: Douyin.MOBILE_UA
                }
                val url = attempts.getOrNull(attempt - 1)?.url
                android.util.Log.d("H1Web", "load attempt=$attempt url=$url")
                if (url != null) web.loadUrl(url)
            }
        },
        modifier = Modifier.fillMaxWidth().height(430.dp),
    )
}

/** JS 线程 → 协程 的单元素交接队列。 */
internal object TakeQueue {
    private val lock = Object()
    private var value: String? = null

    fun put(text: String) {
        synchronized(lock) { value = text; lock.notifyAll() }
    }

    /** 取走(阻塞,IO 线程调用);队列空返回 null。 */
    fun poll(): String? = synchronized(lock) { value.also { value = null } }

    fun clear() = synchronized(lock) { value = null }
}
