#!/usr/bin/env bash
# Builds libmudletrtc.so (native/rtc): libdatachannel's data channels and WebSockets for the UI process, with which the
# app plays through Mudlet on a PC (docs/protocol.md, "Playing through Mudlet on a PC"). For Android it links the OpenSSL
# that scripts/build-openssl.sh built for Qt, which the APK already carries; with HOST=1 it is built against the
# system's OpenSSL and JDK for :protocol's JVM tests, with the fake PC they connect to (native/rtc/tests).
# Writes <prefix>/lib/libmudletrtc.so and, with HOST=1, <prefix>/bin/fake-remote-pc.
#
# Usage: ANDROID_NDK_ROOT=... OPENSSL_PREFIX=<a prefix from build-openssl.sh> scripts/build-rtc.sh <prefix>
#        HOST=1 scripts/build-rtc.sh <prefix>
# Optional: ANDROID_ABI (arm64-v8a or x86_64), ANDROID_API (28), JOBS (nproc), WORK_DIR (default <prefix>.work: a
# scratch directory for this script alone, kept between runs for libdatachannel's checkout and build tree).
# FETCH_ONLY=1 builds nothing and needs no NDK: it writes libdatachannel's source, with the submodules it builds, as
# <prefix>/libdatachannel-<commit>.tar.gz, for scripts/build-source-bundle.sh.
set -euo pipefail

root="$(cd "$(dirname "$0")/.." && pwd)"
prefix=$(realpath -m "${1:?usage: $0 <prefix>}")
abi=${ANDROID_ABI:-arm64-v8a}
api=${ANDROID_API:-28}
jobs=${JOBS:-$(nproc)}
host=${HOST:-0}
work=$(realpath -m "${WORK_DIR:-$prefix.work}")

# v0.25.0, as Mudlet/Mudlet#13425 pins it for the PC's side; data channels only need these submodules
libdatachannel_commit=af4d275e6a61ba3da7ed83dec8d2edb63f51a2bc
submodules=(deps/plog deps/usrsctp deps/libjuice)

# GitHub now and then drops a fetch, which every APK build does
retry() {
    local try
    for try in 1 2 3; do
        "$@" && return
        [ "$try" = 3 ] || sleep $((try * 5))
    done
    return 1
}

src=$work/libdatachannel
if [ "$(git -C "$src" rev-parse -q --verify HEAD 2>/dev/null)" != "$libdatachannel_commit" ]; then
    rm -rf "$src"
    git init -q "$src"
    git -C "$src" remote add origin https://github.com/paullouisageneau/libdatachannel.git
    retry git -C "$src" fetch -q --depth 1 origin "$libdatachannel_commit"
    git -C "$src" checkout -q FETCH_HEAD
fi
# The superproject's commit pins each submodule's
retry git -C "$src" submodule update -q --init --depth 1 "${submodules[@]}"
# The About screen names the source of each by its commit, which moves with libdatachannel's
for module in "${submodules[@]}"; do
    commit=$(git -C "$src/$module" rev-parse HEAD)
    grep -q "$commit" "$root/app/src/main/assets/licences/notices.json" \
        || { echo "$module is at $commit, which app/src/main/assets/licences/notices.json does not name" >&2; exit 1; }
done

if [ "${FETCH_ONLY:-0}" = 1 ]; then
    mkdir -p "$prefix"
    out="$prefix/libdatachannel-$libdatachannel_commit.tar.gz"
    tar -C "$work" --exclude=.git --sort=name --mtime=@0 --owner=0 --group=0 --numeric-owner \
        -czf "$out" libdatachannel
    echo "libdatachannel's source is $out"
    exit 0
fi

if [ "$host" = 1 ]; then
    build=$work/build-host
    cmake -S "$root/native/rtc" -B "$build" -G Ninja -DCMAKE_BUILD_TYPE=RelWithDebInfo \
        -DLIBDATACHANNEL_SOURCE_DIR="$src" -DMUDLETRTC_FAKE_PC=ON
    target=(mudletrtc fake-remote-pc)
else
    ndk=${ANDROID_NDK_ROOT:?set ANDROID_NDK_ROOT}
    openssl=$(realpath "${OPENSSL_PREFIX:?set OPENSSL_PREFIX to a prefix from scripts/build-openssl.sh}")
    [ -f "$openssl/lib/libssl_3.so" ] || { echo "no libssl_3.so in $openssl/lib" >&2; exit 1; }
    # Of its own for each NDK and API level: an existing build tree keeps the compiler it was made with
    build=$work/build-android-$abi-$api-$(sed -n 's/^Pkg.Revision *= *//p' "$ndk/source.properties")
    cmake -S "$root/native/rtc" -B "$build" -G Ninja -DCMAKE_BUILD_TYPE=Release \
        -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" -DANDROID_ABI="$abi" \
        -DANDROID_PLATFORM="android-$api" -DLIBDATACHANNEL_SOURCE_DIR="$src" \
        -DOPENSSL_INCLUDE_DIR="$openssl/include" -DOPENSSL_SSL_LIBRARY="$openssl/lib/libssl_3.so" \
        -DOPENSSL_CRYPTO_LIBRARY="$openssl/lib/libcrypto_3.so" -DOPENSSL_USE_STATIC_LIBS=OFF
    target=(mudletrtc)
fi
ninja -C "$build" -j"$jobs" "${target[@]}"

mkdir -p "$prefix/lib"
# Not stripped, as the engine's: the app's build strips it and keeps its symbol table for Play
cp "$build/libmudletrtc.so" "$prefix/lib/"
if [ "$host" = 1 ]; then
    mkdir -p "$prefix/bin"
    cp "$build/fake-remote-pc" "$prefix/bin/"
fi
echo "Built $prefix/lib/libmudletrtc.so"
