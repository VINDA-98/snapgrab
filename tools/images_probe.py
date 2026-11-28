"""图集链接探针:验证抖音/小红书图文笔记的图片提取与去水印口径。

用法:
    python tools/images_probe.py "<分享文本或链接>" [--proxy 127.0.0.1:7897]
    python tools/images_probe.py --selftest          # 不联网,校验纯函数逻辑

与 bridge.py 保持同一套规则:
    抖音   图集 images[].url_list[-1],去 query(水印参数),实况取静态帧
    小红书 imageList → fileId/urlDefault 截 token → https://sns-img-bd.xhscdn.com/{token}
结果留档 tools/probe_images.json,改解析逻辑前后各跑一次对比。
"""
import json
import re
import ssl
import sys
import urllib.parse
import urllib.request

sys.stdout.reconfigure(encoding="utf-8")

_UA = ("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
       "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36")
# 小红书笔记页必须移动 UA,桌面版 __INITIAL_STATE__ 不含笔记数据
_XHS_UA = ("Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 "
           "(KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36")
_CTX = ssl.create_default_context()
_CTX.check_hostname = False
_CTX.verify_mode = ssl.CERT_NONE


def http_get(url, referer="", proxy="", timeout=15, ua=None):
    handlers = []
    if proxy:
        handlers.append(urllib.request.ProxyHandler({"http": proxy, "https": proxy}))
    opener = urllib.request.build_opener(*handlers)
    headers = {"User-Agent": ua or _UA, "Accept": "text/html,application/json,*/*"}
    if referer:
        headers["Referer"] = referer
    return opener.open(urllib.request.Request(url, headers=headers), timeout=timeout)


def follow_redirects(url, max_hops=5):
    """手动跟随短链,返回最终 URL(小红书 xsec_token 在最终地址的 query 里)。"""
    current = url
    for _ in range(max_hops):
        req = urllib.request.Request(current, headers={"User-Agent": _UA})
        opener = urllib.request.build_opener(_NoRedirect)
        try:
            r = opener.open(req, timeout=15)
            r.close()
            return current  # 无重定向,原样返回
        except urllib.error.HTTPError as e:
            loc = e.headers.get("Location")
            e.close()
            if not loc:
                return current
            current = urllib.parse.urljoin(current, loc)
        except Exception:
            return current
    return current


class _NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


# ---------- 口径规则(与 bridge.py 同步) ----------

def dy_clean_image_url(u):
    if not u:
        return ""
    if u.startswith("//"):
        u = "https:" + u
    return u.split("?")[0]


def dy_pick_images(images):
    out = []
    for img in images:
        lst = [u if u.startswith("http") else "https:" + u
               for u in (img.get("url_list") or []) if u]
        if not lst:
            continue
        out.append({
            "url": dy_clean_image_url(lst[-1]),
            "width": img.get("width") or 0,
            "height": img.get("height") or 0,
            "live": bool(img.get("video")),
        })
    return out


def xhs_image_token(u):
    """urlDefault → 图片 token:CDN path 尾段,去 !样式 后缀。"""
    if not u:
        return ""
    return "/".join(u.split("/")[5:]).split("!")[0]


def xhs_image_url(token):
    return f"https://sns-img-bd.xhscdn.com/{token}" if token else ""


# ---------- 抖音通道 ----------

def probe_douyin(url, proxy=""):
    final = follow_redirects(url)
    vid = (re.search(r"/(?:video|note)/(\d+)", final)
           or re.search(r"modal_id=(\d+)", final))
    if not vid:
        return {"ok": False, "error": f"短链里没有作品 id: {final}"}
    vid = vid.group(1)

    # 匿名分享页通道(免 cookie)
    page = f"https://www.iesdouyin.com/share/note/{vid}/"
    try:
        body = http_get(page, referer="https://www.douyin.com/", proxy=proxy).read().decode("utf-8", "ignore")
        m = re.search(r"window\._ROUTER_DATA\s*=\s*(\{.*?\})\s*</script>", body, re.S)
        if not m:
            return {"ok": False, "error": "分享页没有 _ROUTER_DATA", "page": page,
                    "html_head": body[:300]}
        data = json.loads(m.group(1))
        loader = data.get("loaderData") or {}
        note = (loader.get("note_data_") or {}).get("noteInfo", {}).get("note") \
            or (loader.get("video_data_") or {}).get("itemInfo", {}).get("item")
        if not note:
            return {"ok": False, "error": "loaderData 里没有 note/item",
                    "loader_keys": list(loader.keys())}
        images = dy_pick_images(note.get("images") or [])
        if not images:
            return {"ok": False, "error": "这个作品不是图集(无 images)", "page": page}
        return {"ok": True, "channel": "share_note", "id": vid, "page": page,
                "title": (note.get("desc") or "").strip()[:60],
                "uploader": (note.get("author") or {}).get("nickname") or "",
                "n_images": len(images),
                "images_head": images[:3]}
    except Exception as e:  # noqa: BLE001
        return {"ok": False, "error": f"{type(e).__name__}: {e}", "page": page}


# ---------- 小红书通道 ----------

