#!/system/bin/sh
# Run in Android's ADB shell. Read-only inventory. Values are not GPU tests.
set -u

emit() {
    value=$(printf '%s' "$2" | tr '\r\n\t' '   ')
    printf '%s=%s\n' "$1" "${value:-unknown}"
}

property() {
    emit "$1" "$(getprop "$2" 2>/dev/null)"
}

node() {
    if [ -e "$2" ]; then
        access=
        [ ! -r "$2" ] || access=r
        [ ! -w "$2" ] || access="${access}w"
        emit "$1" "${access:-present}"
    elif [ -x "${2%/*}" ]; then
        emit "$1" not_visible
    else
        emit "$1" parent_inaccessible
    fi
}

emit format milinos-device-probe-v1
abi=$(getprop ro.product.cpu.abilist 2>/dev/null)
arch=$(uname -m)
model=$(getprop ro.product.model 2>/dev/null)
device=$(getprop ro.product.device 2>/dev/null)
android=$(getprop ro.build.version.release 2>/dev/null)
os=$(getprop ro.mi.os.version.name 2>/dev/null)
kernel=$(uname -r)

if [ "$model" = M367FC ] && [ "$device" = yingtian ] &&
   [ "$android" = 17 ] && [ "$os" = OS4.0 ] &&
   [ "$kernel" = 6.18.21-android17-5-g805aa6adea19-abogki565292102-4k ]; then
    emit "适配结论" "已支持"
    emit "判断依据" "匹配 MilinOS 已实测的 M367FC 机型和系统组合"
    emit "下一步" "可使用此机型的 MilinOS 安装方案，安装前另行确认 Root 授权"
else
case ",$abi," in
    *,arm64-v8a,*)
        if [ -e /dev/mali0 ] || [ -r /vendor/lib64/egl/libGLES_mali.so ]; then
            emit "适配初筛" "建议继续测试"
            emit "判断依据" "支持 ARM64，且当前 ADB 看到了 Mali 图形设备或驱动库"
            emit "下一步" "确认 Root 可用，再依次验证容器启动、桌面显示和 GPU 加速"
        else
            emit "适配初筛" "需要补查"
            emit "判断依据" "支持 ARM64，但当前 ADB 在标准路径未看到 Mali 设备或驱动库"
            emit "下一步" "核对 GPU 型号、驱动路径和访问权限"
        fi
        ;;
    ,,)
        emit "适配初筛" "需要补查"
        emit "判断依据" "无法读取 Android 支持的应用架构"
        emit "下一步" "核对系统支持的 ABI 后再决定是否测试"
        ;;
    *)
        emit "适配初筛" "当前 ARM64 版不适用"
        emit "判断依据" "Android 报告的 ABI 列表里没有 arm64-v8a"
        emit "下一步" "提供适用架构的构建后再测试"
        ;;
esac
fi
emit "验证范围" "本次只读取设备信息，未现场验证 Root 授权、桌面启动或 GPU 加速"
property model ro.product.model
property device ro.product.device
property soc ro.soc.model
property board_platform ro.board.platform
property egl ro.hardware.egl
property vulkan ro.hardware.vulkan
for n in /dev/dri/card* /dev/dri/renderD*;do
    if [ -c "$n" ];then emit drm_node "$n";fi
done
property abi ro.product.cpu.abilist
property android ro.build.version.release
property os ro.mi.os.version.name
if [ -z "$(getprop ro.mi.os.version.name 2>/dev/null)" ]; then
    property miui_version ro.miui.ui.version.name
fi
emit kernel "$(uname -r)"
emit architecture "$arch"
emit shell_uid "$(id -u)"
emit su_visible "$(if command -v su >/dev/null 2>&1; then echo yes; else echo no; fi)"
emit selinux "$(getenforce 2>/dev/null)"
emit screen_size "$(wm size 2>/dev/null)"
emit screen_density "$(wm density 2>/dev/null)"
emit memory_kib "$(awk '/^MemTotal:/{print $2; exit}' /proc/meminfo 2>/dev/null)"
node mali /dev/mali0
node drm_card /dev/dri/card0
node drm_render /dev/dri/renderD128
node binder /dev/binder
node binderfs_binder /dev/binderfs/binder
node uinput /dev/uinput
emit vendor_mali_gles "$(if [ -r /vendor/lib64/egl/libGLES_mali.so ]; then echo readable; else echo not_readable_at_standard_path; fi)"

# Ask Android to enumerate Vulkan. Keep only portable properties and named extensions.
vk_summary=$(timeout 6 cmd gpu vkjson </dev/null 2>/dev/null | awk -F'"' '
    $2 == "deviceName" { print "vulkan_device=" $4; count++ }
    $2 == "apiVersion" && !api {
        value=$3; gsub(/[^0-9.]/,"",value)
        if (value != "") {
            n=int(value)
            printf "vulkan_instance_api=%d.%d.%d\n", int(n/4194304)%128, int(n/4096)%1024, n%4096
            api=1
        }
    }
    $2 == "extensionName" && $4 ~ /^VK_(ANDROID_external_memory_android_hardware_buffer|EXT_external_memory_dma_buf|EXT_image_drm_format_modifier|KHR_external_memory_fd|KHR_external_semaphore_fd)$/ { extensions[$4]=1 }
    END {
        if (count) for (name in extensions) print "vulkan_extension_advertised=" name
    }')
case "$vk_summary" in
    *vulkan_device=*) vk_status=enumerated ;;
    *) vk_status=unknown ;;
esac

kernel_config=$(if [ -r /proc/config.gz ]; then
    timeout 4 zcat /proc/config.gz 2>/dev/null | grep -E '^(# )?CONFIG_(NAMESPACES|USER_NS|PID_NS|NET_NS|SECCOMP|SECCOMP_FILTER|CGROUPS|OVERLAY_FS|ANDROID_BINDERFS)(=| is not set)' || :
fi)
emit "容器检查" "需要在授权 Root 后试启动，内核选项可见时列在下方"
if [ "$vk_status" = enumerated ]; then
    emit "图形检查" "Android 已枚举 Vulkan 设备，Linux 容器 GPU 加速和零拷贝待验证"
else
    emit "图形检查" "本次未读到 Android Vulkan 设备，需补查驱动或系统查询权限"
fi
emit vulkan_probe "$vk_status"
if [ -n "$vk_summary" ]; then printf '%s\n' "$vk_summary" | tr -d '\r'; fi
if [ -n "$kernel_config" ]; then
    printf '%s\n' "$kernel_config" | sed -E 's/^# (CONFIG_[A-Z_]+) is not set$/\1=n/'
else
    emit kernel_config unknown
fi



