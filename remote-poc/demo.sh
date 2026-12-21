#!/usr/bin/env bash
# Runs the proof of concept on this PC for a phone on the same Wi-Fi: the engine host (offscreen, private HOME and
# XDG dirs), the introducing server on port $PORT (8765), and the bridge, which prints the QR code to scan.
# Usage: remote-poc/demo.sh [game-host game-port]   (without a game, the tests' fake game server)
# The phone connects to UDP port $UDP_PORT (50505), which the PC's firewall has to let in.
# PUBLIC_URL=https://... puts that address, such as an ngrok tunnel to $PORT, in the QR code instead of the LAN one.
# Needs the engine (native/build-desktop-mudlet) and bridge (remote-poc/bridge/build) built, and node and python3.
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
engine=${ENGINE:-$here/../native/build-desktop-mudlet/enginehost/engine}
bridge=${BRIDGE:-$here/bridge/build/mudlet-remote-bridge}
port=${PORT:-8765}
state=$here/.demo
lan=$(ip -4 route get 1.1.1.1 | awk '{for (i = 1; i < NF; i++) if ($i == "src") print $(i + 1)}')

mkdir -p "$state/home" "$state/run"
chmod 700 "$state/run"
export QT_QPA_PLATFORM=offscreen HOME=$state/home XDG_CONFIG_HOME=$state/home/.config \
    XDG_DATA_HOME=$state/home/.local/share XDG_CACHE_HOME=$state/home/.cache XDG_RUNTIME_DIR=$state/run \
    MUDLET_CONFIG_DIR=$state/config MUDLET_PROFILE="Remote Demo"
sock=$state/engine.sock

trap 'kill $(jobs -p) 2>/dev/null; wait' EXIT
"$engine" --socket "$sock" 2> "$state/engine.log" &
PORT=$port HOST=0.0.0.0 node "$here/signal/server.mjs" &

# Connects the engine to the game, and keeps the fake game running when there is none
PYTHONPATH=$here/../native/tests python3 - "$sock" "$@" <<'EOF' &
import os, sys, time
import fake_telnet
from protocol_client import Client
sock = sys.argv[1]
host, port = (sys.argv[2], int(sys.argv[3])) if len(sys.argv) > 3 else ("127.0.0.1", fake_telnet.start_in_thread())
deadline = time.monotonic() + 20
while not os.path.exists(sock) and time.monotonic() < deadline:
    time.sleep(0.05)
c = Client(sock)
c.wait_for(lambda m: m["t"] == "synced", timeout=20)
c.send({"t": "connect", "host": host, "port": port})
c.wait_for(lambda m: m["t"] == "status" and m["key"] == "connection" and m["value"] == "connected", timeout=30)
c.close()
print(f"engine connected to {host}:{port}", flush=True)
while True:
    time.sleep(3600)
EOF

until (exec 3<>"/dev/tcp/127.0.0.1/$port") 2>/dev/null; do sleep 0.1; done
"$bridge" --engine-socket "$sock" --server "http://127.0.0.1:$port" --phone-server "${PUBLIC_URL:-http://$lan:$port}" --udp-port "${UDP_PORT:-50505}" --state "$state/bridge" &
# Waiting here, not in the foreground, lets a signal reach the trap
wait $!
