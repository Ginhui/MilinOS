# MilinOS 1.0 先行版安装指南

[English](#english)

**适用设备为小米平板 9 Pro Max（xiaomipad9promax），需要已配置的 KernelSU。** 首次体验前，请把重要文件备份到另一台设备。若已有米粒测试版，请先保留旧环境和数据，等候对应的迁移说明。

1. 先运行 [MilinOS 设备体检工具](https://github.com/Ginhui/MilinOS/releases/tag/tools-v1.0)。体检无需 Root，通过仅代表符合已知条件。
2. 在平板上预留至少 13 GB 空间，接通电源。安装正式发布的 [MilinConsole.apk](https://github.com/Ginhui/MilinOS/releases/download/v1.0/MilinConsole.apk) 并打开。若控制台显示需要更多空间，以实际提示为准。
3. 在 KernelSU 中核对应用后授权。回到控制台，点「从 GitHub 下载安装包」。控制台会下载并校验约 3.13 GB 的文件，不用自行合并或解压。解包时进度可能停留较久，请保持供电和网络连接。
4. 安装后若停留在控制台，点「启动桌面」。离开前保存工作，再用「关闭桌面」结束桌面应用。控制台的中英文切换只改变控制台文字。

**遇到问题**　签名或显示组件冲突时先停止安装，保留旧版和数据。请勿自行卸载组件或删除容器目录。反馈时写明机型、系统版本、停止在哪一步和错误提示。请遮住序列号、账户和个人路径。

**测试范围**　已在该机型上做过设备和图形驱动条件检查。旧版已核对隔离安装完成标记。新版通过本地分卷校验和语言控件离屏测试，尚未在平板上完整安装。回滚仅用模拟数据验证。公开下载到首次进入桌面的完整流程尚未在干净设备上验证。截图中的应用和素材可能需要另外安装。

### 桌面语言与问题反馈

首次启动按提示选语言。之后在「系统设置 → 快速设置 → 桌面语言」修改，下次启动桌面生效。选择「跟随控制台」可恢复使用控制台里指定的桌面语言。繁体和日语为部分翻译。

[提交反馈](https://github.com/Ginhui/MilinOS/issues)时请附机型、安卓版本、出错步骤、预期与实际结果，说明重试或退出后是否恢复。请勿上传含个人信息的完整日志。

## English

**This early release targets the Xiaomi Pad 9 Pro Max (xiaomipad9promax) with KernelSU already configured.** Back up important files to another device. If you have a test build, keep your installation and data until migration instructions are available.

1. Run the [device check](https://github.com/Ginhui/MilinOS/releases/tag/tools-v1.0). It works without root. A pass confirms only the prerequisites it checks.
2. Plug in the tablet and leave at least 13 GB free. Install the official [MilinConsole.apk](https://github.com/Ginhui/MilinOS/releases/download/v1.0/MilinConsole.apk) and open it. Follow the console if it asks for more space.
3. Verify the app in KernelSU before granting root access. Return to the console and choose **Download from GitHub**. It downloads and verifies about 3.13 GB. You do not need to join or extract parts. Progress may pause during unpacking. Keep power and the network connected.
4. If the console remains open after installation, tap **Start desktop**. Save your work before closing the desktop. Switching the console language changes only the console text.

**Troubleshooting**　Stop if you see a signing or display component conflict. Keep the old installation and its data. Avoid uninstalling components or deleting container directories. Report your device model, OS version, the step that failed and the error. Remove serial numbers, account details and private paths.

**Test coverage**　We checked the device and GPU prerequisites on this model. An earlier isolated install wrote its completion marker. We checked the new build's split files and language controls offline. We have not installed this build end to end on a tablet. Rollback was tested with simulated data. We have not verified the entire public download and first launch on a clean device. Some apps and assets in screenshots may require separate installation.

### Language and feedback

Choose a language on first launch. Use **System Settings → Quick Settings → Desktop language** to change it on the next desktop start. **Follow console** restores the desktop preference saved in the console. Traditional Chinese and Japanese translations are partial.

[Report an issue](https://github.com/Ginhui/MilinOS/issues) with the model, Android version, steps, expected and actual results, and whether retrying helped. Redact personal data before sharing logs.
