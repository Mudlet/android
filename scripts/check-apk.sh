#!/bin/bash
# Checks each debug APK in a directory: that it holds Qt and the engine library, which exports only what
# native/enginehost/libengine.map names, OpenSSL as Qt's TLS backend loads it, and scripts/build-ffmpeg.sh's FFmpeg,
# that its libraries are 16 KB aligned (their offsets in the APK and their load segments), that they are stored or
# compressed as the manifest's extractNativeLibs says, that its launcher icon is an adaptive icon with a monochrome
# layer, that Play can offer it to TVs (a banner, the TV launcher's entry, no required feature), and that it lists the
# licence of each library and Gradle module it bundles
# (scripts/check-licences.py); then writes each APK's size, its size on the device, and OpenSSL's share, to
# $GITHUB_STEP_SUMMARY (or stdout); with SIZE_BUDGET, checks each APK's size against that line of
# scripts/apk-size-budget.txt (scripts/check-apk-size.sh). CI runs it through .github/actions/check-apk.
#
# Usage: scripts/check-apk.sh [apk-dir]   (default app/build/outputs/apk/debug)
# Optional: ABI (arm64-v8a), EXTRACTED=true for an APK built with -PextractNativeLibs=true, ENGINE (libengine: the
# engine library without its ABI suffix), TITLE (the summary's heading), SIZE_BUDGET (a name in
# scripts/apk-size-budget.txt, for every APK in the directory), ANDROID_SDK_ROOT (~/Android/Sdk),
# ANDROID_NDK_ROOT (its ndk/28.2.13676358), BUILD_TOOLS (its build-tools/37.0.0).
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
apk_dir=$(realpath "${1:-$root/app/build/outputs/apk/debug}")
ABI=${ABI:-arm64-v8a}
EXTRACTED=${EXTRACTED:-false}
ENGINE=${ENGINE:-libengine}
TITLE=${TITLE:-APK}
SIZE_BUDGET=${SIZE_BUDGET:-}
sdk=${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}
ndk=${ANDROID_NDK_ROOT:-$sdk/ndk/28.2.13676358}
BUILD_TOOLS=${BUILD_TOOLS:-$sdk/build-tools/37.0.0}
summary=${GITHUB_STEP_SUMMARY:-/dev/stdout}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

readelf="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf"
nm="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-nm"
aapt2="$BUILD_TOOLS/aapt2"
mb() { awk -v b="$1" 'BEGIN { printf "%.1f MB", b / 1000000 }'; }

