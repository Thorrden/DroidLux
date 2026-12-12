#!/usr/bin/env python3
"""Fetch Termux's proot + libtalloc, verify sha256 against the signed-repo index,
and drop them into app/src/main/jniLibs as lib*.so (Android only lets apps exec
files from nativeLibraryDir since Android 10).

Usage: python scripts/fetch_proot.py   (needs curl on PATH)
"""
import hashlib, io, os, posixpath, subprocess, sys, tarfile

REPO = "https://packages-cf.termux.dev/apt/termux-main"
ABIS = {"aarch64": "arm64-v8a", "x86_64": "x86_64"}
ROOT = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "jniLibs")


def curl(url: str) -> bytes:
    # Termux's CDN rejects Python's default client; plain curl is accepted.
    return subprocess.run(["curl", "-fsSL", url], check=True, capture_output=True).stdout


def package(index: str, name: str) -> dict:
    for block in index.split("\n\n"):
        f = dict(l.split(": ", 1) for l in block.splitlines() if ": " in l and not l.startswith(" "))
        if f.get("Package") == name:
            return f
    sys.exit(f"{name} not in index")


def deb_data(deb: bytes) -> tarfile.TarFile:
    assert deb[:8] == b"!<arch>\n", "not a .deb"
    pos = 8
    while pos < len(deb):
        name = deb[pos:pos + 16].decode().strip().rstrip("/")
        size = int(deb[pos + 48:pos + 58])
        body = deb[pos + 60:pos + 60 + size]
        if name.startswith("data.tar"):
            return tarfile.open(fileobj=io.BytesIO(body))
        pos += 60 + size + (size & 1)
    sys.exit("no data.tar in deb")


def member(tar: tarfile.TarFile, suffix: str) -> bytes:
    m = next(m for m in tar.getmembers() if m.name.endswith(suffix) and (m.isfile() or m.issym()))
    while m.issym():  # libtalloc.so.2 -> libtalloc.so.2.x.y
        target = posixpath.normpath(posixpath.join(posixpath.dirname(m.name), m.linkname))
        m = next(x for x in tar.getmembers() if posixpath.normpath(x.name) == target)
    return tar.extractfile(m).read()


def patch_needed(elf: bytes) -> bytes:
    # Android's linker only finds lib*.so in nativeLibraryDir; rename the
    # DT_NEEDED string in place (same length, NUL padded).
    old = b"libtalloc.so.2\0"
    assert elf.count(old) == 1, "unexpected DT_NEEDED layout"
    return elf.replace(old, b"libtalloc.so\0\0\0")


def main() -> None:
    for arch, abi in ABIS.items():
        index = curl(f"{REPO}/dists/stable/main/binary-{arch}/Packages").decode()
        out = os.path.join(ROOT, abi)
        os.makedirs(out, exist_ok=True)
        files = {}
        for name in ("proot", "libtalloc", "libandroid-shmem"):
            meta = package(index, name)
            deb = curl(f"{REPO}/{meta['Filename']}")
            if hashlib.sha256(deb).hexdigest() != meta["SHA256"]:
                sys.exit(f"sha256 mismatch for {arch}/{name}")
            tar = deb_data(deb)
            if name == "proot":
                files["libproot.so"] = patch_needed(member(tar, "/bin/proot"))
                files["libproot-loader.so"] = member(tar, "/libexec/proot/loader")
                print(f"{abi}: proot {meta['Version']}")
            elif name == "libtalloc":
                files["libtalloc.so"] = member(tar, "/lib/libtalloc.so.2")
            else:
                files["libandroid-shmem.so"] = member(tar, "/lib/libandroid-shmem.so")
        for fname, data in files.items():
            with open(os.path.join(out, fname), "wb") as fh:
                fh.write(data)
    print("done ->", os.path.abspath(ROOT))


if __name__ == "__main__":
    main()
