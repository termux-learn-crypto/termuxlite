"""Shared helper for TermuxLite bridge scripts."""
import os
import sys
import urllib.parse
import urllib.request


def bridge_port():
    return os.environ.get("TERMUXLITE_BRIDGE_PORT", "8765")


def url(path):
    return "http://127.0.0.1:%s%s" % (bridge_port(), path)


def post(path, data=b"", content_type="text/plain"):
    req = urllib.request.Request(url(path), data=data, method="POST")
    req.add_header("Content-Type", content_type)
    with urllib.request.urlopen(req, timeout=5) as resp:
        return resp.read().decode("utf-8")


def get(path):
    req = urllib.request.Request(url(path), method="GET")
    with urllib.request.urlopen(req, timeout=5) as resp:
        return resp.read().decode("utf-8")


def form(**kwargs):
    return urllib.parse.urlencode(kwargs).encode("utf-8")
