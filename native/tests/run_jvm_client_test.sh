#!/bin/bash
# Runs the app's Kotlin protocol client (:protocol's JVM tests) against a desktop build of the engine: ENGINE, or by
# default the one CONTRIBUTING.md's "Test" builds in native/build-desktop-mudlet; and against the fake PC that stands
# in for Mudlet on a PC, through libmudletrtc, both built for the host into RTC_PREFIX (native/rtc-host) by
# scripts/build-rtc.sh, which keeps its build tree, so a run after the first rebuilds only what changed.
set -euo pipefail
# Gradle configures the Android modules too, which need the SDK
export ANDROID_HOME=${ANDROID_HOME:-$HOME/Android/Sdk}
export JAVA_HOME=${JAVA_HOME:-/usr/lib/jvm/java-21-openjdk-amd64}
native="$(cd "$(dirname "$0")/.." && pwd)"
# Absolute, as Gradle runs the tests in protocol/
engine="$(realpath -m "${ENGINE:-$native/build-desktop-mudlet/enginehost/engine}")"
rtc="$(realpath -m "${RTC_PREFIX:-$native/rtc-host}")"
HOST=1 JOBS=${JOBS:-2} "$native/../scripts/build-rtc.sh" "$rtc"
port=$(python3 -c 'import socket; s=socket.socket(); s.bind(("127.0.0.1",0)); print(s.getsockname()[1])')
python3 "$native/tests/fake_telnet.py" "$port" > /dev/null &
fake=$!
trap 'kill $fake 2>/dev/null' EXIT
sleep 0.5
cd "$native/.."
./gradlew :protocol:test --rerun \
    -Dorg.gradle.workers.max=2 \
    -PengineBin="$engine" -PfakePort="$port" \
    -PrtcLib="$rtc/lib/libmudletrtc.so" -PfakePc="$rtc/bin/fake-remote-pc" "$@"
