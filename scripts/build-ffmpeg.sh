#!/usr/bin/env bash
# Cross-compiles FFmpeg for Android with only what Mudlet's sound needs, as the shared libraries Qt Multimedia's
# FFmpeg backend loads, in place of Qt's own build of FFmpeg, which decodes every video format too and is six times
# the size. Qt's plugin is built against one FFmpeg release and calls into these libraries directly, so this builds
# that same release (checked against the one Qt for Android's SBOM names), with the same file names and symbol
# versions as Qt's. Writes <prefix>/lib/libavcodec.so, libavformat.so, libavutil.so, libswresample.so and
# libswscale.so, stripped and 16 KB page aligned, and <prefix>/versions.txt.
#
# What it decodes (docs/licences.md, "FFmpeg"): the audio formats and containers sounds and music come in, from
# local files and from http and https streams (MCMP's stream, over OpenSSL). No video: a video track in a sound file
# fails the file (docs/divergences.md, "Sound files with a video track").
#
# Usage: ANDROID_NDK_ROOT=... QT_ROOT=... OPENSSL_PREFIX=... scripts/build-ffmpeg.sh <prefix>
# The KEEP_WORK=1 build's <prefix>.work/install holds the headers too, for building Qt Multimedia's FFmpeg plugin
# against it (docs/licences.md, "Rebuilding the app with your own Qt").
# OPENSSL_PREFIX is a prefix from scripts/build-openssl.sh, for its headers and the libssl_3.so and libcrypto_3.so the
# APK ships. Optional: ANDROID_ABI (arm64-v8a or x86_64), ANDROID_API (28), JOBS (nproc), WORK_DIR (default
# <prefix>.work: a scratch directory for this script alone, as the whole directory is deleted when the script
# succeeds unless KEEP_WORK=1).
set -euo pipefail

prefix=$(realpath -m "${1:?usage: $0 <prefix>}")
abi=${ANDROID_ABI:-arm64-v8a}
api=${ANDROID_API:-28}
jobs=${JOBS:-$(nproc)}
work=$(realpath -m "${WORK_DIR:-$prefix.work}")

ffmpeg_version=9.0.1
ffmpeg_sha256=657dbf258cce6c0681714b6e40b8ca69e988c67ecfc2f7aab47574e6ebaceb38
libs=(libavcodec.so libavformat.so libavutil.so libswresample.so libswscale.so)

case $abi in
    arm64-v8a) arch=aarch64 cpu=armv8-a triple=aarch64-linux-android ;;
    x86_64) arch=x86_64 cpu=x86-64 triple=x86_64-linux-android ;;
    *) echo "ANDROID_ABI=$abi: only arm64-v8a and x86_64 are supported" >&2; exit 2 ;;
esac

