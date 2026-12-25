# MilinOS v1.0 先行版 · 设备体检、米粒输入与 Android 控制台

本仓库提供设备兼容性初筛工具、米粒输入、Android 控制台和设备端安装脚本。可以单独运行体检，也可以从源码构建控制台。这里没有完整 MilinOS 系统源码、桌面环境、预装应用或系统镜像，无法据此构建或安装完整系统。

## 检查设备

按 [体检说明](device-check/README.md) 准备 ADB，并在设备上允许 USB 调试。Windows 用户可运行 device-check/DeviceCheck.cmd。命令行用户可通过 ADB 运行 probe.sh。体检不需要 Root，结果只用于初筛。配置模板和 小米平板 9 Pro Max（xiaomipad9promax）的体检示例用于记录适配结果。

## 构建米粒输入

[米粒输入构建说明](milin-input/README.md)列出了 Linux 桌面端的依赖和构建步骤。准备好依赖后，在仓库根目录运行 `sh milin-input/build.sh`，产物位于 `milin-input/build/milin-input`。控制台的 Android 构建脚本不会编译或安装这个键盘。

## 构建控制台

在 Windows 上安装 PowerShell 7、JDK 17、Android SDK Platform 36 和 Build-Tools 35.0.0。将 JAVA_HOME 和 ANDROID_HOME 分别指向 JDK 和 SDK 根目录，在仓库根目录执行以下命令。

~~~powershell
pwsh -NoProfile -File ./console-android/build.ps1
~~~

也可传入 -Sdk 和 -Jdk 指定路径。脚本使用 javac、D8、aapt 和 zipalign，在独立临时目录生成未签名的 aligned.apk，最后一行输出路径。构建不生成密钥、不签名、不部署。最低 API 26，目标 API 35。构建成功只说明控制台可以编译。

## 运行边界

EntryActivity 检查桌面是否已部署。MainActivity 是桌面控制界面，InstallerActivity 管理载荷与安装流程。应用声明联网和悬浮窗权限。网络配置只为本机回环地址例外允许明文 HTTP。

console-android/assets/milinos-install.sh 是由安装界面调用的 Android Shell 脚本，包含检查、安装和回退逻辑。执行安装需要设备 Root 权限、适配的系统载荷与特定桌面目录结构，会改动系统文件和应用状态。不要在日用设备直接执行。仓库不提供 milin-release.json、载荷或签名，默认构建打开安装页时会提示发布清单加载失败。没有相应清单时，在线下载与本地安装包导入均不可用。

设备体检、控制台和安装脚本采用 [Apache-2.0](LICENSE)。米粒输入单独采用 [GPL-3.0-only](milin-input/LICENSE)。

外部工具及来源见 [第三方说明](THIRD_PARTY_NOTICES.md)。体检目录保留其[原许可文件](device-check/LICENSE)。

## 构建排错

若 javac 提示无法创建父目录，请将当前 PowerShell 会话的 TEMP 和 TMP 指向允许 JDK 写入的现有目录，再运行构建。建议将构建目录放在源码树之外。

## 分卷安装接口

控制台支持内嵌清单指定一个 support 文件和按顺序排列的多个 rootfs 分卷。每个分卷提供 HTTPS 地址和精确字节数，除最后一卷外都应在校验块边界结束。RootParts.java 按需逐卷打开响应，安装器逐块验证 SHA-256 后交给解包进程，结束前再验证整个 rootfs 的 SHA-256。仍支持原单地址清单和选择完整 .milin 文件。此源码仓库未提供内嵌清单或系统载荷。


## v1.0.1 控制台复编

本版使用版本号 1.0.1 和版本代码 5（配套系统载荷仍为 1.0）。构建脚本自动编译同目录的所有 Java 文件，并把 `assets/*.sh` 规范为 LF 后回读 APK 核对。RetryHttps.java 负责 HTTPS 传输中断后的有限重试，续传时会核对服务器返回的字节范围。设备安装脚本只接受匹配内置 SHA-256 的显示组件，并在替换 Android 脚本时收紧写权限。

默认构建不包含下载清单。要对比指定发行版，请将该版本经过核验的 milin-release.json 原样放在 console-android/assets/，再运行上面的构建命令。请分别核对 APK 内的 classes.dex、安装脚本、清单和资源。签名和 ZIP 元数据可能导致整个 APK 的摘要不同。自行编译的 APK 不能直接覆盖使用其他证书的已安装版本。

## 桌面语言与回退

控制台保存桌面语言选择，启动时通过固定的 MILIN_UI 选项传给配套桌面。只有配套运行环境能应用这些选项。仅编译控制台无法给已有桌面添加翻译。切换语言不会主动关闭正在运行的应用。

若安装日志出现 ROLLBACK_FAILED，请保留备份目录和当前文件，停止重试。请先记录错误发生的步骤，分享日志前去掉账号、设备序列号和个人路径。

## Desktop language and recovery

The console remembers your desktop language and passes a fixed MILIN_UI value at startup. Applying it requires the matching desktop runtime. Building the console alone does not add translations to an older desktop. Changing the preference leaves running apps open.

If the installer reports ROLLBACK_FAILED, stop retrying and keep both the backup directory and the current files. Note the step that failed. Remove account details, device serial numbers and personal paths before sharing logs.
