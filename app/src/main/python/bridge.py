"""Kotlin 与 yt-dlp 之间的桥接层。

约定:所有方法入参出参只用字符串/数字/布尔(JSON 文本),
避免 Chaquopy 在 Java Map 与 Python dict 之间的代理转换
(旧版直接传 Kotlin Map 时,yt-dlp 内部 dict.get(k, 默认值)
会命中 java.util.LinkedHashMap.get 的单参签名而报 TypeError)。

任务模型:Kotlin 生成 task_id,start_download 后用 get_state(task_id) 轮询。
抖音:优先走 douyin_api_detail_json 纯接口通道(Kotlin 传入 WebView 铸造的
身份 cookie),无身份时由面板通道兜底(见 DouyinCapture)。
"""
import hashlib
import json
import random
import re
import string
import threading
import time
import urllib.error
import urllib.parse
import urllib.request

import yt_dlp
import yt_dlp.version

try:  # Chaquopy 把 bridge 当顶层模块加载,无父包
    from .dy.abogus import ABogus
except ImportError:
    from dy.abogus import ABogus

_lock = threading.Lock()
_tasks = {}  # task_id -> 状态快照
_cancel_flags = set()
_ffmpeg = {"bin": "", "ld_path": ""}

_URL_FULL = re.compile(r"https?://[^\s，。,、】\]」』\"'）)+]+", re.I)
_URL_BARE = re.compile(r"(?:v\.kuaishou\.com|xhslink\.com|xhslink\.cn)/[\w-]+", re.I)

# 平台口径:v1 只承诺实测过的站点;抖音走 App 内 WebView 通道(见 DouyinCapture),
# 这里只拦截确定无解的快手
_BLOCKED_HOSTS = (
    ("kuaishou.com", "快手"), ("chenzhongtech.com", "快手"),
)


def clean_url(text):
    """从 App 分享文本里取真实链接;取不到返回空串。"""
    if not text:
        return ""
    m = _URL_FULL.search(text) or _URL_BARE.search(text)
    if not m:
        return ""
    u = m.group(0).rstrip(".,;、。")
    if "v.douyin.com" in u:
        u = u.rstrip("/") + "/"  # 抖音短链需要结尾斜杠,这里保留口径以防后续放开
    if not u.lower().startswith("http"):
        u = "https://" + u
    return u


def _blocked_message(url):
    for host, name in _BLOCKED_HOSTS:
        if host in url:
            return (f"{name}的接口没有开放给未登录的程序,暂时解析不了。"
                    f"B站、YouTube、小红书、X 的链接不受影响。")
    return ""


def set_ffmpeg(bin_path, ld_path):
    """Kotlin 启动时调用:告知 ffmpeg 可执行文件与共享库目录。"""
    _ffmpeg["bin"] = bin_path or ""
    _ffmpeg["ld_path"] = ld_path or ""
    if ld_path:
        import os
        old = os.environ.get("LD_LIBRARY_PATH", "")
        os.environ["LD_LIBRARY_PATH"] = ld_path + (":" + old if old else "")


def version():
    return yt_dlp.version.__version__


# ---------- 抖音纯接口通道(身份 cookie 由 WebView 铸造后传入) ----------

_DY_SALT = "A96D855A08C0A9707F8BEF0D9A527E4E"  # secsdk web 签名盐(douyin_web)
_DY_UA = ("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
          "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36")

_DY_QUALITY_LABELS = (
    (2160, "2160p 4K"), (1440, "2K 超清"), (1080, "1080p 全高清"),
    (720, "720p 高清"), (480, "480p 标清"), (360, "360p 流畅"),
)


def _dy_cookie_dict(cookie_str):
    out = {}
    for part in (cookie_str or "").split(";"):
        if "=" in part:
            k, _, v = part.partition("=")
            out[k.strip()] = v.strip()
    return out


def _dy_enc(pairs):
    # 与浏览器 URLSearchParams 一致的编码(sdk 校验的预像必须逐字节一致)
    return "&".join(
        f"{urllib.parse.quote(str(k), safe='*-._')}={urllib.parse.quote(str(v), safe='*-._')}"
        for k, v in pairs)


