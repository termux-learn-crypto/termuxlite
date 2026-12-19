# Third-Party Notices

This file lists bundled third-party binaries/assets found in this repository.
**Do not treat this as a complete legal notice.** Version and license fields are marked `TBD - verify upstream source` where the exact upstream source/revision was not recorded in this repository.

## Repository license

- Root `LICENSE` / `COPYING` file: **not found in repository** (TBD - add project license).

## Bundled native libraries (`app/src/main/jniLibs/arm64-v8a/`)

| File | Purpose (as used by app) | Upstream project | Version | License |
|---|---|---|---|---|
| `libproot.so` | PRoot userspace chroot/exec translation for rootless Linux environment | PRoot (upstream source TBD) | TBD - verify upstream source | TBD - verify upstream source |
| `libproot_loader.so` | PRoot loader binary | PRoot (upstream source TBD) | TBD - verify upstream source | TBD - verify upstream source |
| `libproot_loader32.so` | PRoot 32-bit loader binary | PRoot (upstream source TBD) | TBD - verify upstream source | TBD - verify upstream source |
| `libandroid-shmem.so` | Android shared-memory compatibility shim used by PRoot/runtime | Termux/android-shmem ecosystem (upstream source TBD) | TBD - verify upstream source | TBD - verify upstream source |
| `libtalloc.so` | talloc runtime dependency required by bundled PRoot | talloc (upstream source TBD) | TBD - verify upstream source | TBD - verify upstream source |

## Bundled assets (`app/src/main/assets/scripts/`)

| File | Purpose | Origin | License |
|---|---|---|---|
| `_common.py` | Shared bridge helper for TermuxLite local API scripts | In-repo script (this project) | TBD - project license |
| `battery.py` | Battery status bridge command | In-repo script (this project) | TBD - project license |
| `clip.py` | Clipboard bridge command | In-repo script (this project) | TBD - project license |
| `notify.py` | Notification bridge command | In-repo script (this project) | TBD - project license |
| `openurl.py` | URL open bridge command | In-repo script (this project) | TBD - project license |
| `setup-storage.py` | Storage setup bridge command | In-repo script (this project) | TBD - project license |
| `share.py` | Share bridge command | In-repo script (this project) | TBD - project license |
| `termux-setup-storage.py` | Termux-compatible storage setup alias/command | In-repo script (this project) | TBD - project license |
| `toast.py` | Toast bridge command | In-repo script (this project) | TBD - project license |
| `vibrate.py` | Vibrate bridge command | In-repo script (this project) | TBD - project license |

## Notes

- The app downloads external Linux rootfs images at runtime (Debian/Kali) from official upstream image hosts; those images are not bundled in this repository and have their own licenses/notices.
- Before release, verify exact upstream commit/source, version, and license text for every bundled native binary and include required attributions.
