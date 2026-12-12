# Contributing

Thanks for helping! Bug reports, catalog additions and pull requests are all welcome.

## Build
```
ANDROID_NDK_HOME=/path/to/ndk bash scripts/build_proot.sh   # builds proot (GPL-2.0) into app/src/main/jniLibs; on Windows run it in WSL
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```
JDK 17+ and Android SDK platform 37. Open the folder in Android Studio to work on it there.

## Layout
```
app/src/main/java/dev/droidlux/
  engine/              no UI: catalog, proot command line, installer, importer, sessions, logs
  ui/components/       shared building blocks (glass panels, rows, full-screen pages)
  ui/install|manage|settings|linux/   one package per screen
  ui/theme/            settings and colours
app/src/main/assets/   distros.json, apps.json (the catalog), helper scripts copied into Linux, licence texts
scripts/               build_proot.sh, signing-key.ps1, fetch_logos.py, make_icons.py and icon_art.py (launcher icon artwork)
```

## Adding a system or a version

Add an entry to `app/src/main/assets/distros.json`. Prefer an image from images.linuxcontainers.org: set `"lxc": "<distro>/<release>/<variant>"` and list the supported `"abis"`; the installer looks up the newest build and its checksum at install time. Otherwise give a `"rootfs"` object with a URL and SHA-256 per ABI. Give every version of the same system the same `"group"` and list the recommended version first. Releases that the image server publishes but the catalog does not list are added by the app itself.

## Adding software to the catalog
Add an entry to `app/src/main/assets/apps.json` with an install command per package family (`apt`, `apk`, `pacman`, `dnf`, `zypper`, `xbps`), the official website and source link, licence, rough size and RAM, and whether it runs in the terminal, desktop or browser. Then run `python scripts/fetch_logos.py` if Simple Icons has its logo, and the unit tests.

## Rules
- Keep it private: no analytics, no third-party services, no network calls the user didn't start.
- Be honest in the UI: never claim proot can do what it can't (own kernel, radios, GPU).
- By contributing you agree your work is licensed under Apache-2.0.
