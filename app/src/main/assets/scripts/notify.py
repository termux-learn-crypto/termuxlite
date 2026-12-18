#!/usr/bin/env python3
"""notify - Post an Android notification via the TermuxLite bridge."""
import sys

from _common import form, post


def main():
    if len(sys.argv) < 2:
        print("Usage: notify <title> [body]", file=sys.stderr)
        sys.exit(1)
    title = sys.argv[1]
    body = " ".join(sys.argv[2:])
    print(post("/notify", form(title=title, body=body), "application/x-www-form-urlencoded"))


if __name__ == "__main__":
    main()
