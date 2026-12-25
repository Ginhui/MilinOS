# MilinOS 米粒

**简体中文** · [English](README.en.md)

**让安卓平板也能运行桌面版 Blender 和 Krita。**

[先检查我的平板](device-check/README.md) · [看看控制台源码](console-android/) · [自己编译](BUILD.md) · [支持朝花社](SPONSORS.md) · [爱发电](https://ifdian.net/a/Jahua?tab=home) · [小红书](https://www.xiaohongshu.com/user/profile/6724155b000000001d02e858) · [适配教程](porting/README.md)

**[下载米粒控制台 1.0.1（APK）](https://github.com/Ginhui/MilinOS/releases/download/v1.0.1/MilinConsole.apk)** · [安装与反馈](INSTALL.md) · [查看发布版本](https://github.com/Ginhui/MilinOS/releases)

**控制台 1.0.1** 修复部分新机因 DRM 权限导致的桌面黑屏，默认在窗口最大化时隐藏系统标题栏。已装正式版的用户请保存工作、关闭桌面、覆盖安装 APK，再点「启动桌面」。无需重下系统分卷。

> **1.0 先行版** 目前仅适配 小米平板 9 Pro Max（xiaomipad9promax）。体检无需 Root，安装桌面需要 KernelSU。可下载的版本请看 Releases，试用前请先备份重要文件。

**现在可以开始为其他平板适配米粒了。** [下载公开源码和适配 SDK](https://github.com/Ginhui/MilinOS/archive/refs/heads/main.zip)，按[教程把资料交给你的 AI](porting/README.md#ai-porting)，让它对比机型差异、生成候选配置并起草适配补丁。

[![米粒桌面全景，文件管理器、日历和随手记同时打开](assets/screenshots/desktop.jpg)](assets/screenshots/desktop.jpg)

*截图来自开发设备，图中应用不代表全部预装。点击任意截图可查看原图。*

## 如果出门只带一台平板

假设明天要交一份建筑设计作业。你在路上想到一个新方案，先在朝花空间的白板上勾出轮廓。到了教室，接上键盘和鼠标，在 Blender 里转动模型，看看从街角望过去，屋顶会不会挡住后面的山。再把视图放进 Krita，画上树影和行人。

这期间，如果同学发来一张现场照片，从屏幕底部上滑就能回到安卓。看完照片，再切回来接着画。

这就是我们做 MilinOS 的起点。平板已经有一块好屏幕、一支笔和一颗很快的芯片。我们想让你带着它出门时，也能带上平时在电脑上用的工具。

| 朝花空间 · 营造美术馆 | Blender · 材质预览 |
| :---: | :---: |
| [![营造中带尺寸标注和圆形天窗的美术馆](assets/screenshots/architecture.jpg)](assets/screenshots/architecture.jpg) | [![Blender 中文界面中的材质预览和属性面板](assets/screenshots/blender.jpg)](assets/screenshots/blender.jpg) |

## 在平板上怎么用？

| 你想做的事 | 在 MilinOS 里 |
| --- | --- |
| 摆开参考资料 | 把两个窗口并排放，边看参考图边改方案。没有鼠标时，可以用手指拖动普通文件窗口的边缘调大小。 |
| 从一堆作品里找文件 | 文件管理器用网格展示图片、视频、Krita 画稿和 Blender 模型的缩略图。长按可以多选。 |
| 看模型或画细节 | 在性能中心切换均衡和清晰档。转动模型时优先考虑流畅度，检查细线和小字时再切回清晰。 |
| 临时改几个字 | 用中文输入法和悬浮键盘，也可以接上实体键盘继续工作。 |

左边读《平板上的图形学》，右边用笔记下想法、画出示意图。

[![朝花空间左侧阅读图层与合成章节，右侧手写笔记和几何图形](assets/screenshots/reading.jpg)](assets/screenshots/reading.jpg)

具体预装内容以发布清单为准。WPS Office、Chrome、VS Code 和 Codex 客户端需自行安装。

## 平板是怎么跑起来的？

桌面和应用都在平板本机运行，不需要另一台电脑在远处开着机。米粒控制台负责在安卓上启动和管理 Linux 环境。Linux 应用在里面运行，窗口画面显示在平板上，触摸、键盘和鼠标操作再传回应用。

画图和建模时，适配过的应用可以通过图形接口调用平板自己的 Mali GPU。不同设备的驱动和系统环境有差异，所以即使芯片相同，也要分别确认能否运行。

## 我的平板能用吗？

先在安卓的「设置 → 关于平板」里查看型号。想做兼容性初筛，可以在 Windows 电脑上按下面三步操作。

1. 获取独立体检包 `MilinOS-DeviceCheck-v1.0.zip` 并完整解压，打开里面的 `device-check` 文件夹。也可以直接使用源码包里的同名目录。
2. 按[设备体检指南](device-check/README.md)准备 ADB。体检包不附带 ADB。用 USB 连接平板，在平板上允许 USB 调试。
3. 双击 `DeviceCheck.cmd`，点击「开始体检」。如果没有自动找到 ADB，请点「选择 adb.exe」手动指定。

体检无需 Root。通过初筛不代表已经完成适配，分享报告前请先检查内容。

**安装前请把重要文件备份到平板以外。** 更新米粒控制台 APK 只会更新安卓端的管理工具。更换 Linux 环境可能覆盖同名设置和桌面布局，部分自行安装的软件也需要重装。

## 这次开源了什么？

- [设备体检工具](device-check/) · 查看兼容性检查项目，了解怎样为新机型补充适配信息。
- [米粒输入](milin-input/README.md) · 查看三指鼠标、触控手势和分离式悬浮键盘的实现与构建方法。
- [米粒控制台](console-android/) · 查看安卓端如何检查环境、下载和校验安装文件、管理桌面启动。

  **语言选项预览**  控制台界面支持简体中文和英文。桌面首次启动时可选择简体中文、繁體中文、English 或日本語。以后可在桌面「系统设置 → 快速设置 → 桌面语言」中修改，保存工作并重启桌面后生效。部分应用有独立的语言设置，繁体中文和日语翻译仍不完整。

- [设备端安装脚本](console-android/assets/milinos-install.sh) · 查看安装、备份和失败回退的具体步骤。

跟着[构建指南](BUILD.md)可以编译控制台 APK。安装完整桌面还需要配套的发布清单和系统文件，源码压缩包不能直接当作安装包使用。

## 一起适配更多平板

[下载机型适配 SDK（ZIP，48 KiB）](https://github.com/Ginhui/MilinOS/raw/refs/heads/main/porting/MilinOS-Port-SDK.zip) · [阅读适配教程](porting/README.md)

想让米粒支持你的平板？先用 ADB 读取机型和固件信息，生成候选配置。已有可运行的 Linux 桌面时，还可以检查显示缓冲区共享和多指触控。生成配置不会改变安装器的支持范围。

欢迎在 Issues 里告诉我们你的设备型号、安卓版本、操作步骤，以及在哪一步遇到了什么情况。如果附上截图或日志，请先遮住设备序列号、账号和私人文件名。

[设备体检与控制台 · Apache-2.0](LICENSE) · [米粒输入 · GPL-3.0-only](milin-input/LICENSE) · [第三方说明](THIRD_PARTY_NOTICES.md)

## Star 增长曲线

[![Star 增长曲线](https://raw.githubusercontent.com/Ginhui/MilinOS/star-history/chart.svg)](https://github.com/Ginhui/MilinOS/blob/star-history/stars.csv)

自 2026 年 12 月 21 日起，曲线和 CSV 每三天记录一次实际 Star 总数。曲线显示最近 30 天，时间为 UTC，缺测留空。 [CSV](https://github.com/Ginhui/MilinOS/blob/star-history/stars.csv)
