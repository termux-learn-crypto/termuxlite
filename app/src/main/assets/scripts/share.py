#!/usr/bin/env python3
"""share - Open the Android share sheet via the TermuxLite bridge."""
import sys

from _common import form, post


def main():
    if len(sys.argv) < 2:
        print("Usage: share <text>", file=sys.stderr)
        sys.exit(1)
    text = " ".join(sys.argv[1:])
    print(post("/share", form(text=text), "application/x-www-form-urlencoded"))


if __name__ == "__main__":
    main()
