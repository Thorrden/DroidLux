#!/usr/bin/env bash
# Builds proot from source with the Android NDK and puts it in app/src/main/jniLibs/<abi>/
# as libproot.so and libproot-loader.so (Android only lets apps run files from nativeLibraryDir).
# talloc and libandroid-shmem are linked in statically, so nothing else is needed at runtime.
#
# Usage: ANDROID_NDK_HOME=/path/to/ndk scripts/build_proot.sh
# Needs: bash, make, gawk, readelf (binutils), python3, curl, unzip, tar. Runs on Linux (on Windows, use WSL).
# The same steps Termux uses to build its proot package; sources are pinned by SHA-256.
set -euo pipefail

PROOT_VERSION=5.1.107.105
PROOT_SHA256=d41ccba799f2998b19f13b89cf1bcc756cdd1f264f8d74f41fbf6bcf77990971
TALLOC_VERSION=2.5.0
TALLOC_SHA256=912afa237510ae542a7733998eb18a12bcda35ab6729c8e2ddb43e8d0ebab007
SHMEM_VERSION=0.7
SHMEM_SHA256=1e5ff8459bc0a8c229dd8a94b27d119987e09ef3414331c2b5ebfff20b98e867
API=29
APP_ID=${APP_ID:-dev.droidlux} # change this in a fork with its own applicationId

ROOT=$(cd "$(dirname "$0")/.." && pwd)
NDK=${ANDROID_NDK_HOME:-${ANDROID_NDK:-${ANDROID_NDK_ROOT:-}}}
[ -n "$NDK" ] || { echo "Set ANDROID_NDK_HOME to the NDK directory" >&2; exit 1; }
TOOLS=$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin
WORK=${WORK:-$ROOT/build/proot-src}
mkdir -p "$WORK/dl"

fetch() { # url file sha256
    local out=$WORK/dl/$2
    [ -f "$out" ] || curl -fsSL -o "$out" "$1"
    echo "$3  $out" | sha256sum -c --quiet - || { rm -f "$out"; echo "Checksum mismatch: $2" >&2; exit 1; }
}
fetch "https://github.com/termux/proot/archive/v$PROOT_VERSION.zip" proot.zip $PROOT_SHA256
fetch "https://www.samba.org/ftp/talloc/talloc-$TALLOC_VERSION.tar.gz" talloc.tar.gz $TALLOC_SHA256
fetch "https://github.com/termux/libandroid-shmem/archive/refs/tags/v$SHMEM_VERSION.tar.gz" shmem.tar.gz $SHMEM_SHA256

for pair in aarch64:arm64-v8a x86_64:x86_64; do
    arch=${pair%%:*}; abi=${pair#*:}
    B=$WORK/$arch; rm -rf "$B"; mkdir -p "$B/prefix/lib" "$B/prefix/include/sys"
    export CC="$TOOLS/$arch-linux-android$API-clang" AR="$TOOLS/llvm-ar" STRIP="$TOOLS/llvm-strip" OBJCOPY="$TOOLS/llvm-objcopy"

    # talloc, configured the way Termux does it (waf cannot run test programs when cross-compiling).
    tar -xzf "$WORK/dl/talloc.tar.gz" -C "$B"
    (cd "$B/talloc-$TALLOC_VERSION"
        cat > cross-answers.txt <<'EOF'
Checking uname sysname type: "Linux"
Checking uname machine type: "dontcare"
Checking uname release type: "dontcare"
Checking uname version type: "dontcare"
Checking simple C program: OK
building library support: OK
Checking for large file support: OK
Checking for -D_FILE_OFFSET_BITS=64: OK
Checking for WORDS_BIGENDIAN: OK
Checking for C99 vsnprintf: OK
Checking for HAVE_SECURE_MKSTEMP: OK
rpath library support: OK
-Wl,--version-script support: FAIL
Checking correct behavior of strtoll: OK
Checking correct behavior of strptime: OK
Checking for HAVE_IFACE_GETIFADDRS: OK
Checking for HAVE_IFACE_IFCONF: OK
Checking for HAVE_IFACE_IFREQ: OK
Checking getconf LFS_CFLAGS: OK
Checking for large file support without additional flags: OK
Checking for working strptime: OK
Checking for HAVE_SHARED_MMAP: OK
Checking for HAVE_MREMAP: OK
Checking for HAVE_INCOHERENT_MMAP: OK
Checking getconf large file support flags work: OK
EOF
        ./configure --prefix="$B/prefix" --disable-rpath --disable-python \
            --cross-compile --cross-answers=cross-answers.txt >/dev/null
        make -j"$(nproc)" >/dev/null
        "$AR" rcs "$B/prefix/lib/libtalloc.a" bin/default/talloc.c.5.o bin/default/lib/replace/replace.c.1.o bin/default/lib/replace/closefrom.c.1.o
        cp talloc.h "$B/prefix/include/")

    tar -xzf "$WORK/dl/shmem.tar.gz" -C "$B"
    (cd "$B/libandroid-shmem-$SHMEM_VERSION"
        # Key files go in the app's own cache, the folder the app also gives proot as PROOT_TMP_DIR.
        "$CC" -fPIC -std=c11 -O2 -D_PATH_TMP="\"/data/data/$APP_ID/cache/proot-tmp/\"" -c shmem.c -o shmem.o
        "$AR" rcs "$B/prefix/lib/libandroid-shmem.a" shmem.o
        cp shm.h "$B/prefix/include/sys/shm.h")

    unzip -q "$WORK/dl/proot.zip" -d "$B"
    # This file uses strcmp and memset without including string.h, an error with current NDK compilers.
    sed -i '1i #include <string.h>' "$B/proot-$PROOT_VERSION/src/extension/ashmem_memfd/ashmem_memfd.c"
    # The loader path is set at runtime through PROOT_LOADER, so the unbundled path is only a placeholder.
    # Flags go through the environment: on the command line they would replace proot's own -I flags.
    CPPFLAGS="-I$B/prefix/include -DARG_MAX=131072 -DVERSION=\\\"$PROOT_VERSION\\\"" \
    LDFLAGS="-L$B/prefix/lib -llog -landroid" \
    make -C "$B/proot-$PROOT_VERSION/src" -j"$(nproc)" proot loader/loader \
        PROOT_WITH_LIBANDROID_SHMEM=true PROOT_UNBUNDLE_LOADER=/nonexistent >/dev/null

    out=$ROOT/app/src/main/jniLibs/$abi; mkdir -p "$out"
    rm -f "$out"/libtalloc.so "$out"/libandroid-shmem.so
    "$STRIP" -o "$out/libproot.so" "$B/proot-$PROOT_VERSION/src/proot"
    "$STRIP" -o "$out/libproot-loader.so" "$B/proot-$PROOT_VERSION/src/loader/loader"
    echo "$abi: $(ls -l "$out" | tail -n +2 | awk '{print $9, $5}' | tr '\n' ' ')"
done
