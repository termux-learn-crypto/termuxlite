#!/usr/bin/env python3
"""battery - Read Android battery status via the TermuxLite bridge."""
from _common import get


def main():
    print(get("/battery"))


if __name__ == "__main__":
    main()
