# MilinOS 机型适配开发包

[English](README.en.md) · [下载 SDK（ZIP，48 KiB）](https://github.com/Ginhui/MilinOS/raw/refs/heads/main/porting/MilinOS-Port-SDK.zip)

解压后进入 `milin-sdk` 目录。压缩包的 SHA-256 为 `1a3e56ae86a58aae0bd620d7b6ee78a5b748f3b2db3bdd92e917f7dc334e4fc7`。

本包对接米粒正式桌面使用的 Anland 协议。可独立编译接口测试、生成候选设备资料并验证已有运行环境。参考机型为小米平板 9 Pro Max（xiaomipad9promax）。适配包本身不会修改安装器或系统驱动。

<a id="ai-porting"></a>

## 让 AI 帮你适配新机型

1. [下载公开源码 ZIP](https://github.com/Ginhui/MilinOS/archive/refs/heads/main.zip) 并解压。再解压项目里的 `porting/MilinOS-Port-SDK.zip`，让编程助手打开整个项目目录，这样它就能同时读取源码和 SDK。
2. 按下方步骤生成目标平板的 `device.txt`。先检查内容，去掉个人标识，再把报告和公开文件交给 AI。
3. 复制下面这段话给 AI。

> 请帮我把米粒适配到 device.txt 描述的平板。先阅读适配教程、SDK 头文件、参考机型配置和控制台安装检查。列出架构、固件、图形驱动和输入方面的差异，标明还缺哪些资料。如果设备符合条件且结果为 unprofiled，请生成候选配置并验证匹配。给出公开组件的适配补丁草案，单列需要维护者配合的改动。提供实机测试命令、预期结果和回退步骤。保留安装器检查，先不要安装。

配置匹配只说明采集到的设备信息与新记录一致。米粒 1.0 目前仅支持小米平板 9 Pro Max。其他机型仍需在目标设备上验证 GPU 输出、桌面启动和触控。

## 提交一台新设备

在新目录解压，在有 ADB 和 Python 3.9+ 的开发机上使用 POSIX shell。只连接目标设备。

    sha256sum -c SHA256SUMS
    adb shell -T sh -s < device.sh > device.txt
    python3 portability/profiles.py device.txt
    python3 -m unittest discover -s portability

只有 unprofiled 且属性完整的 ARM64 设备才进入候选步骤。将 demo-board-os1 替换为独立标识。

    python3 candidate.py device.txt demo-board-os1 local.json
    python3 portability/profiles.py device.txt --profiles local.json

local.json 是离线评审清单，包含参考机型。请在 [Issues](https://github.com/Ginhui/MilinOS/issues) 中只提交新增记录、系统版本、驱动名与版本、分辨率和测试结果。匹配成功不能证明可运行。请勿上传私有驱动、用户文件、设备序列号或签名材料。

## 适配显示和触摸

在 Linux 上安装 GCC、G++、pkg-config、Qt 6 Widgets 开发包。使用独立目录和普通用户。

    sh check.sh
    sh build.sh
    QT_QPA_PLATFORM=wayland ./touch-check 2>events.log

check.sh 独立编译三份实机协议头，检查关键消息编号、结构长度、触点 ID 偏移与字节序。各端使用 include 对应子目录。公开声明的实现由相应组件提供，不能将头文件单独链接为桌面。

- Android 消费端通过 set_screen_info、push_dmabufs 和 select_dmabuf 描述屏幕和缓冲槽位。按设备核对 gralloc 句柄、格式、stride、方向和同步栅栏。不能跨进程直接复用 FD 数字。
- 生产端用 anland_device_get_fb 取得槽位，按设备能力选择 EGLImage 导入方式，通过 anland_device_set_render_fence 等完成同步。先验证 SDR，再测旋转、分辨率切换和休眠恢复。
- 触摸使用 push_input_event，类型 1 携带动作、坐标和触点 ID，类型 6 提交一帧。核对物理到逻辑坐标映射。测试窗只记录事件计数，150 秒自动关闭。测试单指拖动、双指、三指和五指，取消后再次点击。检查 active 和 errors 最终归零。系统或 KWin 可能接管同步三指手势，可先按住一指半秒再加入另两指做对照。

已有桌面时，在能读取相关 fdinfo 的容器命名空间执行下面的只读命令。layer 是 Android dumpsys SurfaceFlinger --list 中消费端 SurfaceView 的十六进制前缀。依次传入 KWin、Android 消费端、SurfaceFlinger 的进程号。

    python3 buffers.py "$layer" "$kwin_pid" "$consumer_pid" "$sf_pid"

三次核对生产端输出池在另两端是否具有相同 inode 和字节数。缺少权限或驱动未导出名称时无法判定。共享输出池不能证明所有渲染阶段无复制。

## 组件与许可

协议头来自 [Anland](https://github.com/SuperTurtleDev/anland/tree/715e8e08c246d0f1808a39c3d2d27e53d9ea8a30) 的米粒适配版本，保留上游许可，见 include/ANLAND-LICENSE。abi.c 和 check.sh 使用 GPL-3.0-only。独立设备工具、机型示例及触控诊断工具拟采用 Apache-2.0。配套组件及对应源码参见 [MilinOS Releases](https://github.com/Ginhui/MilinOS/releases)，各自许可不变。
