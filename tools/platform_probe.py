"""平台链接实测:验证 URL 清洗与各站点解析/格式可用性(与 bridge.py 同一套逻辑)。"""
import json
import re
import sys

URL_RE = re.compile(r"https?://[^\s，。,、】\]」』\"'）)]+", re.I)
BARE_RE = re.compile(r"(?:https?://)?(?:v\.douyin\.com|v\.kuaishou\.com|xhslink\.com)/[\w-]+/?", re.I)


def clean_url(text: str) -> str | None:
    """从 App 分享文本中提取真实链接(分享文案带 emoji、中文、多段)。"""
    m = URL_RE.search(text) or BARE_RE.search(text)
    if not m:
        return None
    u = m.group(0)
    if not u.lower().startswith("http"):
        u = "https://" + u
    if "v.douyin.com" in u:
        u = u.rstrip("/") + "/"  # 抖音短链必须以 / 结尾
    return u


CASES = [
    # (分享文本样例, 期望提取出的链接)
    ("7.42 pWt:/ 复制打开抖音,看看【xxx的作品】一起看日落! https://v.douyin.com/iRNBho6u/ 复制此链接,打开Dou音搜索,直接观看视频!", "https://v.douyin.com/iRNBho6u/"),
    ("https://www.bilibili.com/video/BV1GJ411x7h7?share_source=copy_web&vd_source=abc 【官方MV】Never Gonna Give You Up", "https://www.bilibili.com/video/BV1GJ411x7h7?share_source=copy_web&vd_source=abc"),
    ("看看这个视频 https://xhslink.com/a/AbCdEfG, 小红书真好看", "https://xhslink.com/a/AbCdEfG"),
    ("9jTwMZx4/ R@k.PX :8pm ZMW:/ 08/31", None),  # 乱码不应误提取
]

ok = True
for text, want in CASES:
    got = clean_url(text)
    status = "PASS" if got == want else "FAIL"
    if got != want:
        ok = False
    print(f"[{status}] clean_url: {text[:24]}... -> {got!r}")

PROBE = json.loads(sys.argv[1]) if len(sys.argv) > 1 else []
results = {}
import yt_dlp

def probe(name, url, proxy=None):
    opts = {
        "quiet": True, "no_warnings": True, "noplaylist": True, "skip_download": True,
        "socket_timeout": 15,
    }
    if proxy:
        opts["proxy"] = proxy
    try:
        with yt_dlp.YoutubeDL(opts) as ydl:
            info = ydl.extract_info(url, download=False)
        fmts = info.get("formats") or []
        heights = sorted({f.get("height") for f in fmts if f.get("height")})
        premerged = [
            f for f in fmts
            if f.get("vcodec") not in (None, "none") and f.get("acodec") not in (None, "none")
        ]
        pre_h = sorted({f.get("height") for f in premerged if f.get("height")})
        results[name] = {
            "ok": True, "title": (info.get("title") or "")[:30],
            "uploader": info.get("uploader") or info.get("channel") or "",
            "duration": info.get("duration"),
            "heights": heights, "premerged_heights": pre_h,
            "n_formats": len(fmts),
            "subs": sorted(list((info.get("subtitles") or {}).keys()))[:6],
        }
        print(f"[PASS] {name}: {results[name]['title']} heights={heights} 预合并={pre_h}")
    except Exception as e:  # noqa: BLE001
        results[name] = {"ok": False, "error": f"{type(e).__name__}: {e}"[:160]}
        print(f"[FAIL] {name}: {results[name]['error']}")

for item in PROBE:
    probe(item["name"], item["url"], item.get("proxy"))

with open(sys.argv[2] if len(sys.argv) > 2 else "probe_result.json", "w", encoding="utf-8") as f:
    json.dump({"clean_ok": ok, "probes": results}, f, ensure_ascii=False, indent=2)
print("DONE ok=" + str(ok))
