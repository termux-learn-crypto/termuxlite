#!/usr/bin/env python3
"""clip - Copy text to the Android clipboard via the TermuxLite bridge."""
import sys

from _common import post


def main():
    if len(sys.argv) < 2:
        print("Usage: clip <text>", file=sys.stderr)
        sys.exit(1)
    print(post("/clip", " ".join(sys.argv[1:]).encode("utf-8")))


if __name__ == "__main__":
    main()
