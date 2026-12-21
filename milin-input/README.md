# Milin Input · 三指鼠标与悬浮键盘

MilinOS 自研输入组件。三指鼠标、触控手势、分离悬浮键盘及设置共用 keyboard.cpp，按 GPL-3.0-only 提供，全文见 LICENSE。独立源码来自项目 milin/input/keyboard.cpp，补充文件头。build.sh 从原构建流程抽取，独立生成协议绑定和 Qt 元对象代码。第三方库及协议定义依各自许可提供，未随附。

## 构建

Linux 上准备 C++17 编译器、pkg-config、Linux 输入头文件、Qt 6 Widgets 与 D-Bus 开发包及 moc、Wayland 客户端开发包、wayland-scanner、plasma-wayland-protocols 与 LayerShellQt 6 开发包。运行 sh build.sh，产物为 build/milin-input。非标准目录通过 LAYER_SHELL_INCLUDE 指向包含 LayerShellQt 子目录的路径，通过 FAKE_INPUT_XML 指定协议 XML 文件。脚本不安装、不自启。

## 运行边界

在普通用户的 Plasma 6 Wayland 会话中，build/milin-input --settings 打开设置，--preload 预加载，无参数切换面板。运行输入功能需要 KWin 授权 org_kde_kwin_fake_input 接口且协议版本至少为 4。桌面集成需要由部署方提供与可执行文件匹配的 desktop 项并声明 X-KDE-Wayland-Interfaces=org_kde_kwin_fake_input。虚拟输入可向前台窗口发送按键，只给可信构建授权。中英切换使用 fcitx5-remote。

本目录不含 Plasma 面板、启动器、KWin 的 milinpair 和 milinscroll 插件。跨窗口双指配对与滚动时隐藏指针等联动依赖相应插件，单独构建不保证这些扩展行为。未包含二进制、个人配置、测试日志或生成代码。

## 普通用户桌面入口示例

以下为独立部署示例。管理员审核源码和构建产物后，将 build/milin-input 安装为 /usr/local/libexec/milin-input，权限 0755。将以下文件保存为 /usr/local/share/applications/org.milin.input.desktop。程序、桌面文件及其上级目录由管理员控制，普通用户不可写。若发行版采用不同安装位置，Exec 必须改为安装后的真实绝对路径，勿使用环境变量或包装脚本。

```ini
[Desktop Entry]
Type=Application
Name=Milin Input · 悬浮键盘
Icon=input-keyboard
Exec=/usr/local/libexec/milin-input
X-KDE-Wayland-Interfaces=org_kde_kwin_fake_input
Categories=Utility;Accessibility;
Terminal=false
```

由普通用户在自己的会话中从应用菜单启动。接口声明仅用于请求受限协议，最终授权由本机 KWin 和发行版信任策略决定。确保桌面文件所在目录属于该会话的 XDG 数据搜索范围，且没有同名旧入口遮蔽。不要给应用提权或关闭合成器权限检查。
