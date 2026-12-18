#!/usr/bin/env python3
"""toast - Show an Android toast via the TermuxLite bridge."""
import sys

from _common import form, post


def main():
    if len(sys.argv) < 2:
        print("Usage: toast <message>", file=sys.stderr)
        sys.exit(1)
    message = " ".join(sys.argv[1:])
    print(post("/toast", form(message=message), "application/x-www-form-urlencoded"))


if __name__ == "__main__":
    main()
