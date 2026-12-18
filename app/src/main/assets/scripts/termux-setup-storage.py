#!/usr/bin/env python3
"""termux-setup-storage - Link ~/storage/* to Android shared storage."""
import os
import sys

from _common import get


def main():
    try:
        status = get("/storage-status").strip()
    except Exception as e:
        print("error: %s" % e, file=sys.stderr)
        sys.exit(1)
    if status != "granted":
        print("Storage access not granted. Run: setup-storage", file=sys.stderr)
        sys.exit(1)

    home = os.path.expanduser("~")
    storage = os.path.join(home, "storage")
    os.makedirs(storage, exist_ok=True)
    links = {
        "shared": "/sdcard",
        "downloads": "/sdcard/Download",
        "documents": "/sdcard/Documents",
        "dcim": "/sdcard/DCIM",
        "pictures": "/sdcard/Pictures",
        "music": "/sdcard/Music",
        "movies": "/sdcard/Movies",
    }
    for name, target in links.items():
        link = os.path.join(storage, name)
        try:
            if os.path.islink(link) or os.path.exists(link):
                os.remove(link)
            os.symlink(target, link)
            print("Created symlink: %s -> %s" % (link, target))
        except Exception as e:
            print("failed to create symlink %s: %s" % (link, e), file=sys.stderr)


if __name__ == "__main__":
    main()
