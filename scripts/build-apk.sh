#!/bin/bash
# Builds the debug APK: the engine .so (native/) with Qt's Android CMake, staged for :engine-service with
# androiddeployqt --aux-mode together with OpenSSL for Qt's TLS backend, FFmpeg for Qt Multimedia in place of Qt's own
# build of it, and Mudlet's version and commit for the About screen (res/values/engine_info.xml), then the app with
# Gradle. Bounded parallelism: the machine is shared. With STAGE_ONLY=1 it stops after staging, for
# scripts/build-release.sh, which merges the staged engines of several ABIs into one release.
#
# Usage: LIBMUDLET_BUILD_DIR=<a Mudlet build tree from scripts/build-libmudlet.sh> scripts/build-apk.sh [Gradle
# arguments, e.g. -PextractNativeLibs=true]
# Optional: QT_ROOT (~/Programs/Qt/6.12.0), ANDROID_ABI (arm64-v8a), ANDROID_SDK_ROOT (~/Android/Sdk), JAVA_HOME,
# OPENSSL_PREFIX (a prefix from scripts/build-openssl.sh, default native/openssl-<abi>, built there if missing),
# FFMPEG_PREFIX (a prefix from scripts/build-ffmpeg.sh, default native/ffmpeg-<abi>, built there if missing),
# RTC_PREFIX (where scripts/build-rtc.sh builds libmudletrtc, the UI process's WebRTC; native/rtc-<abi>),
# DEPLOY_DIR (where the engine is staged, emptied first; engine-service/qtdeploy), STAGE_ONLY=1 (stage, then stop).
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
qt=${QT_ROOT:-$HOME/Programs/Qt/6.12.0}
abi=${ANDROID_ABI:-arm64-v8a}
export ANDROID_SDK_ROOT=${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}
export ANDROID_NDK_ROOT=$ANDROID_SDK_ROOT/ndk/28.2.13676358
export JAVA_HOME=${JAVA_HOME:-/usr/lib/jvm/java-21-openjdk-amd64}
[ -n "${LIBMUDLET_BUILD_DIR:-}" ] \
    || { echo "Set LIBMUDLET_BUILD_DIR to a Mudlet build tree from scripts/build-libmudlet.sh" >&2; exit 1; }
libmudlet="$(realpath "$LIBMUDLET_BUILD_DIR")"
build="$root/native/build-android-$abi-mudlet"
deploy=$(realpath -m "${DEPLOY_DIR:-$root/engine-service/qtdeploy}")
openssl=${OPENSSL_PREFIX:-$root/native/openssl-$abi}
ffmpeg=${FFMPEG_PREFIX:-$root/native/ffmpeg-$abi}
rtc=${RTC_PREFIX:-$root/native/rtc-$abi}
ffmpeg_libs=(libavcodec.so libavformat.so libavutil.so libswresample.so libswscale.so) # sorted, as find's are below

if [ ! -f "$openssl/lib/libssl_3.so" ] || [ ! -f "$openssl/lib/libcrypto_3.so" ] \
        || [ ! -f "$openssl/include/openssl/ssl.h" ]; then
    ANDROID_ABI=$abi JOBS=${JOBS:-2} "$root/scripts/build-openssl.sh" "$openssl"
fi
# versions.txt, which build-ffmpeg.sh writes last, names the ABI and NDK a finished build is for and the script that
# built it
ndk_version=$(sed -n 's/^Pkg.Revision *= *//p' "$ANDROID_NDK_ROOT/source.properties")
if ! grep -qx "abi $abi, .*, NDK $ndk_version" "$ffmpeg/versions.txt" 2>/dev/null \
        || ! grep -qx "script $(sha256sum "$root/scripts/build-ffmpeg.sh" | cut -d' ' -f1)" "$ffmpeg/versions.txt"; then
    ANDROID_ABI=$abi JOBS=${JOBS:-2} QT_ROOT=$qt OPENSSL_PREFIX=$openssl "$root/scripts/build-ffmpeg.sh" "$ffmpeg"
