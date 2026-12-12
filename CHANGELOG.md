# Changelog

## 0.3.0
- Boots straight into the desktop: a full install sets up XFCE in the background and opens it. The start-up commands run automatically; this can be turned off in Settings.
- Full or minimal system, chosen at install time.
- 24 distributions with more than 50 versions, grouped into one entry each with a version selector. The newest release is the default; new releases and distributions from images.linuxcontainers.org appear without an app update.
- 59 applications in the Software section, with categories and recipes for apt, apk, pacman, dnf, zypper and xbps.
- Downloads and installs continue in the background, with a progress notification.
- Automatic recovery from failed installs: resumed downloads, retries, and repairs for package manager locks, broken package lists and DNS failures.
- Linux pauses when the app is closed and resumes when it is opened. An option keeps it running in the background.
- External mouse, touchpad and keyboard are read natively: smooth cursor, all buttons, two-axis scrolling, real key presses and releases.
- Game controller support for the desktop (pointer, clicks, scrolling, arrows and common keys).
- The desktop session starts fewer background processes, and the app explains how to lift Android's process limit when it applies.
- New launcher icon in eight colours.
- Release workflow for tagged versions; forks publish to their own releases.

## 0.2.0
- Real terminal (PTY): colours, vim, htop, nano; extra keys row for touchscreens; pinch to zoom.
- Desktop viewer with touch and trackpad modes, on-screen keyboard and modifier keys, full mouse and keyboard support.
- Boot your own Linux: pick or drop a rootfs archive. Disk images are recognised and explained. Every failure says why and keeps an error log.
- Boot settings per system: login user, shell, CPU cores, priority, memory and storage limits, desktop resolution and DPI, phone storage, Android folders, DNS, time zone, environment, extra folders, kernel version, startup command.
- 28 apps in the catalog, each with an info sheet: links, licence, size, how it runs and what to expect on your device.
- New 3D glass icon in seven colours, chosen in Settings.
- Foreground service keeps Linux running in the background.
- Credits and licences screen; privacy statement; cloud backup off.
- Apache-2.0 licence.

## 0.1.0
- First prototype: Ubuntu and Alpine install, compatibility checks, glass UI.
