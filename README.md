<p align="center">
  <img src="fastlane/metadata/android/en-US/images/icon.png" width="128" alt="DroidLux icon">
</p>

<h1 align="center">DroidLux</h1>

<p align="center">
  A full Linux system on Android phones, tablets and TVs, without root.
</p>

<p align="center">
  <a href="LICENSE"><img src="https://img.shields.io/badge/licence-Apache--2.0-blue" alt="Licence: Apache-2.0"></a>
  <img src="https://img.shields.io/badge/Android-10%2B-3DDC84" alt="Android 10 or newer">
  <img src="https://img.shields.io/badge/ABI-arm64--v8a%20%7C%20x86__64-lightgrey" alt="arm64-v8a and x86_64">
</p>

<p align="center">
  <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22dev.droidlux%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2FThorrden%2FDroidLux%22%2C%22author%22%3A%22Thorrden%22%2C%22name%22%3A%22DroidLux%22%2C%22additionalSettings%22%3A%22%7B%5C%22apkFilterRegEx%5C%22%3A%5C%22universal%5C%22%2C%5C%22includePrereleases%5C%22%3Afalse%7D%22%7D"><img src="docs/badges/obtainium.png" height="54" alt="Get it on Obtainium"></a>
  <a href="../../releases/latest"><img src="https://img.shields.io/github/v/release/Thorrden/DroidLux?label=GitHub%20release" alt="Latest GitHub release"></a>
</p>

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="22%" alt="Install page">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="22%" alt="System details and version picker">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="22%" alt="Boot settings">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" width="22%" alt="Settings">
</p>
<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5.png" width="90%" alt="Ubuntu with the XFCE desktop running inside DroidLux">
</p>

## About

DroidLux installs a Linux distribution on an Android device and boots it straight into a graphical desktop. Everything runs on the device itself: there is no remote server, no account and no virtual machine in the cloud.

The application is not a terminal emulator. A full install sets up the distribution, installs the XFCE desktop in the background and opens it in fullscreen; the start-up commands run automatically. A terminal is available as well, and users who prefer a minimal system can choose one at install time.

## Features

