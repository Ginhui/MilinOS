# 新机型体检与配置模板

脚本在 Android ADB shell 执行，不进 Linux 容器，不调用 su，也不会往平板写文件。需要开启 USB 调试并让电脑的 ADB 连上设备。

## Windows 图形版

保持目录结构，双击 DeviceCheck.cmd。连接平板并允许 USB 调试，点击「开始体检」，完成后点击「复制报告」。本包不附带 ADB：请使用电脑上已有的 Android Platform-Tools（官方下载：https://developer.android.com/tools/releases/platform-tools），程序会自动查找 PATH/Android SDK 中的 adb.exe，也可点击「选择 adb.exe」手动指定。

## 命令行

在 Windows PowerShell 中，从本目录执行：

    powershell.exe -NoProfile -STA -ExecutionPolicy Bypass -File .\DeviceCheck.ps1 -Check

该入口与图形版共用同一段代码，以 UTF-8 发送脚本。Windows PowerShell 5.1 的文本管道可能破坏中文，请直接运行上面的命令。若未找到 ADB，可在末尾加上 -AdbPath 并用双引号指定 adb.exe 的完整路径。

如果从 Linux 或 macOS 执行：

    adb shell -T sh -s < probe.sh

报告仅供本地检查，分享前请先检查内容。报告不收集账号、序列号、应用列表、网络地址或文件列表。shell_uid 是运行脚本的身份，su_visible 只表示命令是否可见。节点权限来自当前 shell，不能据此判断普通用户桌面能否访问设备，也不能据此确定硬件加速可用。

复制 device-template.json 为自己机型的配置。先填 identity 和物理分辨率，未知项保留 null。graphics.backend 和桌面缩放等实际验证后再填。verification 用于记录验收，不会因为检测到设备文件而自动通过。当前模板用于记录适配，安装器暂时不读取它。


报告顶部会直接给出适配初筛结果、判断依据和下一步。ARM64 且可见 Mali 设备或标准路径驱动库会建议继续测试。Mali 证据缺失时标为需要补查。只有报告明确缺少 arm64-v8a 时才提示当前 ARM64 版不适用。初筛不认证兼容性。

已验证组合先于初筛匹配。小米平板 9 Pro Max（xiaomipad9promax）在 Android 17、OS4.0 和内核 6.18.21-android17-5-g805aa6adea19-abogki565292102-4k 下显示「已支持」。其他组合进入初筛。

深入检查会通过 Android GPU 服务实际枚举 Vulkan 设备，列出与外部缓冲和同步相关的扩展，并读取系统公开的内核选项。扩展表示 Android 驱动声明支持，不能据此确认 Linux 应用实际导入缓冲。不可读时显示未知。