def douyin_api_detail_json(url, cookie_str, proxy=""):
    """纯接口解析抖音,返回与 extract_info_json 相同结构的 JSON。

    图集作品返回 type="images" 的 JSON(见 _dy_images_payload);
    失败抛 ValueError(中文文案);身份未铸造时抛 __need_bootstrap__,
    由 Kotlin 转入面板引导。
    """
    m = re.search(r"/(?:video|note)/(\d+)", url) or re.search(r"modal_id=(\d+)", url)
    if not m:
        raise ValueError("没有找到抖音视频")
    vid = m.group(1)

    ck = _dy_cookie_dict(cookie_str)
    uifid = ck.get("UIFID_TEMP") or ck.get("UIFID") or ""
    sv = ck.get("s_v_web_id") or ""
    if not uifid:
        raise ValueError("__need_bootstrap__")
    webid = ck.get("webid") or ""

    ms = "".join(random.choices(string.ascii_letters + string.digits + "-_", k=116)) + "=="
    params = {
        "device_platform": "webapp", "aid": "6383", "channel": "channel_pc_web",
        "aweme_id": vid, "request_source": "600", "origin_type": "video_page",
        "update_version_code": "170400", "pc_client_type": "1", "support_h265": "1",
        "support_dash": "1", "cpu_core_num": "4", "version_code": "190500",
        "version_name": "19.5.0", "cookie_enabled": "true", "platform": "PC",
        "downlink": "10.1", "effective_type": "4g", "round_trip_time": "50",
        "webid": webid, "msToken": ms,
    }
    q1 = _dy_enc(list(params.items()))
    bogus = ABogus(user_agent=_DY_UA).get_value(q1)
    ts = str(int(time.time()))
    pairs = list(params.items()) + [("a_bogus", bogus)]
    if sv:
        pairs += [("verifyFp", sv), ("fp", sv)]
    pairs += [("uifid", uifid), ("timestamp", ts)]
    q2 = _dy_enc(pairs)
    sig = hashlib.md5(f"{uifid}_{ts}_{_DY_SALT}_{q2}".encode()).hexdigest()

    full = f"https://www.douyin.com/aweme/v1/web/aweme/detail/?{q2}&{SIGNATURE_PARAM_QS}={sig}"
    headers = {
        "User-Agent": _DY_UA,
        "Referer": f"https://www.douyin.com/video/{vid}",
        "Cookie": cookie_str,
        "Accept": "application/json, text/plain, */*",
        "Accept-Language": "zh-CN,zh;q=0.9",
        UIFID_PARAM_QS: uifid,
        SIGNATURE_PARAM_QS: sig,
        EXPIRE_PARAM_QS: ts,
    }
    if proxy:
        opener = urllib.request.build_opener(urllib.request.ProxyHandler({"http": proxy, "https": proxy}))
        resp = opener.open(urllib.request.Request(full, headers=headers), timeout=20)
    else:
        resp = urllib.request.urlopen(urllib.request.Request(full, headers=headers), timeout=20)
    body = resp.read()
    try:
        j = json.loads(body)
    except Exception:
        raise ValueError("抖音页面没有返回视频数据,请稍后再试")
    d = j.get("aweme_detail")
    if not d:
        filt = j.get("filter_detail") or {}
        raise ValueError(filt.get("detail_msg") or "这条抖音作品无法查看,可能已删除或无权访问")

    # 图集作品:images 非空即图文,直接走图集结构
    images_payload = _dy_images_payload(d, vid)
    if images_payload:
        return images_payload

    video = d.get("video") or {}
    direct = {}
    qualities = []
    by_height = {}
    for br in (video.get("bit_rate") or []):
        pa = br.get("play_addr") or {}
        urls = [u if u.startswith("http") else "https:" + u for u in (pa.get("url_list") or []) if u]
        if not urls:
            continue
        h = 0
        gm = re.search(r"(\d{3,4})", br.get("gear_name") or "")
        if gm:
            h = int(gm.group(1))
        cand = {"height": h, "label": _dy_height_label(h), "size": br.get("data_size") or 0,
                "h265": bool(br.get("is_h265")), "url": urls[0]}
        cur = by_height.get(h)
        if cur is None or (not cand["h265"], -cand["size"]) > (not cur["h265"], -cur["size"]):
            by_height[h] = cand
    for h in sorted(by_height, reverse=True):
        cand = by_height[h]
        qid = f"d{h}" if h > 0 else "d0"
        direct[qid] = cand["url"]
        qualities.append({"id": qid, "label": cand["label"], "size": cand["size"]})
    if not direct:
        pa = video.get("play_addr") or video.get("download_addr") or {}
        urls = [u if u.startswith("http") else "https:" + u for u in (pa.get("url_list") or []) if u]
        if not urls:
            raise ValueError("这个链接里没有可下载的视频")
        direct["d0"] = urls[0]
        qualities.append({"id": "d0", "label": "高清", "size": 0})

    cover = video.get("cover") or video.get("origin_cover") or {}
    thumb = next(iter(cover.get("url_list") or []), "")
    if thumb.startswith("//"):
        thumb = "https:" + thumb

    return json.dumps({
        "url": f"https://www.douyin.com/video/{vid}",
        "title": (d.get("desc") or "抖音视频").strip() or "抖音视频",
        "uploader": ((d.get("author") or {}).get("nickname")) or "",
        "duration": int((d.get("duration") or 0) / 1000),
        "thumbnail": thumb,
        "site": "抖音",
        "qualities": qualities,
        "subLangs": [],
        "direct": direct,
    }, ensure_ascii=False)


