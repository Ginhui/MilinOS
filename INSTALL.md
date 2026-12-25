# MilinOS 1.0 先行版安装指南

[English](#english)

**适用设备为小米平板 9 Pro Max（xiaomipad9promax），需要已配置的 KernelSU。** 首次体验前，请把重要文件备份到另一台设备。若已有米粒测试版，请先保留旧环境和数据，等候对应的迁移说明。

### 从正式版 1.0 升级到控制台 1.0.1

保存工作并关闭桌面，直接[下载 1.0.1](https://github.com/Ginhui/MilinOS/releases/download/v1.0.1/MilinConsole.apk) 覆盖安装，再点「启动桌面」。已装系统无需重新下载。遇到签名冲突请保留原应用和数据，测试签名不能直接覆盖为正式签名。

新装和升级共用同一启动流程。控制台仅为匹配的 1.0 会话脚本备份并更新，保留自定义版本。桌面使用隔离的 DRM 节点，安卓原节点权限保持不变。KWin 默认在窗口最大化时隐藏系统标题栏，保留用户已设置的偏好。应用自己绘制的标题栏可能仍会显示。

### 首次安装

1. 先运行 [MilinOS 设备体检工具](https://github.com/Ginhui/MilinOS/releases/tag/tools-v1.0)。体检无需 Root，通过仅代表符合已知条件。
2. 在平板上预留至少 13 GB 空间，接通电源。安装正式发布的 [MilinConsole.apk](https://github.com/Ginhui/MilinOS/releases/download/v1.0.1/MilinConsole.apk) 并打开。若控制台显示需要更多空间，以实际提示为准。
3. 在 KernelSU 中核对应用后授权。回到控制台，点「从 GitHub 下载安装包」。控制台会下载并校验约 3.13 GB 的文件，不用自行合并或解压。解包时进度可能停留较久，请保持供电和网络连接。
4. 安装后若停留在控制台，点「启动桌面」。离开前保存工作，再用「关闭桌面」结束桌面应用。控制台的中英文切换只改变控制台文字。

**123 云盘方式**　也可以在控制台打开 123 云盘，手动下载同一版本的 `support.tar.gz`、`rootfs.tar.gz.001` 和 `rootfs.tar.gz.002`。回到控制台选择本地分卷，三件一起选中，再点「一键安装并启动」。保持原文件名，无需自行解压或合并。请为本地下载额外预留约 3.13 GB。

**启动诊断**　若跳到 Anland 设置页，请刷新 KernelSU 应用列表并核对当前显示组件的授权。若已连接却黑屏，请附上本次启动的 `kw.log` 末尾几行。不要开放安卓设备节点的全局权限。

**遇到问题**　签名或显示组件冲突时先停止安装，保留旧版和数据。请勿自行卸载组件或删除容器目录。反馈时写明机型、系统版本、停止在哪一步和错误提示。请遮住序列号、账户和个人路径。

**测试范围**　小米平板 9 Pro Max 上已验证本地三件安装、修复后普通用户桌面出帧和最大化效果。1.0.1 更新逻辑已做隔离测试，尚未完整复测正式 APK 从公网下载到新机首次启动的全过程。

### 桌面语言与问题反馈

首次启动按提示选语言。之后在「系统设置 → 快速设置 → 桌面语言」修改，下次启动桌面生效。选择「跟随控制台」可恢复使用控制台里指定的桌面语言。繁体和日语为部分翻译。

[提交反馈](https://github.com/Ginhui/MilinOS/issues)时请附机型、安卓版本、出错步骤、预期与实际结果，说明重试或退出后是否恢复。请勿上传含个人信息的完整日志。

## English

**This early release targets the Xiaomi Pad 9 Pro Max (xiaomipad9promax) with KernelSU already configured.** Back up important files to another device. If you have a test build, keep your installation and data until migration instructions are available.

### Upgrade from the official 1.0 console

Save your work, close the desktop, install [Console 1.0.1](https://github.com/Ginhui/MilinOS/releases/download/v1.0.1/MilinConsole.apk) over the existing app and start the desktop. No system download is needed. If signatures conflict, keep the app and its data. A test build cannot be updated in place with a different signing key.

On cold start, the console backs up and updates recognized 1.0 session scripts only. Custom scripts are preserved. A private DRM device leaves Android device permissions unchanged. Maximized windows hide KWin title bars by default. Explicit preferences are retained. Apps drawing their own headers may still show them.

### First installation

1. Run the [device check](https://github.com/Ginhui/MilinOS/releases/tag/tools-v1.0). It works without root. A pass confirms only the prerequisites it checks.
2. Plug in the tablet and leave at least 13 GB free. Install the official [MilinConsole.apk](https://github.com/Ginhui/MilinOS/releases/download/v1.0.1/MilinConsole.apk) and open it. Follow the console if it asks for more space.
3. Verify the app in KernelSU before granting root access. Return to the console and choose **Download from GitHub**. It downloads and verifies about 3.13 GB. You do not need to join or extract parts. Progress may pause during unpacking. Keep power and the network connected.
4. If the console remains open after installation, tap **Start desktop**. Save your work before closing the desktop. Switching the console language changes only the console text.

**123 Cloud alternative**　Open the share from the console. Download `support.tar.gz`, `rootfs.tar.gz.001` and `rootfs.tar.gz.002` from the same release. Select all three local files together and start installation. Keep the names unchanged. The console joins the parts for you. Allow about 3.13 GB extra for local copies.

**Startup checks**　If Anland opens its settings, refresh the KernelSU app list and check the current display component's grant. If it connects but stays black, include the end of the latest `kw.log` in your report. Keep Android device permissions unchanged.

**Troubleshooting**　Stop if you see a signing or display component conflict. Keep the old installation and its data. Avoid uninstalling components or deleting container directories. Report your device model, OS version, the step that failed and the error. Remove serial numbers, account details and private paths.

**Test coverage**　We verified local three-file installation, desktop output under an unprivileged user after the fix, and maximized windows on Xiaomi Pad 9 Pro Max. The 1.0.1 migration was tested in isolation. The complete public download and first boot with the signed update on a clean device remain unverified.

### Language and feedback

Choose a language on first launch. Use **System Settings → Quick Settings → Desktop language** to change it on the next desktop start. **Follow console** restores the desktop preference saved in the console. Traditional Chinese and Japanese translations are partial.

[Report an issue](https://github.com/Ginhui/MilinOS/issues) with the model, Android version, steps, expected and actual results, and whether retrying helped. Redact personal data before sharing logs.
