#!/usr/bin/env python3
"""openurl - Open a URL in the Android browser via the TermuxLite bridge."""
import sys

from _common import post


def main():
    if len(sys.argv) < 2:
        print("Usage: openurl <url>", file=sys.stderr)
        sys.exit(1)
    url = sys.argv[1]
    if url.startswith("http://0.0.0.0:"):
        url = url.replace("http://0.0.0.0:", "http://127.0.0.1:", 1)
    print(post("/openurl", url.encode("utf-8")))


if __name__ == "__main__":
    main()