def _dy_height_label(h):
    for limit, label in _DY_QUALITY_LABELS:
        if h >= limit:
            return label
    return f"{h}p"


# ---------- 抖音图集通道 ----------

def _dy_clean_image_url(u):
    """图集图片 URL 清洗:补协议。保留 query——douyinpic CDN 靠 query 签名,
    去掉会 403(2026-11 实测);水印由取 url_list[-1] 避开 download_url 控制。"""
    if not u:
        return ""
    if u.startswith("//"):
        u = "https:" + u
    return u


def _dy_pick_images(images):
    """aweme.images[] → 无水印图片列表。url_list[-1] 是未套水印模板的原图。"""
    out = []
    for img in images or []:
        lst = [u if u.startswith("http") else "https:" + u
               for u in (img.get("url_list") or []) if u]
        if not lst:
            continue
        out.append({
            "url": _dy_clean_image_url(lst[-1]),
            "width": img.get("width") or 0,
            "height": img.get("height") or 0,
            "live": bool(img.get("video")),  # 实况图片:首版只存静态帧
        })
    return out


def _dy_images_payload(d, vid):
    """aweme_detail → 图集 JSON 文本;非图集返回 None。"""
    images = _dy_pick_images(d.get("images"))
    if not images:
        return None
    return json.dumps({
        "type": "images",
        "url": f"https://www.douyin.com/note/{vid}",
        "title": (d.get("desc") or "抖音图集").strip() or "抖音图集",
        "uploader": ((d.get("author") or {}).get("nickname")) or "",
        "duration": 0,
        "thumbnail": images[0]["url"],
        "site": "抖音",
        "images": images,
        "qualities": [],
        "subLangs": [],
    }, ensure_ascii=False)


def douyin_share_note_json(vid, proxy=""):
    """匿名分享页解析图集(免 cookie 兜底通道)。

    请求 iesdouyin 分享页,抽 _ROUTER_DATA;失败抛 ValueError。
    """
    page = f"https://www.iesdouyin.com/share/note/{vid}/"
    headers = {
        "User-Agent": ("Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 "
                       "(KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"),
        "Referer": "https://www.douyin.com/",
        "Accept": "text/html,application/xhtml+xml,*/*",
    }
    if proxy:
        opener = urllib.request.build_opener(urllib.request.ProxyHandler({"http": proxy, "https": proxy}))
        resp = opener.open(urllib.request.Request(page, headers=headers), timeout=20)
    else:
        resp = urllib.request.urlopen(urllib.request.Request(page, headers=headers), timeout=20)
    body = resp.read().decode("utf-8", "ignore")
    m = re.search(r"window\._ROUTER_DATA\s*=\s*(\{.*?\})\s*</script>", body, re.S)
    if not m:
        raise ValueError("抖音分享页没有返回图集数据,请稍后再试")
    data = json.loads(m.group(1))
    loader = data.get("loaderData") or {}
    note = (loader.get("note_data_") or {}).get("noteInfo", {}).get("note")
    if not note:
        raise ValueError("抖音分享页暂时拿不到图集数据,请稍后再试")
    images = _dy_pick_images(note.get("images"))
    if not images:
        raise ValueError("这个链接里没有图片,可能是视频作品")
    return json.dumps({
        "type": "images",
        "url": page,
        "title": (note.get("desc") or "抖音图集").strip() or "抖音图集",
        "uploader": ((note.get("author") or {}).get("nickname")) or "",
        "duration": 0,
        "thumbnail": images[0]["url"],
        "site": "抖音",
        "images": images,
        "qualities": [],
        "subLangs": [],
    }, ensure_ascii=False)