def probe_xhs(url, proxy=""):
    final = follow_redirects(url)
    # 登录墙重定向:从 redirectPath 还原带 xsec_token 的原始地址
    if "/login?" in final:
        qs = urllib.parse.parse_qs(urllib.parse.urlparse(final).query)
        inner = (qs.get("redirectPath") or [None])[0]
        if inner:
            final = inner
    note_id = (re.search(r"/explore/(\w+)", final)
               or re.search(r"/discovery/item/(\w+)", final)
               or re.search(r"/source/(\w+)", final))
    if not note_id:
        return {"ok": False, "error": f"最终地址里没有笔记 id: {final}"}
    note_id = note_id.group(1)

    page = final
    if "xsec_token" not in page:
        page = f"https://www.xiaohongshu.com/explore/{note_id}"
    elif "/explore/" not in page:
        q = urllib.parse.parse_qs(urllib.parse.urlparse(final).query)
        xsec = (q.get("xsec_token") or [""])[0]
        page = f"https://www.xiaohongshu.com/explore/{note_id}"
        if xsec:
            page += f"?xsec_token={urllib.parse.quote(xsec)}&xsec_source=app_share"
    try:
        # 笔记页必须移动 UA(桌面版 __INITIAL_STATE__ 不含笔记数据)
        body = http_get(page, referer="https://www.xiaohongshu.com/", proxy=proxy, ua=_XHS_UA).read().decode("utf-8", "ignore")
        m = re.search(r"window\.__INITIAL_STATE__\s*=\s*(\{.*?\})</script>", body, re.S)
        if not m:
            return {"ok": False, "error": "页面没有 __INITIAL_STATE__(可能登录墙)", "page": page,
                    "html_head": body[:300]}
        raw = re.sub(r"\bundefined\b", "null", m.group(1))
        data = json.loads(raw)
        note = ((data.get("noteData") or {}).get("data") or {}).get("noteData") or {}
        if not note:
            detail_map = ((data.get("note") or {}).get("noteDetailMap")) or {}
            entry = detail_map.get(note_id) or next(iter(detail_map.values()), None)
            note = (entry or {}).get("note") or {}
        if not note:
            return {"ok": False, "error": "页面结构里没有笔记数据", "page": page}
        ntype = note.get("type") or ""
        if ntype == "video":
            return {"ok": True, "type": "video", "id": note_id, "page": page,
                    "title": (note.get("title") or note.get("desc") or "")[:60]}
        image_list = note.get("imageList") or []
        tokens = []
        for img in image_list:
            token = img.get("fileId") or xhs_image_token(img.get("urlDefault") or "")
            if token:
                tokens.append({"token": token, "url": xhs_image_url(token),
                              "width": (img.get("width") or 0),
                              "height": (img.get("height") or 0)})
        if not tokens:
            return {"ok": False, "error": "imageList 空", "page": page,
                    "note_keys": list(note.keys())[:20]}
        # 验证第一张可下载且是原图
        head = urllib.request.Request(tokens[0]["url"], headers={"User-Agent": _UA})
        with urllib.request.urlopen(head, timeout=20) as r:
            img_bytes = r.read(120_000)
            size = r.headers.get("Content-Length") or len(img_bytes)
        user = note.get("user") or {}
        return {"ok": True, "type": "images", "id": note_id, "page": page,
                "note_type": ntype,
                "title": (note.get("title") or note.get("desc") or "")[:60],
                "uploader": user.get("nickName") or user.get("nickname") or "",
                "n_images": len(tokens),
                "images_head": tokens[:3],
                "first_download_ok": bool(img_bytes[:2] in (b"\xff\xd8", b"\x89P", b"RI")),
                "first_size": size}
    except Exception as e:  # noqa: BLE001
        return {"ok": False, "error": f"{type(e).__name__}: {e}", "page": page}


def detect(text):
    if "douyin.com" in text or "iesdouyin.com" in text:
        return "douyin"
    if "xiaohongshu.com" in text or "xhslink.com" in text or "xhslink.cn" in text:
        return "xhs"
    return ""


def extract_url(text):
    m = re.search(r"https?://[^\s，。,、】\]」』\"'）)]+", text, re.I)
    if m:
        return m.group(0)
    m = re.search(r"(?:v\.douyin\.com|xhslink\.com|xhslink\.cn)/[\w-]+/?", text, re.I)
    return ("https://" + m.group(0)) if m else ""


def main():
    args = sys.argv[1:]
    if not args:
        print(__doc__)
        return 1
    if args[0] == "--selftest":
        assert dy_clean_image_url("//p3.douyinpic.com/a/b.jpg?watermark=1") == "https://p3.douyinpic.com/a/b.jpg"
        assert xhs_image_token("https://sns-webpic-qc.xhscdn.com/202511/abc/1040g00831abc!nd_dft_5") == "1040g00831abc"
        assert xhs_image_url("tok") == "https://sns-img-bd.xhscdn.com/tok"
        assert detect("看看 https://v.douyin.com/iRNBho6u/") == "douyin"
        assert extract_url("9jTwMZx4/ R@k.PX 08/31") == ""
        print("[PASS] selftest")
        return 0
    proxy = ""
    if "--proxy" in args:
        i = args.index("--proxy")
        proxy = f"http://{args[i + 1]}"
        args = args[:i] + args[i + 2:]
    text = args[0]
    url = extract_url(text)
    if not url:
        print("没提取到链接")
        return 1
    platform = detect(url)
    if not platform:
        print(f"不支持的链接: {url}")
        return 1
    result = probe_douyin(url, proxy) if platform == "douyin" else probe_xhs(url, proxy)
    result["platform"] = platform
    result["input"] = url
    print(json.dumps(result, ensure_ascii=False, indent=2))
    with open("tools/probe_images.json", "w", encoding="utf-8") as f:
        json.dump(result, f, ensure_ascii=False, indent=2)
    return 0 if result.get("ok") else 1


if __name__ == "__main__":
    sys.exit(main())
