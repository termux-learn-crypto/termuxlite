# KaliRootless

[![Download Latest Release](https://img.shields.io/github/v/release/termux-learn-crypto/termuxlite?display_name=tag&label=Download%20Latest%20Release)](https://github.com/termux-learn-crypto/termuxlite/releases/latest)

KaliRootless is an Android terminal app (ARM64) that runs **Kali Rolling** or **Debian Bookworm** userspace via **PRoot** — no root required.

## Screenshots

| | | | |
|---|---|---|---|
| ![KaliRootless screenshot 1](docs/screenshots/screenshot-1.jpg) | ![KaliRootless screenshot 2](docs/screenshots/screenshot-2.jpg) | ![KaliRootless screenshot 3](docs/screenshots/screenshot-3.jpg) | ![KaliRootless screenshot 4](docs/screenshots/screenshot-4.jpg) |

## Features

- **Kali Rolling & Debian ARM64 (PRoot)** userspace bootstrap/management
- **Custom canvas terminal** with natural scroll, text selection, and safe bracketed paste
- **Find in Scrollback** search bar (match jump/highlight)
- **1-Tap Packages** installer UI with live install output
- **Split-Screen** terminal view
- **SSH Manager**
- **Snippets** (save/paste/run commands)
- **Clipboard History** (quick paste recent copies)
- **Code Editor** for config/scripts
- **Backup/Restore** home environment (`.tar.gz`)
- **Foreground notification + WakeLock** controls for long-running sessions
- **Share-to-KaliRootless** (Android share sheet text/file import/paste flow)
- **Themes & Fonts** customization
- **Branded splash screen** (KaliRootless)

## Requirements

- **ARM64 (arm64-v8a)** Android device
- **~500MB–1GB** free storage (distro/rootfs dependent)
- Recommended: disable battery optimization / allow **Unrestricted** battery for long sessions

## Build

```bash
apkgen build debug
```

## Notes

- This project uses PRoot to run Linux userspace on Android without root.
- Keep `applicationId` / package naming and internal Linux home mount paths unchanged when contributing unless explicitly intended.