# ---------- 小红书图集通道 ----------

_XHS_UA = ("Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 "
           "(KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36")


def _xhs_image_token(u):
    """urlDefault → 图片 token:CDN path 尾段,去 !样式 后缀(水印由样式后缀控制)。"""
    if not u:
        return ""
    return "/".join(u.split("/")[5:]).split("!")[0]


def xhs_note_images_json(url, proxy=""):
    """小红书笔记解析。

    图集返回 type="images" 的 JSON;
    视频笔记返回 type="video"(Kotlin 转回 yt-dlp 通道);
    失败抛 ValueError。

    口径(2026-11 实测):短链跟随若落在 /login?redirectPath=…,
    原始笔记地址(含 xsec_token)就在 redirectPath 里;笔记页必须用
    移动 UA 请求,数据在 __INITIAL_STATE__ → noteData.data.noteData。
    """
    final = _follow_redirects(url)
    # 登录墙重定向:从 redirectPath 还原带 xsec_token 的原始地址
    if "/login?" in final:
        qs = urllib.parse.parse_qs(urllib.parse.urlparse(final).query)
        inner = (qs.get("redirectPath") or [None])[0]
        if inner:
            final = inner
    m = (re.search(r"/explore/(\w+)", final)
         or re.search(r"/discovery/item/(\w+)", final)
         or re.search(r"/source/(\w+)", final))
    if not m:
        raise ValueError("没有找到小红书笔记,确认分享的是作品链接")
    note_id = m.group(1)

    page = final
    if "xsec_token" not in page:
        page = f"https://www.xiaohongshu.com/explore/{note_id}"
    elif "/explore/" not in page:
        # discovery/source 等路径统一换成 explore 匿名口径
        q = urllib.parse.parse_qs(urllib.parse.urlparse(final).query)
        token = (q.get("xsec_token") or [""])[0]
        page = f"https://www.xiaohongshu.com/explore/{note_id}"
        if token:
            page += f"?xsec_token={urllib.parse.quote(token)}&xsec_source=app_share"
    headers = {
        "User-Agent": _XHS_UA,
        "Referer": "https://www.xiaohongshu.com/",
        "Accept": "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
        "Accept-Language": "zh-CN,zh;q=0.9",
    }
    if proxy:
        opener = urllib.request.build_opener(urllib.request.ProxyHandler({"http": proxy, "https": proxy}))
        resp = opener.open(urllib.request.Request(page, headers=headers), timeout=20)
    else:
        resp = urllib.request.urlopen(urllib.request.Request(page, headers=headers), timeout=20)
    body = resp.read().decode("utf-8", "ignore")
    m = re.search(r"window\.__INITIAL_STATE__\s*=\s*(\{.*?\})</script>", body, re.S)
    if not m:
        raise ValueError("小红书页面需要登录才能看,暂时解析不了这条笔记")
    raw = re.sub(r"\bundefined\b", "null", m.group(1))
    try:
        data = json.loads(raw)
    except Exception:
        raise ValueError("小红书页面数据解析失败,请稍后再试")
    # 移动版结构:noteData.data.noteData;桌面版兜底:note.noteDetailMap
    note = ((data.get("noteData") or {}).get("data") or {}).get("noteData") or {}
    if not note:
        detail_map = ((data.get("note") or {}).get("noteDetailMap")) or {}
        entry = detail_map.get(note_id) or next(iter(detail_map.values()), None)
        note = (entry or {}).get("note") or {}
    if not note:
        raise ValueError("小红书页面数据解析失败,请稍后再试")
    if (note.get("type") or "") == "video":
        return json.dumps({"type": "video", "url": page}, ensure_ascii=False)

    images = []
    for img in note.get("imageList") or []:
        token = img.get("fileId") or _xhs_image_token(img.get("urlDefault") or "")
        if not token:
            continue
        images.append({
            "url": f"https://sns-img-bd.xhscdn.com/{token}",
            "width": img.get("width") or 0,
            "height": img.get("height") or 0,
            "live": bool(img.get("livePhoto")) or bool(img.get("stream")),
        })
    if not images:
        raise ValueError("这条笔记里没有图片,可能是视频作品或需要登录")
    user = note.get("user") or {}
    author = user.get("nickName") or user.get("nickname") or ""
    title = (note.get("title") or note.get("desc") or "小红书图集").strip() or "小红书图集"
    return json.dumps({
        "type": "images",
        "url": page,
        "title": title[:80],
        "uploader": author,
        "duration": 0,
        "thumbnail": images[0]["url"],
        "site": "小红书",
        "images": images,
        "qualities": [],
        "subLangs": [],
    }, ensure_ascii=False)