fi
# Each run, as its build tree is kept: only what changed is built again
ANDROID_ABI=$abi JOBS=${JOBS:-2} OPENSSL_PREFIX=$openssl "$root/scripts/build-rtc.sh" "$rtc"
# Each run, so that an existing build tree takes OPENSSL_PREFIX too
"$qt/android_${abi//-/_}/bin/qt-cmake" -S "$root/native" -B "$build" -G Ninja -DCMAKE_BUILD_TYPE=RelWithDebInfo \
    -DQT_HOST_PATH="$qt/gcc_64" -DANDROID_SDK_ROOT="$ANDROID_SDK_ROOT" -DANDROID_NDK_ROOT="$ANDROID_NDK_ROOT" \
    -DANDROID_OPENSSL_DIR="$(realpath "$openssl/lib")" -DLIBMUDLET_BUILD_DIR="$libmudlet"
${NINJA:-ninja} -C "$build" -j2 engine

rm -rf "$deploy"
mkdir -p "$deploy/libs/$abi"
cp "$build/enginehost/libengine_$abi.so" "$deploy/libs/$abi/"
# The UI process loads it, not the engine's, but with the OpenSSL staged here, so it is packaged from here too
cp "$rtc/lib/libmudletrtc.so" "$deploy/libs/$abi/"
"$qt/gcc_64/bin/androiddeployqt" --input "$build/enginehost/android-engine-deployment-settings.json" \
    --output "$deploy" --aux-mode --android-platform android-36 2>&1 | { grep -v -i locale || true; }
# aux mode also writes a Gradle project and manifest template we do not use
rm -f "$deploy/build.gradle" "$deploy/settings.gradle" "$deploy/AndroidManifest.xml"
# androiddeployqt stages Qt's FFmpeg, which the plugin loads by file name: ours takes the place of each library of it
staged=$(find "$deploy/libs/$abi" -maxdepth 1 \( -name 'libav*.so' -o -name 'libsw*.so' -o -name 'libpostproc*.so' \) \
    -printf '%f\n' | sort | paste -sd ' ')
[ "$staged" = "${ffmpeg_libs[*]}" ] \
    || { echo "androiddeployqt staged the FFmpeg libraries '$staged', not build-ffmpeg.sh's ${ffmpeg_libs[*]}" >&2; exit 1; }
for lib in "${ffmpeg_libs[@]}"; do cp "$ffmpeg/lib/$lib" "$deploy/libs/$abi/$lib"; done
# The stubs through which Qt's FFmpeg reaches OpenSSL, which ours links itself, and Qt Multimedia's Android backend,
# which Qt uses only when QT_MEDIA_BACKEND asks for it: FFmpeg's is the default
dropped=("libQt6FFmpegStub-ssl_$abi.so" "libQt6FFmpegStub-crypto_$abi.so"
         "libplugins_multimedia_androidmediaplugin_$abi.so")
for lib in "${dropped[@]}"; do
    # A Qt built against an FFmpeg that links OpenSSL itself, as docs/licences.md builds one, has no stubs
    [[ $lib == libQt6FFmpegStub-* ]] && [ ! -e "$deploy/libs/$abi/$lib" ] && continue
    [ -f "$deploy/libs/$abi/$lib" ] || { echo "androiddeployqt staged no $lib: has Qt renamed it?" >&2; exit 1; }
    rm "$deploy/libs/$abi/$lib"
