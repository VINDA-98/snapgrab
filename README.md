# 闪抓 SnapGrab

> 分享链接，随手抓取 —— 安卓端视频下载器

[![Release](https://img.shields.io/github/v/release/VINDA-98/snapgrab)](https://github.com/VINDA-98/snapgrab/releases)
[![License](https://img.shields.io/badge/license-MIT-green.svg)](LICENSE)
[![Platform](https://img.shields.io/badge/platform-Android%208.0%2B-blue.svg)]()

在抖音、B站刷到想存的视频？点分享、选「闪抓」，直接存进手机。不用登录、不用注册，App 也没有自己的服务器——链接解析和下载都在你手机上完成。

## 支持平台

| 平台 | 内容 | 说明 |
|---|---|---|
| 抖音 | 视频 / 图集 | 内置解析器：短链逐跳跟随 + 纯接口通道；图集**无水印**原图 |
| 哔哩哔哩 | 视频 / 音频 | yt-dlp |
| 小红书 | 视频 / 图集 | 视频 yt-dlp；图集**无水印**原图（实况图片存静态帧） |
| 微博 | 视频 | yt-dlp |
| X (Twitter) | 视频 | yt-dlp |
| 快手 | — | 规划中 |

图集保存：解析出图文作品后勾选「保存全部」，图片直接进系统相册的「闪抓」文件夹。

## 下载安装

1. 到 [Releases](https://github.com/VINDA-98/snapgrab/releases) 下载最新的 `snapgrab-v{版本}.apk`
2. 安装时允许「安装未知来源应用」
3. 系统要求：Android 8.0（API 26）及以上，arm64 设备

## 使用方法

1. 在抖音 / B站 / 小红书里，对想保存的视频点「分享」
2. 分享面板里选「闪抓」（也可以打开闪抓直接粘贴链接）
3. 等解析完成，选想要的画质，点下载
4. 下载完成后在系统相册里就能看到

## 工作原理

- **界面**：Kotlin + Jetpack Compose，iOS 风格设计系统
- **解析**：[Chaquopy](https://chaquo.com/chaquopy/) 内嵌 Python 3.13 运行时，以库方式调用 [yt-dlp](https://github.com/yt-dlp/yt-dlp)
- **抖音**：平台反爬和接口变动频繁，yt-dlp 原生覆盖不稳定，因此内置专用解析——WebView 铸造身份 cookie、走 iesdouyin 分享页接口、分享短链手动逐跳跟随（≤5 跳）
- **处理**：内置 FFmpeg，负责音视频流合并与格式转换

## 从源码构建

环境要求：JDK 17、Android SDK（compileSdk 36）、本机 Python 3.13（Chaquopy 的 buildPython 与之一致即可）。

```bash
gradlew.bat assembleDebug
```

> **注意：本仓库不含 FFmpeg 二进制文件**。构建前请自备以下文件放入 `app/src/main/jniLibs/`：
>
> | 目录 | 需要的文件 |
> |---|---|
> | `arm64-v8a/` | `libffmpeg.so`、`libffprobe.so`、`libffmpeg.zip.so`、`libc++_shared.so` |
> | `x86_64/`（模拟器用） | 同上 |
>
> 可从 [ffmpeg-kit](https://github.com/Arlib/ffmpeg-kit) 等发行版获取或自行交叉编译。App 运行时会把它们解压到 `nativeLibraryDir` 后以命令行方式调用，所以需要完整 FFmpeg 可执行文件而非仅 so 库。缺省时项目可编译通过，但下载功能不可用。

## 项目结构

```
snapgrab/
├── app/src/main/java/com/vinda98/ytdlp/   Kotlin 源码
│   ├── DouyinCapture.kt      抖音身份铸造（WebView cookie）
│   ├── YtdlpEngine.kt        yt-dlp 桥接与解析调度
│   ├── AppStore.kt           应用状态与下载流程
│   ├── MainActivity.kt       分享链接入口
│   └── ui/                   Compose 界面组件
├── app/src/main/python/       内嵌 Python
│   ├── bridge.py             Kotlin ↔ Python 桥
│   └── dy/                   抖音签名与接口模块
├── app/src/main/jniLibs/      FFmpeg 二进制（不入库，见上文）
├── design/mockups/            UI 设计稿（index.html 浏览器打开）
├── design-system/             设计系统文档（色彩 / 字体 / 组件规范）
└── tools/                     平台链接探针脚本与实测数据
```

## 免责声明

本项目仅供学习交流与个人内容备份。请仅下载你有权访问的内容，遵守各平台服务条款，尊重创作者的合法权益。因使用本工具产生的任何问题由使用者自行承担。

## License

[MIT](LICENSE)