def _follow_redirects(url, max_hops=5):
    """手动跟随短链重定向,返回最终地址(小红书 xsec_token 挂在最终地址)。"""
    current = url
    for _ in range(max_hops):
        opener = urllib.request.build_opener(_NoRedirect)
        req = urllib.request.Request(current, headers={"User-Agent": _XHS_UA})
        try:
            resp = opener.open(req, timeout=15)
            resp.close()
            return current  # 非 3xx,原样返回
        except urllib.error.HTTPError as e:
            loc = e.headers.get("Location") if hasattr(urllib.error, "HTTPError") else None
            status = getattr(e, "code", 0)
            e.close()
            if status in (301, 302, 303, 307, 308) and loc:
                current = urllib.parse.urljoin(current, loc)
                continue
            # 4xx/5xx:有些短链对 HEAD 式请求返回错误,直接回原地址
            return current
        except Exception:
            return current
    return current


class _NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


SIGNATURE_PARAM_QS = "x-secsdk-web-signature"
UIFID_PARAM_QS = "uifid"
EXPIRE_PARAM_QS = "x-secsdk-web-expire"


def _base_opts():
    o = {
        "quiet": True,
        "no_warnings": True,
        "noplaylist": True,
        "socket_timeout": 20,
        "retries": 3,
        "fragment_retries": 5,
    }
    if _ffmpeg["bin"]:
        o["ffmpeg_location"] = _ffmpeg["bin"]
    return o


_QUALITY_LABELS = (
    (2160, "4K 超清"), (1440, "2K 超清"), (1080, "全高清"),
    (720, "高清"), (480, "标清"), (360, "流畅"),
)


def _height_label(h):
    for limit, label in _QUALITY_LABELS:
        if h >= limit:
            return f"{h}p {label}"
    return f"{h}p"


def _pick_size(f):
    return f.get("filesize") or f.get("filesize_approx") or 0


