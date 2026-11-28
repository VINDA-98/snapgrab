# 闪抓 SnapGrab — Design System MASTER.md

> **状态**：v1.0 · M0 定稿（基于用户已批准方案）
> **风格**：iOS-flavored Minimal —— Minimalism & Swiss Style 打底 + Glassmorphism 毛玻璃层
> **目标平台**：Android（Jetpack Compose 实现）· 界面语言中文优先（预留 i18n）
> **数据来源**：ui-ux-pro-max 检索（工具类 → Minimalism & Swiss；"iOS 毛玻璃" → Glassmorphism；
> 深色模式 token 参考 Modern Dark Cinema）。skill 自动匹配的"社交媒体玫红"方向已被用户否决。

---

## 1. 色彩 token

全部通过 Material3 `colorScheme` 语义角色承载，**禁止在组件里硬编码 hex**。

### 浅色主题

| 语义 token | 值 | Compose colorScheme 映射 |
|---|---|---|
| `bg.grouped`（页面背景） | `#F2F2F7` | `background` / `surface` |
| `card`（分组卡片/列表容器） | `#FFFFFF` | `surfaceContainerLowest` |
| `label`（主文字） | `#000000` | `onSurface` |
| `label.secondary` | `rgba(60,60,67,0.60)` | `onSurfaceVariant` |
| `label.tertiary` | `rgba(60,60,67,0.28)` | `outline` |
| `accent`（强调/主按钮） | `#007AFF` | `primary` |
| `on.accent` | `#FFFFFF` | `onPrimary` |
| `separator` | `rgba(0,0,0,0.12)` | `outlineVariant` |
| `fill`（次级底/输入框底） | `rgba(120,120,128,0.16)` | `surfaceContainerHighest` |
| `glass`（毛玻璃面） | `rgba(255,255,255,0.72)` + blur 20 | `surfaceContainer` (translucent) |
| `danger` | `#FF3B30` | `error` |
| `success` | `#34C759` | 自定义 `SuccessColor` |
| `tint.bg`（强调色淡底） | `rgba(0,122,255,0.10)` | `primaryContainer` 近似 |

### 深色主题

| 语义 token | 值 |
|---|---|
| `bg.grouped` | `#050506`（层黑，禁用纯 #000000 防 OLED smear） |
| `card` | `#0A0A0C`，描边 `rgba(255,255,255,0.08)` |
| `label` | `#EDEDEF` |
| `label.secondary` | `rgba(235,235,245,0.60)` |
| `label.tertiary` | `rgba(235,235,245,0.30)` |
| `accent` | `#0A84FF` |
| `separator` | `rgba(255,255,255,0.08)` |
| `fill` | `rgba(120,120,128,0.24)` |
| `glass` | `rgba(12,12,14,0.62)` + blur 20 |
| `danger` | `#FF453A` |
| `success` | `#30D158` |
| `tint.bg` | `rgba(10,132,255,0.14)` |

**对比度要求**：两种主题下正文对背景 ≥ 4.5:1；大字/图标 ≥ 3:1。分隔线两种主题下均可辨。

## 2. 字体与排版

- 字体：**Inter**（SF Pro 最佳开源替代；中文回退 PingFang SC / MiSans / HarmonyOS Sans / Microsoft YaHei）
- 数字一律 `fontFeatureSettings = "tnum"`（tabular figures），进度/速度/大小才不会跳动
- 字阶（iOS 映射）：

| 层级 | 字号 | 字重 | 用途 |
|---|---|---|---|
| Large Title | 34sp | 700（letterSpacing −0.5%） | 每屏顶部大标题 |
| Title | 22sp | 700 | 区块标题 |
| Body | 17sp | 400/500 | 列表主文本、按钮 |
| Secondary | 15sp | 600 | 卡片标题 |
| Footnote | 13sp | 400/600 | 辅助信息、分组头 |
| Caption | 12sp | 500 | 徽章、时长、大小 |

规则：全部走 `MaterialTheme.typography` token；标题行高 1.1-1.2，正文 1.45-1.6。

