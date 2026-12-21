# 外部工具和组件来源

体检工具、机型模板、控制台和设备端安装脚本来自 MilinOS 项目，采用 [Apache-2.0](LICENSE)。独立目录 [milin-input](milin-input/) 采用 [GPL-3.0-only](milin-input/LICENSE)，根目录 Apache-2.0 许可不适用于该组件。构建脚本仅保留未签名构建流程。以下依赖由使用者另行准备，仓库不分发这些工具或其二进制文件。

| 用途 | 上游及获取入口 |
| --- | --- |
| 设备通信 | Google [Android SDK Platform-Tools](https://developer.android.com/tools/releases/platform-tools) 提供 adb |
| Windows 图形体检 | Windows 自带的 Windows PowerShell、.NET Windows Forms |
| 构建脚本 | Microsoft [PowerShell 7](https://github.com/PowerShell/PowerShell) |
| Java 编译 | JDK 17 的 javac，可使用 [OpenJDK](https://openjdk.org/projects/jdk/17/) |
| Android 编译和打包 | Google [Android SDK](https://developer.android.com/tools/sdkmanager) 的平台 API 与 [Build-Tools](https://developer.android.com/tools/releases/build-tools) |
| 设备端执行 | Android 系统的 Shell、系统命令、框架 API 和 org.json，无需额外 JSON 库。安装操作另需设备提供 su |
| 米粒输入的构建与运行 | 参见[依赖清单](milin-input/README.md)，包括 Qt 6、Wayland、Plasma Wayland 协议、LayerShellQt、KWin 和 Fcitx 5 |

各工具遵循上游各自的许可条款。本清单仅覆盖本仓库的工具源码，不覆盖外部系统载荷、桌面组件或预装应用。