qt=${QT_ROOT:?set QT_ROOT}
sboms=("$qt/android_${abi//-/_}"/sbom/qtmultimedia-*.spdx.json)
[ ${#sboms[@]} = 1 ] && [ -f "${sboms[0]}" ] \
    || { echo "no single Qt Multimedia SBOM in $qt/android_${abi//-/_}/sbom: is Qt Multimedia for $abi installed?" >&2; exit 1; }
sbom=${sboms[0]}
qt_ffmpeg=$(python3 -c 'import json, sys
print(next(p["versionInfo"] for p in json.load(open(sys.argv[1]))["packages"] if p["name"] == "FFmpeg"))' "$sbom")
[ "$qt_ffmpeg" = "$ffmpeg_version" ] || {
    echo "Qt's FFmpeg plugin is built against FFmpeg $qt_ffmpeg, this script builds $ffmpeg_version: move it to $qt_ffmpeg" >&2
    exit 1
}

openssl=$(realpath "${OPENSSL_PREFIX:?set OPENSSL_PREFIX to a prefix from scripts/build-openssl.sh}")
for f in include/openssl/ssl.h lib/libssl_3.so lib/libcrypto_3.so; do
    [ -f "$openssl/$f" ] || { echo "no $openssl/$f: is OPENSSL_PREFIX a prefix from scripts/build-openssl.sh?" >&2; exit 1; }
done

ndk=${ANDROID_NDK_ROOT:?set ANDROID_NDK_ROOT}
toolchain="$ndk/toolchains/llvm/prebuilt/linux-x86_64"
bin="$toolchain/bin"
[ -x "$bin/clang" ] || { echo "no NDK clang in $bin" >&2; exit 1; }

mkdir -p "$work/dl"
url="https://ffmpeg.org/releases/ffmpeg-$ffmpeg_version.tar.gz"
file="$work/dl/$(basename "$url")"
if [ ! -f "$file" ]; then
    curl -fsSL --retry 3 -o "$file.part" "$url"
    mv "$file.part" "$file"
fi
echo "$ffmpeg_sha256  $file" | sha256sum -c --quiet - || { echo "checksum mismatch: $url" >&2; exit 1; }
src="$work/ffmpeg"
rm -rf "$src"
mkdir -p "$src"
tar -xf "$file" -C "$src" --strip-components=1

# FFmpeg's configure links -lssl -lcrypto; these names lead the linker to OpenSSL's own SONAMEs, libssl_3.so and
# libcrypto_3.so, which the APK ships for Qt's TLS backend
ssl_link="$work/openssl-link"
mkdir -p "$ssl_link"
ln -sf "$openssl/lib/libssl_3.so" "$ssl_link/libssl.so"
ln -sf "$openssl/lib/libcrypto_3.so" "$ssl_link/libcrypto.so"

# The decoders: AAC (.m4a, .aac), AC-3, ALAC, AMR, APE, FLAC, GSM, MPEG audio (.mp3), Musepack, Opus, Vorbis,
# WavPack, WMA, TTA, and every PCM and ADPCM variant WAV, AIFF, AU and CAF carry. The demuxers: the containers those
# come in, Matroska also being WebM, and HLS with the MPEG-TS it carries, as internet radio streams (crypto: its AES).
# No encoders or muxers: the engine plays, and records nothing. Qt's own build's options otherwise (--disable-asm as
# Qt's, which keeps the libraries free of text relocations), with --enable-small, as decoding sound takes little of a
# phone's CPU; --disable-autodetect, so that nothing in the NDK's sysroot is picked up unasked.
decoders='aac,aac_fixed,aac_latm,ac3,ac3_fixed,eac3,alac,amrnb,amrwb,ape,flac,gsm,gsm_ms,mp1,mp1float,mp2,mp2float'
decoders+=',mp3,mp3float,mpc7,mpc8,opus,vorbis,wavpack,wmav1,wmav2,wmapro,wmalossless,tta,pcm_*,adpcm_*'
demuxers='aac,ac3,aiff,amr,ape,asf,au,caf,eac3,flac,hls,loas,matroska,mov,mp3,mpc,mpc8,mpegts,ogg,tta,w64,wav,wv'
parsers='aac,aac_latm,ac3,amr,flac,gsm,mpegaudio,opus,vorbis'
protocols='crypto,file,http,https,httpproxy,tcp,tls'
log="$work/ffmpeg.log"
if ! ( cd "$src" \
        && ./configure --prefix="$work/install" --target-os=android --arch="$arch" --cpu="$cpu" --enable-cross-compile \
            --sysroot="$toolchain/sysroot" --cc="$bin/$triple$api-clang" --cxx="$bin/$triple$api-clang++" \
            --ar="$bin/llvm-ar" --ranlib="$bin/llvm-ranlib" --nm="$bin/llvm-nm" --strip="$bin/llvm-strip" \
            --enable-shared --disable-static --enable-pic --disable-programs --disable-doc --disable-debug \
            --disable-avdevice --disable-avfilter --disable-asm --enable-small --disable-autodetect \
            --disable-everything --enable-swresample --enable-swscale --enable-network --enable-jni --enable-zlib \
            --enable-openssl --enable-decoder="$decoders" --enable-demuxer="$demuxers" --enable-parser="$parsers" \
            --enable-protocol="$protocols" \
            --extra-cflags="-I$openssl/include" --extra-ldflags="-L$ssl_link -Wl,-z,max-page-size=16384" \
        && make -j "$jobs" \
        && make install ) > "$log" 2>&1; then
    if [ -n "${GITHUB_ACTIONS:-}" ]; then
        # the work dir is gone when the job ends, so the whole log goes into the job's output
        echo "::group::ffmpeg.log"; cat "$log"; echo "::endgroup::"
        echo "::error::building FFmpeg failed; its log is in the group above"
    else
        tail -n 40 "$log" >&2
        echo "building FFmpeg failed; full log: $log" >&2
    fi
    exit 1
fi

# configure leaves out a component whose dependencies are missing with no more than a warning
for kind in decoder demuxer parser protocol; do
    names=${kind}s
    IFS=, read -ra listed <<< "${!names}"
    for name in "${listed[@]}"; do
        [[ $name == *'*'* ]] && continue
        grep -qx "#define CONFIG_${name^^}_${kind^^} 1" "$src/config_components.h" \
            || { echo "FFmpeg's configure left out the $kind $name: its log, $log, says why" >&2; exit 1; }
    done
done

# What the device's loader and Qt's plugin, which names each library by its SONAME, need. versions.txt, written
# last, is what scripts/build-apk.sh takes for a finished build
readelf="$bin/llvm-readelf"
rm -rf "${prefix:?}/lib" "$prefix/versions.txt"
mkdir -p "$prefix/lib"
for lib in "${libs[@]}"; do
    [ -f "$work/install/lib/$lib" ] || { echo "FFmpeg built no $lib" >&2; exit 1; }
    "$bin/llvm-strip" --strip-all -o "$prefix/lib/$lib" "$(realpath "$work/install/lib/$lib")"
    soname=$("$readelf" -dW "$prefix/lib/$lib" | sed -n 's/.*(SONAME).*\[\(.*\)\]/\1/p')
    [ "$soname" = "$lib" ] || { echo "$lib has the SONAME '$soname'; Qt's plugin needs $lib" >&2; exit 1; }
    aligns=$("$readelf" -lW "$prefix/lib/$lib" | awk '$1 == "LOAD" { print $NF }')
    [ -n "$aligns" ] || { echo "no LOAD segments read from $lib" >&2; exit 1; }
    for align in $aligns; do
        (( align >= 0x4000 )) || { echo "$lib has segments aligned to $align, below 16 KB" >&2; exit 1; }
    done
done
needed=$("$readelf" -dW "$prefix/lib/libavformat.so" | sed -n 's/.*(NEEDED).*\[\(.*\)\]/\1/p')
for lib in libssl_3.so libcrypto_3.so; do
    grep -qxF "$lib" <<< "$needed" || { printf 'libavformat.so does not need %s, but:\n%s\n' "$lib" "$needed" >&2; exit 1; }
done

cat > "$prefix/versions.txt" <<EOF
abi $abi, android-$api, NDK $(sed -n 's/^Pkg.Revision *= *//p' "$ndk/source.properties")
ffmpeg $ffmpeg_version (decoders $decoders; demuxers $demuxers; protocols $protocols)
script $(sha256sum "$0" | cut -d' ' -f1)
EOF

[ "${KEEP_WORK:-0}" = 1 ] || rm -rf "${work:?}"
echo "FFmpeg $ffmpeg_version for $abi in $prefix/lib"