def extract_info_json(url, proxy=""):
    """解析视频信息,返回 JSON 字符串;出错时抛异常由 Kotlin 捕获。"""
    url = clean_url(url)
    if not url:
        raise ValueError("没找到链接,粘贴的内容里不含网址")
    blocked = _blocked_message(url)
    if blocked:
        raise ValueError(blocked)
    o = _base_opts()
    o["skip_download"] = True
    if proxy:
        o["proxy"] = proxy
    with yt_dlp.YoutubeDL(o) as ydl:
        info = ydl.extract_info(url, download=False)

    formats = info.get("formats") or []
    audio_best = max((f for f in formats if f.get("vcodec") in (None, "none")),
                     key=_pick_size, default=None)
    audio_size = _pick_size(audio_best) if audio_best else 0

    # 按高度分组取最优(优先 mp4、体积小的)
    by_height = {}
    for f in formats:
        h = f.get("height")
        if not h or f.get("vcodec") in (None, "none"):
            continue
        cur = by_height.get(h)
        cand = (f.get("ext") == "mp4", -(_pick_size(f) or 0))
        curk = (cur.get("ext") == "mp4", -(_pick_size(cur) or 0)) if cur else None
        if cur is None or cand > curk:
            by_height[h] = f
    qualities = []
    for h in sorted(by_height, reverse=True)[:5]:
        f = by_height[h]
        size = _pick_size(f)
        if size and audio_size:
            size += audio_size
        qualities.append({
            "id": f"v{h}",
            "height": h,
            "label": _height_label(h),
            "ext": f.get("ext") or "mp4",
            "size": size,
        })
    # 融合音频的渐进流通常兼容性最好,置顶为推荐
    premerged = [f for f in formats
                 if f.get("vcodec") not in (None, "none") and f.get("acodec") not in (None, "none")]
    if premerged:
        best_pre = max(premerged, key=lambda f: (f.get("height") or 0))
        if best_pre.get("height"):
            qualities.insert(0, {
                "id": f"v{best_pre['height']}pre",
                "height": best_pre["height"],
                "label": f"{best_pre['height']}p 推荐",
                "ext": best_pre.get("ext") or "mp4",
                "size": _pick_size(best_pre),
            })
    if qualities:
        qualities[0]["label"] += "(推荐)" if "推荐" not in qualities[0]["label"] else ""
    else:
        raise ValueError("这个链接里没有视频,可能是图文内容")

    subs = sorted((info.get("subtitles") or {}).keys())
    auto = sorted((info.get("automatic_captions") or {}).keys())
    sub_langs = [s for s in subs if s.split("-")[0] in ("zh", "en")][:6]
    if not sub_langs:
        sub_langs = [a for a in auto if a.split("-")[0] in ("zh", "en")][:6]

    return json.dumps({
        "url": info.get("webpage_url") or url,
        "title": info.get("title") or "未知标题",
        "uploader": info.get("uploader") or info.get("channel") or "",
        "duration": int(info.get("duration") or 0),
        "thumbnail": info.get("thumbnail") or "",
        "site": _site_name(info.get("extractor_key") or ""),
        "qualities": qualities,
        "subLangs": sub_langs,
        "hasAudio": True,
    }, ensure_ascii=False)


_SITE_NAMES = {
    "BiliBili": "B站", "Youtube": "YouTube", "Twitter": "X",
    "XiaoHongShu": "小红书", "Weibo": "微博", "generic": "网页",
}


def _site_name(key):
    for k, v in _SITE_NAMES.items():
        if k.lower() in key.lower():
            return v
    return key or "未知来源"


def _format_selector(quality_id):
    if quality_id == "audio":
        return "bestaudio/best"
    if quality_id and quality_id.startswith("v") and quality_id.endswith("pre"):
        h = quality_id[1:-3]
        return f"best[height<={h}]/bv*[height<={h}]+ba/b"
    if quality_id and quality_id.startswith("v"):
        h = quality_id[1:]
        return f"bv*[height<={h}]+ba/b[height<={h}]/best"
    return "bv*+ba/b"


def start_download(url, outdir, task_id, quality_id="best", audio_only=False, sub_lang="", proxy=""):
    """后台线程执行下载,立即返回。Kotlin 按 task_id 轮询 get_state。"""
    url = clean_url(url)
    blocked = _blocked_message(url)
    if blocked:
        with _lock:
            _tasks[task_id] = {"status": "error", "error": blocked}
        return False
    t = threading.Thread(target=_run, args=(url, outdir, task_id, quality_id, audio_only, sub_lang, proxy), daemon=True)
    t.start()
    return True


def download_direct(url, outdir, task_id, filename="", audio_only=False, proxy=""):
    """直链下载(抖音 WebView 通道产出的播放地址):不走解析,直接下载。"""
    t = threading.Thread(target=_run_direct, args=(url, outdir, task_id, filename, audio_only, proxy), daemon=True)
    t.start()
    return True


