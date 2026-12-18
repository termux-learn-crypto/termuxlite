#!/usr/bin/env python3
"""setup-storage - Open Android 'all files access' settings for TermuxLite."""
from _common import post


def main():
    print(post("/setup-storage"))


if __name__ == "__main__":
    main()