done
readelf="$ANDROID_NDK_ROOT/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf"
for so in "$deploy/libs/$abi"/*.so; do
    needed=$("$readelf" -dW "$so" | sed -n 's/.*(NEEDED).*\[\(.*\)\]/\1/p')
    for lib in $needed; do
        if [[ " ${dropped[*]} " == *" $lib "* ]]; then
            echo "$(basename "$so") needs $lib, which this script leaves out" >&2
            exit 1
        fi
    done
done
# Qt's loader loads every library libs.xml names before the engine, and fails the start on one that is not there
python3 - "$deploy/res/values/libs.xml" "$deploy/libs/$abi" "${dropped[@]}" <<'PY'
import os, re, sys
path, libs, dropped = sys.argv[1], sys.argv[2], set(sys.argv[3:])
with open(path, encoding="utf-8") as f:
    xml = f.read()
def array(m):
    files = m.group(1) == "load_local_libs"  # file names, ":" between them; the others name lib<name>.so
    file = (lambda n: n) if files else (lambda n: f"lib{n}.so")
    def item(i):
        abi, names = i.group(2).split(";", 1)
        kept = [n for n in (names.split(":") if files else [names]) if file(n) not in dropped]
        for n in kept:
            if not os.path.exists(os.path.join(libs, file(n))):
                sys.exit(f"{path} names {n}, which androiddeployqt did not stage in {libs}")
        return f"{i.group(1)}<item>{abi};{':'.join(kept)}</item>" if kept else ""
    return re.sub(r"(\n[ \t]*)<item>([^<]*)</item>", item, m.group(0))
xml, arrays = re.subn(r'<array name="(\w+)">.*?</array>', array, xml, flags=re.S)
left = [d for d in dropped if d in xml or f";{d[3:-3]}<" in xml]
if not arrays or left:
    sys.exit(f"{path}: no arrays read from it, or it still names {left}: has androiddeployqt changed how it writes it?")
with open(path, "w", encoding="utf-8") as f:
    f.write(xml)
PY

# For the app's About screen (docs/licences.md): Mudlet's version as its CMake set it (APP_VERSION and the cached
# APP_BUILD) and the commit of the checkout it was built from
cache="$libmudlet/CMakeCache.txt"
mudlet_src=$(sed -n 's/^CMAKE_HOME_DIRECTORY:INTERNAL=//p' "$cache")
[ -f "$mudlet_src/CMakeLists.txt" ] || { echo "$cache names no Mudlet source ('$mudlet_src')" >&2; exit 1; }
app_version=$(sed -n 's/^set(APP_VERSION \(.*\))$/\1/p' "$mudlet_src/CMakeLists.txt")
[ -n "$app_version" ] || { echo "no APP_VERSION in $mudlet_src/CMakeLists.txt" >&2; exit 1; }
engine_version="$app_version$(sed -n 's/^APP_BUILD:STRING=//p' "$cache")"
# empty for a source tree that is not a git checkout: the About screen then names no commit
engine_commit=$(git -C "$mudlet_src" rev-parse --verify -q HEAD || true)
xml_escape() { sed -e 's/&/\&amp;/g' -e 's/</\&lt;/g' -e 's/>/\&gt;/g' -e "s/'/\\\\'/g" <<< "$1"; }
mkdir -p "$deploy/res/values"
cat > "$deploy/res/values/engine_info.xml" <<EOF
<?xml version="1.0" encoding="utf-8"?>
<!-- Written by scripts/build-apk.sh. :app's About screen reads these, which lint of :engine-service alone cannot see -->
<resources xmlns:tools="http://schemas.android.com/tools" tools:ignore="UnusedResources">
    <string name="engine_version" translatable="false">$(xml_escape "$engine_version")</string>
    <string name="engine_commit" translatable="false">$engine_commit</string>
</resources>
EOF
if [ "${STAGE_ONLY:-0}" = 1 ]; then
    echo "Staged the $abi engine in $deploy"
    exit 0
fi

cd "$root"
./gradlew -Dorg.gradle.workers.max=2 -PandroidAbi="$abi" -PqtRoot="$qt" :app:assembleDebug "$@"
ls -l "$root/app/build/outputs/apk/debug/"