def _run_direct(url, outdir, task_id, filename, audio_only, proxy):
    with _lock:
        _cancel_flags.discard(task_id)
    _set(task_id, status="connecting", progress=0.0, speed="", eta="", error="")

    def hook(d):
        if _cancelled(task_id):
            raise yt_dlp.utils.DownloadCancelled()
        s = d.get("status")
        if s == "downloading":
            total = d.get("total_bytes") or d.get("total_bytes_estimate") or 0
            done = d.get("downloaded_bytes") or 0
            _set(task_id,
                 status="downloading",
                 progress=(done / total) if total else 0.0,
                 speed=(d.get("_speed_str") or "").strip(),
                 eta=(d.get("_eta_str") or "").strip())
        elif s == "finished":
            _set(task_id, status="merging", progress=1.0)

    # 文件名只留安全字符(Kotlin 侧已消毒,这里兜底)
    name = re.sub(r'[\\/:*?"<>|\x00-\x1f]', " ", (filename or "").strip())
    name = re.sub(r"\s+", " ", name).strip()[:80] or "video"
    opts = _base_opts()
    opts.update({
        "outtmpl": outdir + "/" + name + ".%(ext)s",
        "progress_hooks": [hook],
        "http_headers": {
            "User-Agent": "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 "
                          "(KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36",
            "Referer": "https://www.douyin.com/",
        },
    })
    if audio_only:
        opts["postprocessors"] = [
            {"key": "FFmpegExtractAudio", "preferredcodec": "m4a", "preferredquality": "0"},
        ]
    if proxy:
        opts["proxy"] = proxy
    try:
        with yt_dlp.YoutubeDL(opts) as ydl:
            ydl.download([url])
        _set(task_id, status="done", progress=1.0)
    except yt_dlp.utils.DownloadCancelled:
        _set(task_id, status="cancelled")
    except Exception as e:  # noqa: BLE001
        _set(task_id, status="error", error=f"{type(e).__name__}: {e}")


def _set(task_id, **kwargs):
    with _lock:
        st = _tasks.setdefault(task_id, {})
        st.update(kwargs)


def cancel(task_id):
    with _lock:
        _cancel_flags.add(task_id)


def _cancelled(task_id):
    with _lock:
        return task_id in _cancel_flags


def _run(url, outdir, task_id, quality_id, audio_only, sub_lang, proxy):
    with _lock:
        _cancel_flags.discard(task_id)
    _set(task_id, status="connecting", progress=0.0, speed="", eta="", error="", title="")

    def hook(d):
        if _cancelled(task_id):
            raise yt_dlp.utils.DownloadCancelled()
        s = d.get("status")
        if s == "downloading":
            total = d.get("total_bytes") or d.get("total_bytes_estimate") or 0
            done = d.get("downloaded_bytes") or 0
            _set(task_id,
                 status="downloading",
                 progress=(done / total) if total else 0.0,
                 speed=(d.get("_speed_str") or "").strip(),
                 eta=(d.get("_eta_str") or "").strip())
        elif s == "finished":
            _set(task_id, status="merging", progress=1.0)

    opts = _base_opts()
    if quality_id == "subs":
        # 仅下载字幕文件,不下载音视频
        opts.update({
            "skip_download": True,
            "writesubtitles": True,
            "subtitleslangs": [sub_lang] if sub_lang else [],
            "convert_subtitles": "srt",
        })
    elif audio_only:
        opts.update({
            "format": _format_selector("audio"),
            "postprocessors": [{"key": "FFmpegExtractAudio", "preferredcodec": "m4a", "preferredquality": "0"}],
        })
    else:
        opts["format"] = _format_selector(quality_id)
        if sub_lang:
            opts.update({
                "writesubtitles": True,
                "subtitleslangs": [sub_lang],
                "convert_subtitles": "srt",
            })
    opts.update({
        "outtmpl": outdir + "/%(title)s.%(ext)s",
        "progress_hooks": [hook],
        "postprocessor_hooks": [lambda d: _set(task_id, status="merging")],
        "restrictfilenames": False,
    })
    if proxy:
        opts["proxy"] = proxy
    try:
        with yt_dlp.YoutubeDL(opts) as ydl:
            ydl.download([url])
        _set(task_id, status="done", progress=1.0)
    except yt_dlp.utils.DownloadCancelled:
        _set(task_id, status="cancelled")
    except Exception as e:  # noqa: BLE001 - 错误原文回传,展示层再翻译
        _set(task_id, status="error", error=f"{type(e).__name__}: {e}")


def get_state(task_id):
    with _lock:
        return json.dumps(dict(_tasks.get(task_id) or {"status": "idle"}), ensure_ascii=False)
