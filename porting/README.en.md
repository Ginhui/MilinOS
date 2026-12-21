# Porting MilinOS to another tablet

[简体中文](README.md) · [Download the SDK (ZIP, 48 KiB)](https://github.com/Ginhui/MilinOS/raw/refs/heads/main/porting/MilinOS-Port-SDK.zip)

The SDK includes the Anland protocol headers used by the MilinOS desktop, a device profile generator, and tests for display buffers and touch input. The Xiaomi Pad 9 Pro Max is the reference device. A matching profile does not enable installation or certify support.

Verify the ZIP against SHA-256 `1a3e56ae86a58aae0bd620d7b6ee78a5b748f3b2db3bdd92e917f7dc334e4fc7`. Extract it and enter the `milin-sdk` directory.

<a id="ai-porting"></a>

## Start a port with your coding assistant

1. [Download the public source ZIP](https://github.com/Ginhui/MilinOS/archive/refs/heads/main.zip) and extract it. Inside the project, extract `porting/MilinOS-Port-SDK.zip` as well. Open the project folder in your coding assistant so it can read both the source and the unpacked SDK.
2. Follow the device identification steps below to generate `device.txt`. Remove any personal identifiers and share only the sanitized report and public files.
3. Copy this prompt into your assistant.

> Help me port MilinOS to the device described in device.txt. Read the porting guide, SDK headers, reference profile and console installer checks. List differences in ABI, firmware, graphics drivers and input handling. Flag missing data. If the device is eligible and unprofiled, generate and validate a candidate profile. Draft a patch for the public components and list changes that require maintainer support. Give me test commands, expected results and rollback steps. Keep installer checks intact and do not install anything.

A profile match only confirms that the report matches the new entry. MilinOS 1.0 currently supports the Xiaomi Pad 9 Pro Max only. Verify GPU output, desktop startup and touch input on the target hardware before claiming support.

## 1. Identify the device

Use a POSIX shell with ADB and Python 3.9 or later. Connect one authorized tablet. The probe reads device properties and the kernel version.

```sh
sha256sum -c SHA256SUMS
adb shell -T sh -s < device.sh > device.txt
python3 portability/profiles.py device.txt
python3 -m unittest discover -s portability
```

If the result is `unprofiled` and the device supports ARM64, replace `demo-board-os1` with a unique lowercase identifier for the board and firmware. For missing properties, check the reported fields before proceeding.

```sh
python3 candidate.py device.txt demo-board-os1 local.json
python3 portability/profiles.py device.txt --profiles local.json
```

The generated file includes the reference device. Share only your new entry in [Issues](https://github.com/Ginhui/MilinOS/issues), along with the firmware, GPU driver and version, resolution, and test results. Remove serial numbers, account details, and private paths. Keep proprietary drivers and signing materials off the issue tracker.

## 2. Check the interfaces and touch input

Use GCC, G++, pkg-config, and Qt 6 Widgets development files on Linux. The first command checks the producer, consumer, and daemon headers independently. It verifies message IDs, structure sizes, touch ID offsets, and a little-endian sample. The second builds the touch test. Run the final command inside a working Wayland desktop as its regular user.

```sh
sh check.sh
sh build.sh
QT_QPA_PLATFORM=wayland ./touch-check 2>events.log
```

The test window closes after 150 seconds. Try dragging, pinching, three and five contacts, and tapping again after a cancellation. Check that `active` and `errors` finish at zero. Android or KWin may claim simultaneous three-finger gestures. For comparison, hold the first finger down for half a second before adding two more.

## 3. Trace the display path

- **Android consumer** — Check gralloc handles, format, stride, orientation, and fences at `set_screen_info`, `push_dmabufs`, and `select_dmabuf`. Transfer file descriptors through the transport. Their numeric values are process-local.
- **KWin producer** — Inspect slots through `anland_device_get_fb`, select an EGLImage import method supported by the driver, and synchronize with `anland_device_set_render_fence`. Test SDR first, then rotation, resolution changes, and resume.
- **Input** — For `push_input_event`, type 1 carries the action, position, and contact ID. Type 6 commits the touch frame. Check the mapping between screen pixels and logical coordinates.

On a running desktop, find the consumer SurfaceView's hexadecimal prefix in Android's `dumpsys SurfaceFlinger --list`. In a container namespace with permission to read all three processes' fdinfo, supply that prefix followed by the process IDs in this order.

```sh
python3 buffers.py "$layer" "$kwin_pid" "$consumer_pid" "$sf_pid"
```

The tool compares DMA-BUF inode numbers and sizes three times. Shared buffers establish that the processes share the output pool. Other rendering stages may still copy pixels. Missing permissions or unnamed buffers can prevent verification.

## Licensing and companion sources

The headers derive from [Anland](https://github.com/SuperTurtleDev/anland/tree/715e8e08c246d0f1808a39c3d2d27e53d9ea8a30) and retain their upstream terms in `include/ANLAND-LICENSE`. The ABI test and check script use GPL-3.0-only. Apache-2.0 is proposed for the independent device tools, sample profiles, and touch diagnostics. See [MilinOS Releases](https://github.com/Ginhui/MilinOS/releases) for companion components and their respective licenses.
