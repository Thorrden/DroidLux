#!/usr/bin/env python3
"""Fetch brand logos from Simple Icons (CC0 data; the marks remain their owners' trademarks)
and write them as Android vector drawables: res/drawable/logo_<id>.xml.

Usage: python scripts/fetch_logos.py   (needs curl on PATH)
"""
import json, os, re, subprocess, unicodedata

VERSION = "16.40.0"
CDN = f"https://cdn.jsdelivr.net/npm/simple-icons@{VERSION}"
OUT = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "res", "drawable")

# catalog id -> Simple Icons slug
LOGOS = {
    "ubuntu": "ubuntu", "alpine": "alpinelinux",
    "neofetch": "linux", "htop": "htop", "git": "git", "python": "python", "node": "nodedotjs",
    "code-server": "coder", "xfce": "xfce", "firefox": "firefoxbrowser", "libreoffice": "libreoffice", "gimp": "gimp",
    "tmux": "tmux", "zsh": "zsh", "vim": "vim", "neovim": "neovim", "rust": "rust", "go": "go", "java": "openjdk",
    "sqlite": "sqlite", "ffmpeg": "ffmpeg", "chromium": "chromium", "thunderbird": "thunderbird", "inkscape": "inkscape",
    "krita": "krita", "vlc": "vlcmediaplayer", "gcc": "gnu", "nano": "gnu", "btop": "linux", "geany": "linux",
    # systems: one logo per family of versions (the app falls back from "debian-13" to "debian")
    "debian": "debian", "kali": "kalilinux", "devuan": "devuan", "mint": "linuxmint", "arch": "archlinux",
    "cachyos": "cachyos", "fedora": "fedora", "centos": "centos", "rocky": "rockylinux", "alma": "almalinux",
    "oracle": "oracle", "amazon": "amazonwebservices", "openeuler": "openeuler", "opensuse": "opensuse", "void": "voidlinux",
    "gentoo": "gentoo", "alt": "linux", "slackware": "slackware", "plamo": "linux", "busybox": "linux", "nixos": "nixos",
    # more software
    "synaptic": "debian", "mousepad": "xfce", "ristretto": "xfce", "evince": "gnome", "xarchiver": "linux",
    "galculator": "linux", "falkon": "kde", "filezilla": "filezilla", "transmission": "linux", "hexchat": "linux",
    "keepassxc": "keepassxc", "audacity": "audacity", "mpv": "mpv", "blender": "blender", "micro": "linux",
    "emacs": "gnuemacs", "mc": "linux", "ranger": "linux", "fish": "fishshell", "cmatrix": "linux", "net-tools": "curl",
    "openssh": "openssh", "adb": "android", "clang": "llvm", "cmake": "cmake", "ruby": "ruby", "php": "php", "lua": "lua",
    "nginx": "nginx", "mariadb": "mariadb", "postgresql": "postgresql",
}


def curl(url: str) -> bytes:
    return subprocess.run(["curl", "-fsSL", url], check=True, capture_output=True).stdout


def slug(title: str) -> str:  # Simple Icons' titleToSlug
    s = title.lower().replace("+", "plus").replace(".", "dot").replace("&", "and")
    s = unicodedata.normalize("NFD", s).encode("ascii", "ignore").decode()
    return re.sub(r"[^a-z0-9]", "", s)


def main() -> None:
    data = json.loads(curl(f"{CDN}/data/simple-icons.json"))
    icons = data["icons"] if isinstance(data, dict) else data
    hexes = {i.get("slug") or slug(i["title"]): i["hex"] for i in icons}
    for cid, s in LOGOS.items():
        try:
            svg = curl(f"{CDN}/icons/{s}.svg").decode()
        except subprocess.CalledProcessError:
            print("no logo for", cid, "(", s, ") - the app shows a letter instead")
            continue
        d = re.search(r'<path d="([^"]+)"', svg).group(1)
        assert re.fullmatch(r"[0-9MmLlHhVvCcSsQqTtAaZz.,\-\se]+", d), f"unexpected path data in {s}"
        xml = (
            '<?xml version="1.0" encoding="utf-8"?>\n'
            f"<!-- {s} from Simple Icons {VERSION} (CC0). Trademark of its owner. -->\n"
            '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            '    android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">\n'
            f'    <path android:fillColor="#FF{hexes[s]}" android:pathData="{d}" />\n'
            "</vector>\n"
        )
        with open(os.path.join(OUT, f"logo_{cid.replace('-', '_')}.xml"), "w", encoding="utf-8") as fh:
            fh.write(xml)
        print(cid, s, hexes[s])


if __name__ == "__main__":
    main()
