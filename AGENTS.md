# 闪抓 SnapGrab（yt-dlp 安卓下载器）— 项目指令

## 项目
- Android 原生下载器，基于 yt-dlp（Chaquopy Python 桥接，JSON 通信）+ FFmpeg
- Kotlin + Jetpack Compose；包名 `com.vinda98.ytdlp`（历史包名，保留不动）
- 仓库：`VINDA-98/snapgrab`（公开）；当前版本 v0.3.0（versionCode 9）
- APK 产物命名：`snapgrab-v{版本}.apk`，发布到 GitHub Releases，不入仓库

## 常用命令
- 构建 APK：`gradlew.bat assembleDebug` / `assembleRelease`
- 链接解析探针：`python tools/platform_probe.py`、`python tools/douyin_probe.py`、图集 `python tools/images_probe.py "<分享文本>"`（`tools/` 下留有各平台探测结果 JSON，改解析逻辑前先看）

## 工作约定
1. UI 实现严格贴合 `design/mockups` 与 `design-system/` 的方案，还原度优先，不自创布局
2. 全部面向用户的文案：自然中文，去 AI 味
3. 交付 APK 前必须先在模拟器（MuMu）实装自测：能启动、能解析、能下载；基础功能不过关不出包
4. 平台解析分工：B站/小红书(视频)/微博/X 走 yt-dlp 原生；抖音视频走 cookie 纯接口通道，抖音/小红书图文走自写图集通道（bridge.py + DouyinCapture.parseNoteDetail 同口径）；快手未支持
5. 改解析逻辑后先用 `tools/` 探针脚本实测，通过后再打包
6. 图集口径（2026-11 实测固化）：抖音取 images[].url_list[-1] 且保留 query（douyinpic 靠 query 签名，去掉 403）；小红书笔记页必须移动 UA，数据在 noteData.data.noteData，短链落在 /login?redirectPath= 时从 redirectPath 还原带 xsec_token 的原始地址；新短链域 xhslink.cn 与 xhslink.com 等价

## 禁区
- 不动 `local.properties`、`android-sdk/`（仓库内置 SDK）、签名/密钥类文件
- 不引入新的重量级依赖，除非用户同意