# What the engine exports (the map's names are globs, as the linker reads them), and the JNI natives the app's Kotlin
# declares, in the class its file is named after, by JNI's names: Java_, the class with "_1" for "_" and "_" for "/",
# "_", the method with "_1" for "_"
exported_patterns=$(sed -n '/global:/,/local:/{s/^ *\([^ :]*\);$/\1/p}' "$root/native/enginehost/libengine.map")
[ -n "$exported_patterns" ] || { echo "::error::no global symbols read from native/enginehost/libengine.map"; exit 1; }
natives_in() {
  { grep -rl --include='*.kt' 'external fun' "$@" || [ $? = 1 ]; } | while read -r kt; do
      class=${kt#*/src/main/kotlin/}
      prefix="Java_$(sed 's/_/_1/g; s|/|_|g' <<< "${class%.kt}")_"
      sed -n 's/^[^/]*external fun \([A-Za-z0-9_]*\).*/\1/p' "$kt" | while read -r method; do
        echo "$prefix${method//_/_1}"
      done
    done
}
natives=$(natives_in "$root/engine-service/src/main/kotlin" "$root/app/src/main/kotlin")
[ -n "$natives" ] || { echo "::error::no external fun read from the app's Kotlin"; exit 1; }
rtc_natives=$(natives_in "$root/protocol/src/main/kotlin")
[ -n "$rtc_natives" ] || { echo "::error::no external fun read from :protocol's NativeRtc"; exit 1; }

cd "$apk_dir"
apks=(*.apk)
[ -f "${apks[0]}" ] || { echo "::error::no APK in $apk_dir"; exit 1; }
printf '### %s\n\n' "$TITLE" >> "$summary"
for apk in "${apks[@]}"; do
  libs="$work/$apk/lib/$ABI"
  unzip -q -o "$apk" "lib/$ABI/*.so" -d "$work/$apk" \
    || { echo "::error::cannot extract lib/$ABI/*.so from $apk"; exit 1; }
  tls_plugin=libplugins_tls_qopensslbackend_$ABI.so
  for lib in libQt6Core_$ABI.so libplugins_platforms_qtforandroid_$ABI.so libc++_shared.so \
             ${ENGINE}_$ABI.so $tls_plugin libcrypto_3.so libssl_3.so; do
    [ -f "$libs/$lib" ] || { echo "::error::$apk has no lib/$ABI/$lib"; exit 1; }
  done
  # Qt's OpenSSL backend, built against OpenSSL 3, dlopens "ssl" and "crypto" with the suffix "_3"
  # (qsslsocket_openssl_symbols.cpp) and refuses a runtime older than 3; the suffix is a string of its own.
  # Here-strings, not pipes into grep -q, which would end strings or nm early and fail under pipefail.
  grep -qxF _3 <<< "$(strings -a -n 2 "$libs/$tls_plugin")" \
    || { echo "::error::$apk: Qt's OpenSSL backend does not look for libssl_3.so: which OpenSSL was Qt built with?"; exit 1; }
  for lib in libcrypto_3.so libssl_3.so; do
    soname=$("$readelf" -dW "$libs/$lib" | sed -n 's/.*(SONAME).*\[\(.*\)\]/\1/p')
    [ "$soname" = "$lib" ] || { echo "::error::$apk: $lib has the SONAME '$soname'"; exit 1; }
  done
  grep -qxF libcrypto_3.so <<< "$("$readelf" -dW "$libs/libssl_3.so" | sed -n 's/.*(NEEDED).*\[\(.*\)\]/\1/p')" \
    || { echo "::error::$apk: libssl_3.so does not load libcrypto_3.so"; exit 1; }
  # A few of the functions Qt resolves (by name, so whatever their symbol version) before it takes the
  # backend as working
  crypto_symbols=$("$nm" -D --defined-only --format=just-symbols "$libs/libcrypto_3.so" | sed 's/@.*//')
  for sym in OpenSSL_version_num X509_verify_cert; do
    grep -qxF "$sym" <<< "$crypto_symbols" || { echo "::error::$apk: libcrypto_3.so does not export $sym"; exit 1; }
  done
  ssl_symbols=$("$nm" -D --defined-only --format=just-symbols "$libs/libssl_3.so" | sed 's/@.*//')
  for sym in SSL_CTX_new TLS_client_method SSL_connect; do
    grep -qxF "$sym" <<< "$ssl_symbols" || { echo "::error::$apk: libssl_3.so does not export $sym"; exit 1; }
  done
  openssl_version=$(grep -m1 -oE '^OpenSSL 3\.[0-9]+\.[0-9]+' <<< "$(strings -a "$libs/libcrypto_3.so")" || true)
  [ -n "$openssl_version" ] || { echo "::error::$apk: libcrypto_3.so is not OpenSSL 3"; exit 1; }
  openssl_size=$(( $(stat -c %s "$libs/libcrypto_3.so") + $(stat -c %s "$libs/libssl_3.so") ))
  # What the UI process plays through Mudlet on a PC with: NativeRtc's natives, and the OpenSSL it was built against
  [ -f "$libs/libmudletrtc.so" ] || { echo "::error::$apk has no lib/$ABI/libmudletrtc.so"; exit 1; }
  rtc_exports=$("$nm" -D --defined-only --format=just-symbols "$libs/libmudletrtc.so")
  missing=$(grep -vxF -f <(printf '%s\n' "$rtc_exports") <<< "$rtc_natives" || [ $? = 1 ])
  [ -z "$missing" ] || { echo "::error::$apk: libmudletrtc.so does not export $(paste -sd ' ' <<< "$missing")"; exit 1; }
  grep -qxF libssl_3.so <<< "$("$readelf" -dW "$libs/libmudletrtc.so" | sed -n 's/.*(NEEDED).*\[\(.*\)\]/\1/p')" \
    || { echo "::error::$apk: libmudletrtc.so does not load libssl_3.so"; exit 1; }
  # The engine exports only what native/enginehost/libengine.map names, and at least what is called from outside it:
  # main, which Qt looks up, and each JNI native the app's Kotlin declares
  exports=$("$nm" -D --defined-only --format=just-symbols "$libs/${ENGINE}_$ABI.so" | sed 's/@.*//')
  unlisted=$(grep -vx -f <(sed 's/?/./g; s/\*/.*/g' <<< "$exported_patterns") <<< "$exports" || [ $? = 1 ])
  [ -z "$unlisted" ] || { echo "::error::$apk: ${ENGINE}_$ABI.so exports $(wc -l <<< "$unlisted") symbols libengine.map does not name, such as $(head -3 <<< "$unlisted" | paste -sd ' ')"; exit 1; }
  missing=$(grep -vxF -f <(printf '%s\n' "$exports") <<< "main"$'\n'"$natives" || [ $? = 1 ])
  [ -z "$missing" ] || { echo "::error::$apk: ${ENGINE}_$ABI.so does not export $(paste -sd ' ' <<< "$missing")"; exit 1; }
  # Qt Multimedia plays through FFmpeg, and the FFmpeg is scripts/build-ffmpeg.sh's, not Qt's, which reaches OpenSSL
  # through stubs of Qt's
  [ -f "$libs/libplugins_multimedia_ffmpegmediaplugin_$ABI.so" ] \
    || { echo "::error::$apk has no Qt Multimedia FFmpeg plugin"; exit 1; }
  grep -qxF libssl_3.so <<< "$("$readelf" -dW "$libs/libavformat.so" | sed -n 's/.*(NEEDED).*\[\(.*\)\]/\1/p')" \
    || { echo "::error::$apk: libavformat.so does not load libssl_3.so: is it Qt's FFmpeg, not scripts/build-ffmpeg.sh's?"; exit 1; }
  # The plugin is built against Qt's FFmpeg: each function it calls, at the version nm gives, must be in ours, or it
  # fails to load and nothing plays
  ffmpeg_defined=$(for lib in libavcodec libavformat libavutil libswresample libswscale; do
      "$nm" -D --defined-only --format=just-symbols "$libs/$lib.so"; done | sed 's/@@/@/')
  unresolved=$("$nm" -D --undefined-only --format=just-symbols \
      "$libs/libplugins_multimedia_ffmpegmediaplugin_$ABI.so" | grep -E '^(av|sw)' | grep -vxFf <(echo "$ffmpeg_defined") || true)
  [ -z "$unresolved" ] || { echo "::error::$apk: the FFmpeg plugin needs what the APK's FFmpeg lacks: $(paste -sd ' ' <<< "$unresolved")"; exit 1; }
  # a 16 KB page device needs both: each library at a 16 KB offset in the APK, and 16 KB aligned segments
  "$BUILD_TOOLS/zipalign" -c -P 16 4 "$apk" \
    || { echo "::error::$apk does not store its libraries at 16 KB offsets"; exit 1; }
  sos=("$libs"/*.so)
  for so in "${sos[@]}"; do
    aligns=$("$readelf" -lW "$so" | awk '$1 == "LOAD" { print $NF }')
    [ -n "$aligns" ] || { echo "::error::no LOAD segments read from $so"; exit 1; }
    for a in $aligns; do
      (( a >= 0x4000 )) || { echo "::error::$apk: $(basename "$so") has segments aligned to $a, below 16 KB"; exit 1; }
    done
  done
  # zipalign -c passes compressed libraries; the installer extracts the libraries when the manifest's
  # extractNativeLibs is not false, and refuses compressed ones when it is
  stats=$(unzip -v "$apk" "lib/$ABI/*.so" \
    | awk '$8 ~ /^lib\// { n++; if ($2 != "Stored") d++; u += $1; c += $3 } END { print n+0, d+0, u+0, c+0 }')
  read -r count deflated raw packed <<< "$stats"
  (( count == ${#sos[@]} )) \
    || { echo "::error::$apk: unzip -v listed $count libraries, but ${#sos[@]} were extracted"; exit 1; }
  manifest=$("$aapt2" dump xmltree --file AndroidManifest.xml "$apk")
  grep -q 'E: application' <<< "$manifest" || { echo "::error::no <application> in $apk's manifest dump"; exit 1; }
  # The launcher icon, as icon and as roundIcon: an adaptive icon, with the monochrome layer Android 13's themed
  # icons need. The manifest names each by resource id, and the resource table gives the file of each id
  application=$(awk '/E: application/ { on = 1; next } on && /E: / { exit } on' <<< "$manifest")
  resources=$("$aapt2" dump resources "$apk")
  for attr in icon roundIcon; do
    id=$(sed -n "s/.*android:$attr([^)]*)=@\(0x[0-9a-f]*\).*/\1/p" <<< "$application")
    [ -n "$id" ] || { echo "::error::$apk: <application> has no android:$attr"; exit 1; }
    files=$(awk -v id="$id" '$1 == "resource" { on = ($2 == id); next }
                             on { for (i = 1; i < NF; i++) if ($i == "(file)") print $(i + 1) }' <<< "$resources")
    [ -n "$files" ] || { echo "::error::$apk: android:$attr is $id, which is no file in the resource table"; exit 1; }
    while read -r file; do
      tree=$("$aapt2" dump xmltree --file "$file" "$apk")
      grep -q 'E: adaptive-icon' <<< "$tree" || { echo "::error::$apk: android:$attr ($file) is not an adaptive icon"; exit 1; }
      for layer in background foreground monochrome; do
        grep -q "E: $layer" <<< "$tree" || { echo "::error::$apk: android:$attr ($file) has no $layer layer"; exit 1; }
      done
    done <<< "$files"
  done
  # Offered on TVs (docs/store-listing.md, "Android TV and Google TV"): leanback declared but not required, an activity
  # for the TV launcher, a banner, and no required hardware feature, any of which would keep Play from offering it to TVs
  grep -q 'android:banner(' <<< "$application" || { echo "::error::$apk: <application> has no android:banner for TVs"; exit 1; }
  badging=$("$aapt2" dump badging "$apk")
  # aapt2 lists the features indented, under "feature-group: label=''"; one a permission implies is listed as required
  grep -Eq "^ *uses-feature-not-required: name='android.software.leanback'" <<< "$badging" \
    || { echo "::error::$apk does not declare android.software.leanback as not required"; exit 1; }
  grep -q '^leanback-launchable-activity:' <<< "$badging" \
    || { echo "::error::$apk has no activity for the TV launcher (LEANBACK_LAUNCHER)"; exit 1; }
  required=$(sed -En "s/^ *uses-feature(-sdk-23)?: name='([^']*)'.*/\2/p" <<< "$badging" | paste -sd, -)
  [ -z "$required" ] || { echo "::error::$apk requires $required, which keeps Play from offering it to some devices"; exit 1; }
  flag=$(sed -n 's/.*:extractNativeLibs([^)]*)=\([a-z]*\).*/\1/p' <<< "$manifest")
  # each native library and Gradle module with its licence and the licence's text, as the About screen lists them
  python3 "$root/scripts/check-licences.py" --apk "$apk_dir/$apk" --abi "$ABI" \
    || { echo "::error::$apk does not list the licence of everything it bundles (above; docs/licences.md)"; exit 1; }
  apk_size=$(stat -c %s "$apk")
  if [ "$EXTRACTED" = true ]; then
    (( deflated == count )) \
      || { echo "::error::$apk compresses $deflated of its $count libraries, so useLegacyPackaging was not on"; exit 1; }
    [ "$flag" != false ] \
      || { echo "::error::$apk compresses its libraries, but its manifest has extractNativeLibs=false"; exit 1; }
    how="compressed to $(mb "$packed") and extracted at install"
    installed=$(( apk_size + raw ))
  else
    (( deflated == 0 )) \
      || { echo "::error::$apk compresses $deflated of its $count libraries, which the default build stores: is useLegacyPackaging on?"; exit 1; }
    [ "$flag" = false ] \
      || { echo "::error::$apk's manifest has extractNativeLibs=${flag:-unset}, so the installer extracts its libraries"; exit 1; }
    how="stored, loaded from the APK"
    installed=$apk_size
  fi
  echo "- \`$apk\`: $(mb "$apk_size"); \`lib/$ABI\`: $count libraries, $(mb "$raw"), $how" \
    "(extractNativeLibs=${flag:-unset}); on the device: $(mb "$installed"); of the libraries, $openssl_version" \
    "(\`libcrypto_3.so\`, \`libssl_3.so\`): $(mb "$openssl_size")" >> "$summary"
  if [ -n "$SIZE_BUDGET" ]; then "$root/scripts/check-apk-size.sh" "$SIZE_BUDGET" "$apk_dir/$apk"; fi
done