## 3. 形状 / 间距 / 安全区

- 圆角：卡片 16dp · 按钮全圆 pill · BottomSheet 顶角 20dp · 缩略图 8dp
- 间距节奏：**8dp 网格**（4dp 仅用于图标内隙）；列表行水平内边距 16dp；页面左右 16dp
- 触控目标 ≥ **48dp**（Android 基线；视觉上可更小但热区扩大，对齐 iOS 44pt 手感）
- 系统条避让：状态栏/导航条/手势条 insets 全程尊重；TabBar 与底部 CTA 都不越过手势区

## 4. 动效

| 项 | 规格 |
|---|---|
| 按压反馈 | scale 0.97 → 1.0，spring（dampingRatio ≈ 0.8, stiffness ≈ 400） |
| Sheet 出入 | spring 滑入滑出 + scrim 淡入；退出比进入快 |
| 时长上限 | 200-300ms（普通转场）；弹性动效除外 |
| 缓动 | `Expo.out` 风格（ cubic-bezier(0.16,1,0.3,1)）用于非弹性位移 |
| 触感 | 主按钮、下载开始/完成、开关切换触发 haptic |
| 减弱动效 | 尊重系统"减弱动态效果"，全部转场退化为淡入淡出 |

## 5. 组件语言（全部 Compose 自绘，不复用 Material 默认外观）

| 组件 | iOS 特征 |
|---|---|
| 大标题导航栏 | 滚动时收缩为居中小标题 + 毛玻璃底 |
| 底部 TabBar | 毛玻璃 + 0.5dp 细分隔线，≤5 项，Lucide 线性图标（统一 stroke 2、24dp） |
| BottomSheet | grabber 把手 36×5、拖拽手势、背景 scrim |
| 分组列表 | Inset Grouped：白/层黑卡片 radius 16，行高 ≥44dp，分隔线左缩进 16dp |
| 开关 | iOS Switch（31×51、绿色 on） |
| 分段控件 | iOS SegmentedControl（fill 底 + 浮起活动段） |
| 进度 | 4dp 细圆角条（accent 色），完成态绿色对勾圆 |
| 图标纪律 | 单一图标家族（Lucide）、同 stroke 宽度、禁 emoji 当图标 |

## 6. 页面结构（v1 · 4 Tab）

1. **首页·下载**：Large Title + 粘贴链接输入条（剪贴板自动识别 tip 卡）+ 站点快捷 chips + 最近解析分组列表（缩略图/标题/站点徽章/时长 + 快捷下载圆钮）
2. **任务**：进行中（细进度条、速度、剩余时间、暂停/取消圆钮）+ 已完成（分享/删除）
3. **媒体库**：SegmentedControl 视频/音频 + 2 列网格卡片（缩略图、标题两行截断、大小/时长、⋮ 操作）
4. **设置**：iOS 分组列表 —— 外观（跟随系统/浅/深）、默认清晰度、下载目录、同时下载数、代理开关、yt-dlp 版本+检查更新、关于
5. **格式选择**（BottomSheet）：视频预览（缩略图+标题+作者）→ 视频/音频/字幕 SegmentedControl → 清晰度单选列表（含体积标注）→ 字幕 chips → 底部主 CTA「下载 · 体积」

## 7. Do / Don't

**Do**：语义 token 全覆盖 · 毛玻璃只用于悬浮面（导航/TabBar/Sheet）· 按压态必有反馈 · 深浅两套一起交付
**Don't**：硬编码色值 · emoji 当图标 · Material 默认 FAB/默认按钮外形 · 纯 #000000 大面积背景 · 深浅色值互抄 · 触控目标 < 48dp

## 8. 无障碍基线（交付前逐项过）

- [ ] 正文对比度双主题 ≥4.5:1；分隔线可辨
- [ ] 图标按钮全部有 contentDescription / aria
- [ ] 装饰性图标从无障碍树隐藏
- [ ] 支持动态字号不破版；支持减弱动效
- [ ] 手势操作（Sheet 拖拽）有按钮替代
- [ ] 读屏焦点顺序 = 视觉顺序
