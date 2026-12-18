#!/usr/bin/env python3
"""vibrate - Vibrate the device via the TermuxLite bridge."""
import sys

from _common import form, post


def main():
    ms = sys.argv[1] if len(sys.argv) > 1 else "120"
    print(post("/vibrate", form(ms=ms), "application/x-www-form-urlencoded"))


if __name__ == "__main__":
    main()
