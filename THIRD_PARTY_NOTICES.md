# Third-Party Notices

This file lists bundled third-party binaries/assets found in this repository.
**Do not invent missing provenance.** Fields not verifiable from repository history/docs or binary metadata are marked `TBD (verify from original build artifact/source)`.

## Repository license

- Root `LICENSE` / `COPYING` file: **NOT FOUND** in `~/TermuxLite` (TBD - add/confirm project license before release).

## Bundled native binaries (`app/src/main/jniLibs/arm64-v8a/`)

Inventory verified locally (size + SHA-256 + ELF header):

| File | Size (bytes) | ABI / ELF | SHA-256 | Verified upstream / notes | Version / source commit | License |
|---|---:|---|---|---|---|---|
| `app/src/main/jniLibs/arm64-v8a/libproot.so` | 331233 | ELF64, AArch64, DYN | `d8acfa7eb29e6c9b886b3d86da843ec8e548b6d6c86104ee2d2853560f709e9d` | Binary strings include `Visit https://github.com/termux/proot/issues ...` and `Copyright (C) 2015 STMicroelectronics, licensed under GPL v2 or later.`; Termux/PRoot paths present (`/data/data/com.termux/files/usr/libexec/proot/loader`). | TBD (verify from original build artifact/source) | GPL v2 or later (per embedded copyright string; verify full license text/source) |
| `app/src/main/jniLibs/arm64-v8a/libproot_loader.so` | 18136 | ELF64, AArch64, EXEC | `1da54355333cca3fb6ee10e3b82a24df24fb230c99241ce83809bf9e240609b5` | PRoot loader binary (paired with `libproot.so`; Termux PRoot layout implied). | TBD (verify from original build artifact/source) | TBD (verify from original build artifact/source; likely same as PRoot build) |
| `app/src/main/jniLibs/arm64-v8a/libproot_loader32.so` | 6244 | ELF32, ARM, EXEC | `c429996fee730e1a4fe12625b22dab5a5bc2847a4cae274d36fd4a19cd8299a8` | 32-bit PRoot loader binary (paired with `libproot.so`). | TBD (verify from original build artifact/source) | TBD (verify from original build artifact/source; likely same as PRoot build) |
| `app/src/main/jniLibs/arm64-v8a/libandroid-shmem.so` | 14432 | ELF64, AArch64, DYN | `428f148ee25677823bc01d0e49c49934fa9189dd34034d1b96ad73b6da08b5a5` | Binary strings indicate Android ashmem shared-memory shim (`ashmem_create_region`, `/dev/ashmem`). Embedded clang toolchain string observed but is compiler metadata, not library source version. | TBD (verify from original build artifact/source) | TBD (verify from original build artifact/source) |
| `app/src/main/jniLibs/arm64-v8a/libtalloc.so` | 33592 | ELF64, AArch64, DYN | `dda9a37e52b493906e488b5fd49195c43125378ae813943ca83d1e337143c6b8` | Binary exports/symbols indicate talloc library (`talloc_*` symbols). No embedded version string found by quick `strings` check. | TBD (verify from original build artifact/source) | TBD (verify from original build artifact/source) |

## Bundled assets (`app/src/main/assets/scripts/`)

In-repo bridge helper scripts (project-authored for TermuxLite local bridge; no third-party binary blobs):

| File | Size (bytes) | SHA-256 | Purpose | Origin / License |
|---|---:|---|---|---|
| `app/src/main/assets/scripts/_common.py` | 800 | `ba5c8fee99c2d6dff89d107e3aeed3d997b11890a4f3faa7b8072a4e10f36d11` | Shared bridge helper (localhost port) | In-repo script. Project license TBD (no root LICENSE). |
| `app/src/main/assets/scripts/battery.py` | 199 | `7520604462999eb37a416cce34289697422f1878d15c7c5180d47baa232e644d` | Battery bridge command | In-repo script. Project license TBD. |
| `app/src/main/assets/scripts/clip.py` | 353 | `6931b5ce397b8fa5253d1ebceefd9135793a0f0b3aa86c45d4e5106186c9d9d0` | Clipboard bridge command | In-repo script. Project license TBD. |
| `app/src/main/assets/scripts/notify.py` | 452 | `6ac8b8b2abe0f05d72b3b1d856b2c5831195270a00d82986554b78f23e28887a` | Notification bridge command | In-repo script. Project license TBD. |
| `app/src/main/assets/scripts/openurl.py` | 474 | `41a73fc39a1e3da8c40e8870823027fca5f969cbdd64aa632cde59988ec01a50` | Open URL bridge command | In-repo script. Project license TBD. |
| `app/src/main/assets/scripts/setup-storage.py` | 215 | `33fb2c796633be6de46b16b42c227e8bc31f2c139c4968af7e51c77ca5212d21` | Storage setup bridge command | In-repo script. Project license TBD. |
| `app/src/main/assets/scripts/share.py` | 404 | `3b63a0a72e984fa66453564bfce4bf5be39c3310d9fa190fd6aea10e32347e95` | Share bridge command | In-repo script. Project license TBD. |
| `app/src/main/assets/scripts/termux-setup-storage.py` | 1273 | `6cf53e76783e29d0a39502e48a73f4d9891cd21a75dd37c84620594b69f7f98e` | Termux-compatible storage setup alias | In-repo script. Project license TBD. |
| `app/src/main/assets/scripts/toast.py` | 409 | `562ab712e3289dcb2452fcdf83d4c332e80a8694c61dffd5985b23b89a0d49b9` | Toast bridge command | In-repo script. Project license TBD. |
| `app/src/main/assets/scripts/vibrate.py` | 313 | `47204d6c18735adc948032757d8700ad4335a9f550094943f966ceb9eb1d900b` | Vibrate bridge command | In-repo script. Project license TBD. |

## Notes

- The app downloads external Linux rootfs images at runtime (Debian/Kali) from official upstream image hosts; those images are not bundled in this repository and have their own licenses/notices.
- Before release, verify exact upstream source/commit, build recipe, and license text for every bundled native binary and include required attributions.