**Systems**
- 24 distributions with more than 50 versions, including Ubuntu, Debian, Fedora, Arch Linux, Alpine, openSUSE, Linux Mint, Kali, Rocky Linux, AlmaLinux, Void, Gentoo and NixOS.
- One entry per distribution with a version selector. The newest release is selected by default, and all versions still published by the image server can be chosen and installed side by side.
- New releases and new distributions published on [images.linuxcontainers.org](https://images.linuxcontainers.org) appear in the application automatically, without an update.
- A choice between a full system (desktop included) and a minimal system for each install, and an app kit to start with: just the desktop, essentials (web browser, document viewer, VLC, text editor, image viewer, archive manager, calculator) or standard apps.
- Support for booting a user's own root filesystem archive (`.tar`, `.tar.gz`, `.tar.xz`, `.tar.bz2`) or a Linux live `.iso`. DroidLux finds the root filesystem inside the ISO and unpacks it. This needs an installed system to borrow its unpacking tools and an ISO built for the phone's CPU (most ISOs are x86_64). Windows, macOS and BSD ISOs cannot run, because proot shares the Android Linux kernel.

**Installation**
- A compatibility check before every install: Android version, CPU architecture, memory, free storage, the proot engine and the network.
- A one-time notice before anything is downloaded from outside DroidLux.
- Downloads continue in the background while other applications are in use, with progress shown in a notification.
- Every image is verified against its SHA-256 checksum, test-booted after unpacking and removed again if the test fails.
- Failed steps are retried automatically. Interrupted downloads resume; package manager errors are repaired by clearing stale locks, refreshing package lists, finishing interrupted installs or switching DNS servers, depending on the error.

**Software**
- 137 applications in 13 categories, including an AI section (Ollama, llama.cpp, Open WebUI, Whisper and more), ready to install from the Software section with search, with recipes for apt, apk, pacman, dnf, zypper and xbps. Each has an information page with its website, source code, licence, size and expected performance.
- Full control inside the system: any package manager, third-party repositories, downloaded binaries and source builds work as on a regular Linux installation.

**Running**
- Fullscreen desktop with an on-screen keyboard with modifier and function keys. In touch mode the pointer goes straight to your finger: tap to click, drag to drag, hold for a right click, and drag with two fingers to scroll. Trackpad mode moves the pointer like a laptop touchpad.
- External mice, touchpads and keyboards are read natively: the system cursor, all mouse buttons, smooth scrolling in both directions, and every key as a real press and release, so shortcuts, held keys and Super work.
- Game controllers drive the desktop: the left stick moves the pointer, the right stick scrolls, A and B click, the D-pad sends arrow keys, X is Enter, Y is Escape, L1 and R1 are Page Up and Page Down, Start opens the menu (Super) and Select is Tab. Linux programs see these as mouse and keyboard input; direct controller access (for example SDL games reading a joystick) needs kernel devices that are not available without root.
- A terminal with colour support and an extra-keys row.
- The clipboard is shared between Android and Linux, and the desktop toolbar can be dragged anywhere on the screen.
- Linux is paused when the application is closed and resumed when it is opened again. It can optionally keep running in the background instead (Settings).
- Per-system boot settings: start mode, user, shell, start-up command, CPU cores, priority, memory and storage limits, desktop resolution, access to phone storage, DNS, time zone and environment variables.

**Application**
- Liquid glass or Material You design, light and dark themes, and eight launcher icon colours.
- Layouts for phones, tablets, Chromebooks and Android TV, with lighter defaults on low-end devices.
- No data collection. See [PRIVACY.md](PRIVACY.md).

## Limitations

DroidLux runs Linux user space through [proot](https://github.com/termux/proot), the same technique used by Termux's proot-distro, UserLAnd and Andronix. Programs run as native code, without emulation, but the Android kernel is shared. As a result:

- systemd, kernel modules, Docker and other container runtimes are not available;
- Wi-Fi and Bluetooth hardware cannot be controlled directly, although networking works normally;
- there is no GPU acceleration and file access is slower than on a native installation;
- sound is not yet forwarded from the desktop;
- Android 12 and newer stop apps that run more than about 32 processes. DroidLux keeps the desktop under that limit, but running several programs can exceed it. The application explains how to lift the limit: on Android 14 and newer, turn on "Disable child process restrictions" in Developer options; on Android 12 and 13, run `adb shell settings put global settings_enable_monitor_phantom_procs false` once.

## Installation

Signed builds are published on the [Releases](../../releases) page. Each release lists the SHA-256 checksum of its APK.

**With automatic updates:** install [Obtainium](https://github.com/ImranR98/Obtainium), then tap the *Get it on Obtainium* button above on your phone. Or add the app by hand in Obtainium with the source URL `https://github.com/Thorrden/DroidLux` and set *Filter APKs by regular expression* to `universal`. Obtainium then installs DroidLux straight from these GitHub releases and updates it when a new release is published.

The release signing certificate's SHA-256 fingerprint is `99:87:5E:CC:3E:A2:1A:02:FE:0D:5A:6D:4C:AE:F4:8A:5A:D7:F7:46:15:BC:DC:75:71:8E:76:88:D1:27:7E:22`.

## Building from source

Requirements: JDK 17 or newer, the Android SDK with platform 37 and NDK r28c, and a Linux shell (WSL on Windows) with `make`, Python 3, `curl` and `unzip`.

```sh
ANDROID_NDK_HOME=/path/to/ndk bash scripts/build_proot.sh   # compiles proot from source (Linux or WSL)
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The project can also be opened directly in Android Studio. Brand logos (`scripts/fetch_logos.py`) and launcher icons (`scripts/make_icons.py`) are generated by scripts and committed, so they do not need to be rebuilt.

## Catalog

The catalog is plain JSON and can be extended without changing code.

- `app/src/main/assets/distros.json` lists the systems. An entry either names an image on images.linuxcontainers.org (`"lxc": "debian/trixie/default"`), which is resolved and verified at install time, or pins a download URL and SHA-256 checksum per ABI. Entries with the same `group` appear as versions of one system.
- `app/src/main/assets/apps.json` lists software, with one install command per package manager and the details shown on its information page.

See [CONTRIBUTING.md](CONTRIBUTING.md) for the code layout and conventions.

## Forks and releases

DroidLux is free software under the Apache License 2.0. Anyone may fork it, modify it and publish their own builds.

The release workflow (`.github/workflows/release.yml`) runs when a tag such as `v0.3.0` is pushed and publishes the APK to the releases of the repository it runs in. A fork therefore publishes its own releases, separate from this repository's. Signing keys are read from the fork's own repository secrets; without them the workflow publishes a debug build. Forks that are distributed should change the application ID and name so they can be installed next to DroidLux. Details are in [RELEASING.md](RELEASING.md).

## Contributing

Bug reports, catalog additions and pull requests are welcome. Please read [CONTRIBUTING.md](CONTRIBUTING.md) and the [Code of Conduct](CODE_OF_CONDUCT.md) first. Security issues should be reported as described in [SECURITY.md](SECURITY.md).

## Licence

DroidLux is licensed under the [Apache License 2.0](LICENSE). Bundled components keep their own licences, listed in [NOTICE](NOTICE) and in the application under Settings → Credits and licences: proot (GPL-2.0), talloc (LGPL-3.0), libandroid-shmem (BSD-3-Clause), the Termux terminal library (Apache-2.0) and XZ for Java (public domain). Linux distributions and applications are downloaded from their own servers under their own licences.

All product names, logos and trademarks belong to their respective owners. DroidLux is not affiliated with or endorsed by any of them.

Made by Thorrden.
