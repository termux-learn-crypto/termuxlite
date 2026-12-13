# TermuxLite — Linux-Based Android Terminal

TermuxLite is a Kotlin + Jetpack Compose + C++ NDK (`forkpty`) Android terminal emulator designed to run a Debian Bookworm ARM64 userspace via PRoot without root access.

## Architecture
- **Native PTY Engine (`app/src/main/cpp/pty_helper.cpp`)**: `forkpty`, `EINTR`-safe read/write loops, `TIOCSWINSZ` resize, process group signaling (`SIGINT`/`SIGHUP`/`SIGKILL`), and `waitpid` zombie reaping.
- **VT100/xterm Terminal Emulator (`Vt100Emulator.kt`, `TerminalBuffer.kt`)**: Primary + alternate screen buffer (`?1049h`/`l`), 16/256/24-bit Truecolor, OSC title updates, scrollback, UTF-8 partial-read decoding, and search.
- **Linux Userspace & Bootstrap (`LinuxEnvironmentManager.kt`, `DebianBootstrapManager.kt`)**: Manages `usr`, `home`, `tmp`, `var`, `rootfs`, HTTP Range resume download, SHA-256 verification, Zip-Slip-safe `.tar.xz` extraction, `/etc/apt/sources.list`, `.bashrc`, and `pkg` wrapper for APT.
- **Persistent Sessions & Service (`SessionManager.kt`, `TerminalService.kt`)**: Multi-tab sessions survive Activity recreation and run under a foreground service.
- **Storage & File Manager (`StorageManager.kt`, `FileManagerScreen.kt`)**: Android Storage Access Framework import/export plus Linux filesystem browser with Nano/Vim launch.

## CI Builds (GitHub Actions)
All APK builds and unit tests are automated via `.github/workflows/android-build.yml`:
- `gradle --no-daemon clean`
- `gradle --no-daemon testDebugUnitTest`
- `gradle --no-daemon assembleDebug`
- `gradle --no-daemon assembleRelease`

> **PRoot Binary**: Bundled for `arm64-v8a` at `app/src/main/jniLibs/arm64-v8a/libproot.so` (PRoot 5.1.107.105) together with `libproot_loader.so`, `libproot_loader32.so`, `libtalloc.so` and `libandroid-shmem.so` (patched to `$ORIGIN` rpath). `LinuxEnvironmentManager` exports `PROOT_LOADER`, `PROOT_LOADER_32` and `LD_LIBRARY_PATH` from `nativeLibraryDir`. Other ABIs fall back to the Android shell until matching PRoot binaries are added.
