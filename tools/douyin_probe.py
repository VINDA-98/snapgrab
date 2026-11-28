"""抖音 iesdouyin 分享页提取方案实测(免签名)。"""
import json
import re
import urllib.request

UA_MOBILE = ("Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 "
             "(KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36")


def http_get(url, ua=UA_MOBILE, timeout=15):
    req = urllib.request.Request(url, headers={"User-Agent": ua})
    return urllib.request.urlopen(req, timeout=timeout)


def resolve_video_id(share_url):
    """短链 → 视频 id:跟随跳转,从最终 URL 或中间页提取。"""
    req = urllib.request.Request(share_url, headers={"User-Agent": UA_MOBILE})
    final = urllib.request.urlopen(req, timeout=15).geturl()
    print("最终 URL:", final[:120])
    m = (re.search(r"/video/(\d+)", final) or re.search(r"modal_id=(\d+)", final)
         or re.search(r"/(?:share/)?video/(\d+)", final))
    if m:
        return m.group(1)
    # 跳到中间验证页时,页面 HTML 里也常带 video id
    html = http_get(share_url).read().decode("utf-8", "ignore")
    m = re.search(r'"video_id["\s:]+(\d{15,})', html) or re.search(r"/video/(\d+)", html)
    return m.group(1) if m else None


def fetch_share_data(video_id):
    """iesdouyin 分享页,免签名,返回 item_list[0]。"""
    url = f"https://www.iesdouyin.com/share/video/{video_id}/"
    html = http_get(url).read().decode("utf-8", "ignore")
    m = re.search(r"window\._ROUTER_DATA\s*=\s*(\{.*?\})\s*</script>", html, re.S)
    if not m:
        m = re.search(r"_ROUTER_DATA\s*=\s*(\{.*?\});", html, re.S)
    if not m:
        print("router data 未找到, 页面前 500 字:", html[:500])
        return None
    data = json.loads(m.group(1))
    loader = data.get("loaderData", {})
    page = loader.get(f"video_(auto)/page") or loader.get(f"video_{video_id}/page") or {}
    return (page.get("videoInfoRes") or {}).get("item_list", [None])[0]


def probe(url):
    vid = resolve_video_id(url)
    print("video_id:", vid)
    if not vid:
        print("[FAIL] 拿不到 video id")
        return
    item = fetch_share_data(vid)
    if not item:
        print("[FAIL] 拿不到分享数据")
        return
    video = item.get("video") or {}
    play = (video.get("play_addr") or {})
    print("标题:", (item.get("desc") or "")[:40])
    print("作者:", item.get("author", {}).get("nickname"))
    print("时长(s):", item.get("duration") or video.get("duration"))
    print("清晰度档位:", [b.get("bit_rate") for b in video.get("bit_rate", [])])
    url_prefix = play.get("uri") or ""
    print("play uri:", url_prefix[:50])
    if play.get("url_list"):
        print("play url[0]:", play["url_list"][0][:100])
    rate = item.get("video_text") or ""
    print("video_text:", rate[:60])


probe("https://v.douyin.com/JV2WKMu/")
