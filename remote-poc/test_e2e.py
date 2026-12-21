#!/usr/bin/env python3
"""End to end on one machine: fake game <- engine host <- bridge <=WebRTC=> phone page in a headless browser, with
the introducing server between bridge and page only while they connect.

Usage: test_e2e.py <engine> <bridge> [webkit|chromium ...]
The engine runs offscreen with a private HOME and XDG dirs.
"""
import base64
import json
import os
import re
import shutil
import socket
import subprocess
import sys
import tempfile
import time

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "native", "tests"))
import fake_telnet  # noqa: E402
from protocol_client import Client  # noqa: E402
from playwright.sync_api import sync_playwright  # noqa: E402

failures = []


def check(cond, what):
    print(("PASS " if cond else "FAIL ") + what, flush=True)
    if not cond:
        failures.append(what)


def free_port():
    with socket.socket() as s:
        s.bind(("127.0.0.1", 0))
        return s.getsockname()[1]


def wait_until(pred, timeout, what):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        if pred():
            return True
        time.sleep(0.05)
    raise TimeoutError(what)


def main():
    engine, bridge_bin = sys.argv[1], sys.argv[2]
    browsers = sys.argv[3:] or ["webkit", "chromium"]
    tmp = tempfile.mkdtemp(prefix="remote-poc-")
    procs = []
    try:
        home = os.path.join(tmp, "home")
        env = dict(os.environ, QT_QPA_PLATFORM="offscreen", MUDLET_CONFIG_DIR=os.path.join(tmp, "config"),
                   MUDLET_PROFILE="Remote Test", HOME=home, XDG_CONFIG_HOME=os.path.join(home, ".config"),
                   XDG_DATA_HOME=os.path.join(home, ".local/share"), XDG_CACHE_HOME=os.path.join(home, ".cache"),
                   XDG_RUNTIME_DIR=os.path.join(tmp, "run"))
        os.makedirs(env["XDG_RUNTIME_DIR"], mode=0o700)
        sock = os.path.join(tmp, "engine.sock")
        procs.append(subprocess.Popen([engine, "--socket", sock], env=env, stdout=subprocess.DEVNULL,
                                      stderr=open(os.path.join(tmp, "engine.log"), "wb")))
        wait_until(lambda: os.path.exists(sock), 20, "engine socket")

        game = fake_telnet.start_in_thread()
        c = Client(sock)
        c.wait_for(lambda m: m["t"] == "synced", timeout=20)
        c.send({"t": "connect", "host": "127.0.0.1", "port": game})
        c.wait_for(lambda m: m["t"] == "tail" and m["text"].startswith("HP:100>"), timeout=30)
        c.close()

        port = free_port()
        server = f"http://127.0.0.1:{port}"
        procs.append(subprocess.Popen(["node", os.path.join(HERE, "signal", "server.mjs")],
                                      env=dict(os.environ, PORT=str(port), HOST="127.0.0.1", DEBUG="1"),
                                      stdout=open(os.path.join(tmp, "server.log"), "wb"), stderr=subprocess.STDOUT))
        bridge_log = os.path.join(tmp, "bridge.log")

        def start_bridge():
            seen = open(bridge_log, errors="replace").read().count("waiting for the phone") if os.path.exists(bridge_log) else 0
            p = subprocess.Popen([bridge_bin, "--engine-socket", sock, "--server", server,
                                  "--state", os.path.join(tmp, "bridge-state")] + ([] if not os.environ.get("UDP_PORT") else ["--udp-port", os.environ["UDP_PORT"]]),
                                 env=env, stdout=open(bridge_log, "ab"), stderr=subprocess.STDOUT)
            procs.append(p)
            wait_until(lambda: open(bridge_log, errors="replace").read().count("waiting for the phone") > seen, 20,
                       "bridge registered")
            return p

        bridge = start_bridge()
        url = re.search(r"^(http://\S+/#\S+)$", open(bridge_log).read(), re.M).group(1)
        pairing = json.loads(base64.urlsafe_b64decode(url.split("#", 1)[1] + "=="))

        with sync_playwright() as pw:
            for name in browsers:
                print(f"--- {name}", flush=True)
                browser = getattr(pw, name).launch()
                page = browser.new_page()
                status = page.locator("#status")
                output = page.locator("#output")

                page.goto(url)
                page.wait_for_function("document.getElementById('status').textContent.startsWith('Connected')", timeout=30000)
                check(True, f"{name}: connected: {status.text_content()}")
                check("#" not in page.url, f"{name}: the pairing secret left the address bar: {page.url}")
                page.wait_for_function("document.getElementById('output').textContent.includes('Bob tells you')", timeout=10000)
                check("Red bold normal green" in output.text_content(), f"{name}: the game's banner came through the engine")

                page.fill("#input", f"echo over webrtc {name}")
                page.press("#input", "Enter")
                page.wait_for_function(f"document.getElementById('output').textContent.includes('You said: over webrtc {name}')", timeout=10000)
                check(True, f"{name}: a command went to the game and its answer came back")

                # A dropped connection: the page reconnects and gets only what it missed
                before = output.text_content().count(f"You said: over webrtc {name}")
                # Killed, as a PC losing power or its network would vanish: the page has to notice by itself
                bridge.kill()
                bridge.wait(10)
                page.wait_for_function("document.getElementById('status').textContent.includes('reconnecting')", timeout=15000)
                bridge = start_bridge()
                try:
                    page.wait_for_function("document.getElementById('status').textContent.startsWith('Connected')", timeout=30000)
                except Exception:
                    print("page status:", status.text_content())
                    print("page state:", page.evaluate("() => ({connecting, peer: peer && [peer.signalingState, peer.iceGatheringState, peer.connectionState], channel: channel && channel.readyState, vis: document.visibilityState})"))
                    raise
                page.wait_for_function("document.getElementById('status').textContent.startsWith('Connected')", timeout=30000)
                page.fill("#input", f"echo again {name}")
                page.press("#input", "Enter")
                page.wait_for_function(f"document.getElementById('output').textContent.includes('You said: again {name}')", timeout=10000)
                text = output.text_content()
                check(text.count(f"You said: over webrtc {name}") == before == 1 and text.count("Bob tells you") == 1,
                      f"{name}: reconnected after the bridge restarted, no line twice "
                      f"(echo {before} -> {text.count(f'You said: over webrtc {name}')}, tell {text.count('Bob tells you')})")

                # A server that swaps in its own answer is caught by the pinned fingerprint
                bad = dict(pairing, fp="00:" * 31 + "00")
                page.goto(url.split("#")[0] + f"?n={time.monotonic_ns()}#" + base64.urlsafe_b64encode(json.dumps(bad).encode()).decode().rstrip("="))
                page.wait_for_function("document.getElementById('status').className === 'bad'", timeout=30000)
                check("did not come from your PC" in status.text_content(), f"{name}: a wrong PC fingerprint is refused: {status.text_content()}")

                # A phone without the secret is refused by the PC
                bad = dict(pairing, k="A" * 43)
                page.goto(url.split("#")[0] + f"?n={time.monotonic_ns()}#" + base64.urlsafe_b64encode(json.dumps(bad).encode()).decode().rstrip("="))
                page.wait_for_function("document.getElementById('status').className === 'bad'", timeout=30000)
                check("doesn't recognise this phone" in status.text_content(), f"{name}: an unpaired phone is refused: {status.text_content()}")

                # The PC offline
                bridge.terminate()
                bridge.wait(10)
                time.sleep(0.5)
                page.goto(url.replace("/#", f"/?n={time.monotonic_ns()}#"))
                page.wait_for_function("document.getElementById('status').className === 'bad'", timeout=30000)
                check("isn't online" in status.text_content(), f"{name}: an offline PC is reported: {status.text_content()}")
                bridge = start_bridge()
                browser.close()
    except Exception as e:
        check(False, f"stopped: {e!r}")
        try:
            print("page status:", page.locator("#status").text_content())
        except Exception:
            pass
    finally:
        for p in procs:
            if p.poll() is None:
                p.terminate()
                try:
                    p.wait(10)
                except subprocess.TimeoutExpired:
                    p.kill()
        print("bridge log:\n" + open(os.path.join(tmp, "bridge.log"), errors="replace").read()[-3000:] if os.path.exists(os.path.join(tmp, "bridge.log")) else "")
        if os.path.exists(os.path.join(tmp, "server.log")):
            print("server log:\n" + open(os.path.join(tmp, "server.log"), errors="replace").read()[-3000:])
        shutil.rmtree(tmp, ignore_errors=True)
    print(f"{len(failures)} failed" if failures else "all passed")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
