# MilinOS 米粒

[简体中文](README.md) · **English**

**Run the desktop versions of Blender and Krita on an Android tablet.**

[Check my tablet (guide in Chinese)](device-check/README.md) · [Browse the console source](console-android/) · [Build it yourself](BUILD.md) · [Support Jahua](SPONSORS.md) · [Afdian](https://ifdian.net/a/Jahua?tab=home) · [Xiaohongshu](https://www.xiaohongshu.com/user/profile/6724155b000000001d02e858) · [Porting guide](porting/README.en.md)

**[Download Milin Console 1.0.1 (APK)](https://github.com/Ginhui/MilinOS/releases/download/v1.0.1/MilinConsole.apk)** · [Installation and feedback](INSTALL.md#english) · [Releases](https://github.com/Ginhui/MilinOS/releases)

**Console 1.0.1** fixes a black screen caused by DRM permissions and hides KWin title bars on maximized windows by default. If you use the official 1.0 console, save your work, close the desktop, install the APK over it and start the desktop again. No system download is needed.

> **1.0 Early Access** currently supports the Xiaomi Pad 9 Pro Max (xiaomipad9promax) only. The device check runs without root. The desktop needs KernelSU. Check Releases for availability and back up your files before testing.

**You can now start porting MilinOS to other tablets.** [Download the public source and SDK](https://github.com/Ginhui/MilinOS/archive/refs/heads/main.zip) and follow the [AI-assisted porting guide](porting/README.en.md#ai-porting). Your coding assistant can compare devices, generate a candidate profile and draft a patch.

[![The MilinOS desktop with the file manager, calendar and quick notes open](assets/screenshots/desktop.jpg)](assets/screenshots/desktop.jpg)

*These screenshots come from our development tablet. Some of the apps shown are installed separately. Select any screenshot to see it at full size.*

## A day with just your tablet

Your architecture project is due tomorrow. On the way to class, you think of a different roofline and sketch it on the whiteboard in JahuaSpace. In the classroom, you plug in a keyboard and mouse, rotate the model in Blender and check the view from the street corner. Can you still see the hills behind the roof? You bring that view into Krita to paint in shadows from the trees and add a few pedestrians.

A classmate sends you a photo of the site. Swipe up from the bottom of the screen to check it in Android, then switch back and pick up where you left off.

That's why we started MilinOS. You already carry a great screen, a pen and a fast processor. We'd like you to be able to take your desktop tools along, too.

| JahuaSpace · Designing a gallery | Blender · Material preview |
| :---: | :---: |
| [![Gallery design with dimensions and a round skylight in JahuaSpace](assets/screenshots/architecture.jpg)](assets/screenshots/architecture.jpg) | [![Blender showing the material preview and properties panel in Chinese](assets/screenshots/blender.jpg)](assets/screenshots/blender.jpg) |

## What can I do on the tablet?

| Task | How it works in MilinOS |
| --- | --- |
| Keep references in view | Place two windows side by side as you work. Without a mouse, drag the edge of a file manager window with your finger to resize it. |
| Find a file by sight | The file manager shows a grid of thumbnails for photos, videos, Krita paintings and Blender models. Press and hold to select multiple files. |
| Switch between smooth motion and fine detail | In the performance settings, choose Balanced (均衡) to rotate a model smoothly. Switch to Sharp (清晰) to check fine lines and small text. |
| Make a quick edit | Use the floating keyboard with Chinese input, or connect a physical keyboard. |

Read *Computer Graphics on a Tablet* on the left while you jot down ideas and sketch diagrams on the right.

[![JahuaSpace with a chapter on layers and compositing beside handwritten notes and diagrams](assets/screenshots/reading.jpg)](assets/screenshots/reading.jpg)

Check the release notes for the final list of preinstalled apps. You'll need to install WPS Office, Chrome, VS Code and the Codex client yourself.

## How does it work?

The desktop and apps run on the tablet itself. You don't need to keep another computer running. Milin Console starts and manages a Linux environment on Android. It displays the Linux apps' windows on your tablet and sends your touch, keyboard and mouse input back to the apps.

Supported drawing and modeling apps can use the tablet's Mali GPU. Drivers and system software vary, so we test each device separately, even when two tablets use the same chip.

## Will it work on my tablet?

Look up the model number under **Settings → About tablet** in Android. For a preliminary compatibility check, follow these steps on a Windows PC.

1. Extract the entire `MilinOS-DeviceCheck-v1.0.zip` archive and open the `device-check` folder. You can also use the same folder in the source archive.
2. Set up Android Debug Bridge (ADB) using the [device check guide in Chinese](device-check/README.md). ADB is distributed separately. Connect your tablet over USB, enable USB debugging and approve the prompt on your tablet.
3. Double-click `DeviceCheck.cmd` and select **开始体检** (Start check). If the tool can't find ADB, select **选择 adb.exe** (Choose adb.exe) and locate it manually.

The check runs without root access. Passing the initial check doesn't guarantee compatibility. Review your report before sharing it.

**Back up important files somewhere other than your tablet before installing.** Updating the Milin Console APK only updates the Android app that manages the desktop. Replacing the Linux environment may overwrite existing settings and your desktop layout. You may also need to reinstall some apps you added yourself.

## What's in this repository?

- [Device check tool](device-check/) · See what the tool checks and how to record compatibility information for another tablet.
- [Milin Input](milin-input/README.md) · See how three-finger mouse control, touch gestures and the split floating keyboard work. Build instructions are in Chinese.
- [Milin Console](console-android/) · See how the Android app checks the environment, downloads and verifies installation files, and starts the desktop.

  **Language preview**  The console supports Simplified Chinese and English. On first desktop launch, choose Simplified Chinese, Traditional Chinese, English or Japanese. To change the selection later, open **System Settings → Quick Settings → Desktop language** on the desktop, save your work and restart the desktop. Some apps have separate language settings. Traditional Chinese and Japanese translations are partial.

- [On-device installer script](console-android/assets/milinos-install.sh) · Follow the steps for installation, backup and rollback if an installation fails.

The [build guide](BUILD.md) explains how to compile the console APK. Installing the full desktop also requires a matching release manifest and system files. The source archive alone can't install the desktop.

## Help us support more tablets

[Download the porting SDK (ZIP, 48 KiB)](https://github.com/Ginhui/MilinOS/raw/refs/heads/main/porting/MilinOS-Port-SDK.zip) · [Read the porting guide](porting/README.en.md)

Use ADB to identify your tablet and firmware, then generate a candidate profile. If you already have a working Linux desktop, you can also test shared display buffers and multi-touch input. Creating a profile does not change which devices the installer supports.

Open an issue with your tablet model, Android version, the steps you took and what happened at each step. Please hide device serial numbers, account details and private filenames in screenshots or logs before posting.

[Device check and console · Apache-2.0](LICENSE) · [Milin Input · GPL-3.0-only](milin-input/LICENSE) · [Third-party notices](THIRD_PARTY_NOTICES.md)

## Star history

[![Star history](https://raw.githubusercontent.com/Ginhui/MilinOS/star-history/chart.svg)](https://github.com/Ginhui/MilinOS/blob/star-history/stars.csv)

The chart and CSV show one observed Star count every 72 hours, starting December 21, 2026 (UTC). The chart covers the last 30 days. Missed samples are left blank. [CSV](https://github.com/Ginhui/MilinOS/blob/star-history/stars.csv)
