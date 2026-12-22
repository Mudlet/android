#!/usr/bin/env python3
"""Smoke test of the debug APK, on an emulator (CI's emulator jobs) or a device, from the
host through adb. The only test that runs the real engine on Android: a crash there, such as Lua 5.1's FORTIFY abort
in luaL_openlibs, passes every build-time check.

It installs and launches the app, then drives the UI through the debug build's SmokeTestReceiver
(app/src/debug) and checks, from what the UI holds and from the device:
  1. the UI starts the engine service, Qt comes up in the :engine process, and the UI attaches to it;
  2. the service runs in :engine, out of the foreground while no profile is open;
  3. connecting to fake_telnet.py on this host (10.0.2.2 from the emulator), as the profile list does, saves a
     profile, stores its password in the app's KeyStore-encrypted store and opens the profile with it: the profile
     starts, Mudlet's Lua is up, with luaL_openlibs and Mudlet's own Lua files, the service goes into the foreground,
     and Mudlet's auto-login sends the profile's login and then that password to the game, which logcat never shows;
  4. the game's coloured lines reach the UI with their colours;
  5. a Lua trigger fires on a game line, cecho()s on it (a function from Mudlet's Lua files) and its
     showNotification() reaches the UI and is posted as an Android notification;
  6. told that memory is short (am send-trim-memory), the engine saves the profile;
  7. a Geyser mini console a script makes reaches the UI, shown, with the line it cecho()s;
  8. a sound a script plays (playSoundFile) plays from :engine through Android's media stream (dumpsys audio), and goes
     on with the screen off; a sound in each format of native/tests/sounds plays, an MP3 stream over HTTPS
     and an HLS stream over HTTP; the first ttsSpeak() is spoken (ttsSpeechStarted), when the device has a TTS engine;
  9. two more profiles open beside the first, on the same game, and the engine's PSS (dumpsys meminfo) with one, two
     and three open goes to <out>/memory.json, to size ControlBridge::maxOpenProfiles by;
  10. with a scrollback length of 10,000 lines in the last of them, what the lines cost the UI's Java heap and the
     engine's PSS, the frames of a scroll through them (dumpsys gfxinfo; not on a TV, which a swipe would leave in touch
     mode), and a catch-up after the game wrote 10,000 lines while the UI was detached go to <out>/scrollback.json, to size ScrollbackBudget.screenLines by;
  11. after the :engine process is killed, the UI starts a new engine, attaches to it and takes the kill for Android
     stopping the engine in the background (EngineStopped.kt), which it explains;
  12. the profile's password is nowhere in logcat.
If a process of the app crashes, it stops there and gives the crash from logcat, symbolised with ndk-stack when
--symbols names the unstripped engine's directory and ANDROID_NDK_ROOT is set.

It runs the smoke build (app-<abi>-smoke.apk, scripts/build-release.sh) too: the release build, minified by R8,
with the same receiver. A PTB's is --package org.mudlet.mudlet.ptb.

usage: android_smoke.py --apk <app-debug.apk> --out <dir for logcat, screenshot, state> [--symbols <dir>]
                        [--package <application id, org.mudlet.mudlet>]
"""
import argparse
import base64
import functools
import http.server
import json
import os
import re
import shlex
import ssl
import subprocess
import sys
import tempfile
import threading
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import fake_telnet  # noqa: E402

# The application id; --package changes it, and the names after it, in main()
PKG = "org.mudlet.mudlet"


def set_package(package):
    global PKG, ENGINE_PROCESS, ACTIVITY, RECEIVER
    PKG = package
    ENGINE_PROCESS = PKG + ":engine"
    ACTIVITY = PKG + "/org.mudlet.android.ui.MainActivity"
    RECEIVER = PKG + "/org.mudlet.android.debug.SmokeTestReceiver"


set_package(PKG)
# The emulator's address for the host's loopback, where fake_telnet listens
HOST_FROM_EMULATOR = "10.0.2.2"
# The profile the test saves and opens, its character name, and a password for this run only
PROFILE = "Smoke"
LOGIN = "hero"
PASSWORD = "smoke-pw-" + os.urandom(6).hex()
BOLD = 1
RUN_STRIDE = 6
# After a profile has loaded, before its memory is read: Mudlet's Lua and the game's banner settle by then
MEMORY_SETTLE_S = 3


class SmokeFailure(Exception):
    pass


def adb(*args, check=True, timeout=120):
    result = subprocess.run(["adb", *args], capture_output=True, text=True, timeout=timeout)
    if check and result.returncode != 0:
        raise SmokeFailure(f"adb {' '.join(args)} failed ({result.returncode}): {result.stdout}{result.stderr}")
    return result.stdout


def shell(command, check=True):
    return adb("shell", command, check=check)


def install(apk, *flags):
    # Pushed, not streamed: a streamed install pipes the APK into `cmd package install`'s stdin, a tty on the API 28
    # emulator, and that transfer can stop partway, leaving the install waiting for bytes forever
    out = adb("install", "--no-streaming", "-r", *flags, apk, timeout=300)
    log(f"installed {os.path.basename(apk)}: {' '.join(out.split())}")


class Device:
    def __init__(self, out, apk, symbols):
        self.out = out
        self.apk = apk
        self.symbols = symbols
        self.logcat_path = os.path.join(out, "logcat.txt")
        self.logcat = None
        self.last_state = None

    def start_logcat(self):
        adb("logcat", "-c")
        self.logcat = subprocess.Popen(["adb", "logcat", "-v", "threadtime"], stdout=open(self.logcat_path, "w"),
                                       stderr=subprocess.STDOUT)

    def stop_logcat(self):
        if self.logcat:
            self.logcat.terminate()
            self.logcat.wait(10)

    def log_text(self):
        with open(self.logcat_path, errors="replace") as f:
            return f.read()

    def command(self, cmd, **extras):
        """Runs one SmokeTestReceiver command and returns the UI's state."""
        args = ["am", "broadcast", "-n", RECEIVER, "--es", "cmd", cmd]
        for key, value in extras.items():
            args += ["--ei" if isinstance(value, int) else "--es", key, str(value)]
        out = shell(" ".join(shlex.quote(a) for a in args))
        m = re.search(r'Broadcast completed: result=(-?\d+), data="([A-Za-z0-9+/=]*)"', out)
        if not m:
            raise SmokeFailure(f"the debug hook did not answer {cmd}: {out.strip()} (is this a debug APK?)")
        state = json.loads(base64.b64decode(m.group(2)))
        self.last_state = state
        if m.group(1) != "0":
            raise SmokeFailure(f"the UI refused {cmd}: {state.get('error')}")
        return state

    def crash(self):
        """A crash of the app's processes in logcat, symbolised if possible, or None."""
        log = self.log_text()
        fatal = re.search(r"^.*Fatal signal .*\(.*mudlet.*\).*$", log, re.M)
        if not fatal:
            return None
        time.sleep(5)  # debuggerd's report follows the signal
        lines = self.log_text().splitlines()
        aborts = [line for line in lines if re.search(r" F (libc|DEBUG) *: .*(FORTIFY|Abort message)", line)]
        frames = [line for line in lines if re.search(r" F DEBUG *: +#\d+ pc ", line)][:25]
        ndk = os.environ.get("ANDROID_NDK_ROOT")
        if self.symbols and ndk:
            # The libraries load from inside the APK, so a frame reads "base.apk (offset ...)": ndk-stack finds the
            # library at that offset in an APK of that name beside the unstripped libraries
            symbol_dir = tempfile.mkdtemp(prefix="smoke-symbols-")
            os.symlink(self.apk, os.path.join(symbol_dir, "base.apk"))
            for name in os.listdir(self.symbols):
                if name.endswith(".so"):
                    os.symlink(os.path.abspath(os.path.join(self.symbols, name)), os.path.join(symbol_dir, name))
            result = subprocess.run([os.path.join(ndk, "ndk-stack"), "-sym", symbol_dir, "-i", self.logcat_path],
                                    capture_output=True, text=True)
            with open(os.path.join(self.out, "crash-symbolised.txt"), "w") as f:
                f.write(result.stdout + result.stderr)
            symbolised = ndk_stack_frames(result.stdout)
            if symbolised:
                frames += ["ndk-stack, for the frames it could name (innermost function first):", *symbolised]
        return "\n".join([fatal.group(0), *aborts, *frames])

    def wait(self, what, pred, timeout):
        """Polls the UI's state until pred(state) holds; stops early if the app crashed."""
        deadline = time.monotonic() + timeout
        while True:
            state = self.command("state")
            if pred(state):
                return state
            report = self.crash()
            if report:
                hint = ""
                if "FORTIFY" in report:
                    hint = ("\nThis is bionic's FORTIFY abort. If it is in Lua 5.1 (luaL_openlibs), the Lua 5.1 FORTIFY "
                            "fix in scripts/build-libmudlet.sh was not in effect.")
                raise SmokeFailure(f"{PKG} crashed while waiting for {what}:\n{report}{hint}")
            if time.monotonic() > deadline:
                raise SmokeFailure(f"timed out after {timeout} s waiting for {what}; the UI holds:\n{summary(state)}")
            time.sleep(0.5)

    def screenshot(self, name):
        with open(os.path.join(self.out, name), "wb") as f:
            subprocess.run(["adb", "exec-out", "screencap", "-p"], stdout=f, timeout=60)


def ndk_stack_frames(text):
    """ndk-stack's output as one line a frame: "#03 strchr (string.h:244:16) <- traversetable (lgc.c:167:16)".

    Below each "#NN ..." line, ndk-stack gives a function and its source line for each function inlined there."""
    frames = []
    for line in text.splitlines():
        if re.match(r"#\d+ ", line):
            frames.append([line.split()[0]])
        elif frames and line.startswith(" ") and line.strip():
            frames[-1].append(line.strip())
    return [f"{frame[0]} " + " <- ".join(f"{function} ({os.path.basename(where)})"
                                        for function, where in zip(frame[1::2], frame[2::2]))
            for frame in frames if len(frame) > 2]


def summary(state):
    shown = dict(state)
    shown["lines"] = [line["text"] for line in state.get("lines", [])][-15:]
    return json.dumps(shown, indent=1, ensure_ascii=False)


def line_with(state, text):
    """A line the UI shows: one of its lines, or the tail below them (the line the engine may still add to)."""
    shown = state["lines"] + ([state["tail"]] if state.get("tail") else [])
    return next((line for line in shown if line["text"] == text), None)


def window_named(state, name, kind):
    """A script window the UI knows of, with the text of its last rows."""
    return next((w for w in state.get("windows", []) if w["name"] == name and w["kind"] == kind), None)


def runs_of(line):
    flat = line["runs"]
    return [flat[i:i + RUN_STRIDE] for i in range(0, len(flat) - RUN_STRIDE + 1, RUN_STRIDE)]


def run_at(line, index):
    return next((r for r in runs_of(line) if r[0] <= index < r[0] + r[1]), None)


def engine_pss(pid):
    """The engine process's total PSS in kB, from dumpsys meminfo."""
    out = shell(f"dumpsys meminfo {pid}")
    m = re.search(r"TOTAL PSS:\s+(\d+)", out) or re.search(r"^\s*TOTAL\s+(\d+)", out, re.M)
    if not m:
        raise SmokeFailure(f"no total PSS in dumpsys meminfo {pid}:\n{out[:2000]}")
    return int(m.group(1))


def app_java_heap(pid):
    """The UI process's Java heap in kB, from dumpsys meminfo's App Summary."""
    m = re.search(r"Java Heap:\s+(\d+)", shell(f"dumpsys meminfo {pid}"))
    return int(m.group(1)) if m else None


def frame_stats():
    """The UI's drawn frames since the last reset: dumpsys gfxinfo's count, janky share and percentiles."""
    out = shell(f"dumpsys gfxinfo {PKG}")
    stats = {}
    for key, pattern in (("frames", r"Total frames rendered:\s+(\d+)"), ("janky", r"Janky frames:\s+\d+ \(([\d.]+)%\)"),
                         ("p50ms", r"50th percentile:\s+(\d+)ms"), ("p90ms", r"90th percentile:\s+(\d+)ms"),
                         ("p99ms", r"99th percentile:\s+(\d+)ms")):
        m = re.search(pattern, out)
        stats[key] = float(m.group(1)) if m else None
    return stats


SCROLLBACK = 10000
CATCH_UP = 10000


def scrollback_costs(dev, engine_pid, result):
    """What a game's scrollback length of 10,000 lines costs: the screen's Java heap and the engine's PSS for the lines
    kept, the drawn frames of a scroll through them, and the catch-up of a UI that comes back after the game wrote
    10,000 lines in the background, in time and bytes. Only measured, to docs/architecture.md's "Costs", as the
    emulator's numbers are not a phone's."""
    dev.command("lua", code=f'setConsoleBufferSize("main", {SCROLLBACK}, 1000) clearWindow()')
    dev.wait("the console to empty", lambda s: s["linesKept"] == 0 and not s.get("tail"), 30)
    time.sleep(MEMORY_SETTLE_S)
    ui_pid = dev.command("state")["uiPid"]
    before = {"uiHeapKb": dev.command("heap")["heap"]["usedKb"], "uiDumpsysHeapKb": app_java_heap(ui_pid),
              "enginePssKb": engine_pss(engine_pid)}
    # From the engine's Lua, as the game's connection may have ended: lines of 60 characters in three colours
    started = time.monotonic()
    dev.command("lua", code='for i = 1, %d do cecho(string.format("<red>Line %%07d<reset> of the flood, some filler text '
                            'to look like a <cyan>room\\n", i)) end echo("FLOOD DONE\\n")' % (SCROLLBACK + 2000))
    state = dev.wait("the flood on screen", lambda s: line_with(s, "FLOOD DONE"), 300)
    flood_s = time.monotonic() - started
    time.sleep(MEMORY_SETTLE_S)
    state = dev.command("heap")
    kept = state["linesKept"]
    after = {"uiHeapKb": state["heap"]["usedKb"], "uiDumpsysHeapKb": app_java_heap(ui_pid),
             "enginePssKb": engine_pss(engine_pid)}
    result.update({"device": state["heap"], "maxLines": state["maxLines"],
                   "scrollbackStatus": state["status"].get("scrollback"), "linesKept": kept,
                   "floodSeconds": round(flood_s, 1), "before": before, "after": after,
                   "uiBytesPerLine": (after["uiHeapKb"] - before["uiHeapKb"]) * 1024 // max(kept, 1)})

    # Not on a TV: a swipe puts it in touch mode, where the instrumented tests' requestFocus() that follow is refused
    if "true" not in shell("pm has-feature android.software.leanback", check=False):
        shell("dumpsys gfxinfo " + PKG + " reset")
        width, height = map(int, re.search(r"(\d+)x(\d+)", shell("wm size")).groups())
        for _ in range(10):
            shell(f"input swipe {width // 2} {height // 4} {width // 2} {height * 2 // 3} 120")
        result["scrollFrames"] = frame_stats()
        result["byFont"] = []
        for round_ in range(4):
            for font in ("device", "bitstreamVeraSansMono", "ubuntuMono") if round_ % 2 == 0 else ("ubuntuMono", "bitstreamVeraSansMono", "device"):
                dev.command("font", code=font)
                time.sleep(3)
                dev.command("lua", code='echo("FONT\\n")')
                time.sleep(2)
                shell("dumpsys gfxinfo " + PKG + " reset")
                for _ in range(10):
                    shell(f"input swipe {width // 2} {height // 4} {width // 2} {height * 2 // 3} 120")
                result["byFont"].append({"font": font, "columns": dev.command("state").get("screenSize"), **frame_stats()})
        dev.command("font", code="device")

    # Lines the game writes while the UI is away: it detaches, and catches up as it comes back
    dev.command("lua", code='tempTimer(3, function() for i = 1, %d do echo("catch-up " .. i .. " of the lines the screen '
                            'missed in the background\\n") end echo("CATCH-UP DONE\\n") end)' % CATCH_UP)
    # The UI detaches as when its Activity stops, without leaving the app: on a TV the launcher or Settings would stay
    # in front, and take the focus from the instrumented tests that follow
    dev.command("detach")
    time.sleep(20)
    started = time.monotonic()
    dev.command("attach")
    state = dev.wait("the catch-up on screen", lambda s: line_with(s, "CATCH-UP DONE"), 120)
    result["catchUpSeconds"] = round(time.monotonic() - started, 1)
    sample = {"t": "line", "seq": 123456, "text": f"catch-up {CATCH_UP // 2} of the lines the screen missed in the background",
              "runs": [[0, 60, -1, -1, 0, 0]], "prompt": False, "time": 1766000000000, "replay": True}
    replayed = min(CATCH_UP, int(state["status"].get("scrollback") or 2000))
    result["catchUpLines"] = replayed
    result["catchUpBytesAbout"] = replayed * (4 + len(json.dumps(sample, separators=(",", ":"))))
    result["linesKeptAfterCatchUp"] = state["linesKept"]


# One AudioTrack or AAudio stream per line, its id (piid from API 30, ID before) ahead of its process
PLAYER = re.compile(r"\b(?:piid|ID):(\d+)\b.*?u/pid:\s*(\d+)/(\d+).*?state:\s*(\w+).*?usage=(\w+)")

# The engine's first sound keeps an output of its own, as Mudlet checks the media backend only then (TMediaVoice), and
# Qt's FFmpeg backend closes that output and opens another at each pass of a loop, so a tone shorter than the check
# would be seen between two outputs, the first gone or the next not yet started
TONE_SECONDS = 30

# A 440 Hz tone as a 16-bit mono WAV, written by Lua 5.1, which has no string.pack: one second, 440 whole cycles,
# repeated
TONE_LUA = (
    'local function le(n, b) local s = "" for _ = 1, b do s = s .. string.char(n % 256) n = math.floor(n / 256) end '
    'return s end '
    'local rate, samples = 8000, {} '
    'for i = 0, rate - 1 do local v = math.floor(math.sin(i * 2 * math.pi * 440 / rate) * 8000) '
    'if v < 0 then v = v + 65536 end samples[#samples + 1] = le(v, 2) end '
    f'local data = string.rep(table.concat(samples), {TONE_SECONDS}) '
    'local f = assert(io.open(getMudletHomeDir() .. "/smoke-tone.wav", "wb")) '
    'f:write("RIFF" .. le(36 + #data, 4) .. "WAVEfmt " .. le(16, 4) .. le(1, 2) .. le(1, 2) .. le(rate, 4) '
    '.. le(rate * 2, 4) .. le(2, 2) .. le(16, 2) .. "data" .. le(#data, 4) .. data) f:close() '
    'playSoundFile({name = getMudletHomeDir() .. "/smoke-tone.wav", loops = -1})'
)


# One second of the tone in each of the common formats scripts and games play sounds in (docs/licences.md, "FFmpeg"): made with
# ffmpeg, as native/tests/sounds/README.md says
SOUNDS = os.path.join(os.path.dirname(os.path.abspath(__file__)), "sounds")
SOUND_FILES = sorted(f for f in os.listdir(SOUNDS) if f.startswith("tone."))
assert SOUND_FILES, f"no tone.* in {SOUNDS}"
# Each goes to the device as hex in one argument of adb shell, which Linux caps at 128 KiB
assert all(os.path.getsize(os.path.join(SOUNDS, f)) <= 60_000 for f in SOUND_FILES), f"a tone.* in {SOUNDS} is over 60 kB"


def sound_lua(name, data):
    """Lua that writes data to the profile's folder as name, as hex, which a broadcast's extra carries, and plays it
    over and over, so that a pass ends and the next starts."""
    return (f'local path = getMudletHomeDir() .. "/smoke-format-{name}" '
            'local f = assert(io.open(path, "wb")) '
            f'f:write((("{data.hex()}"):gsub("%x%x", function(h) return string.char(tonumber(h, 16)) end))) f:close() '
            'playSoundFile({name = path, loops = -1})')


def check_sound_plays(dev, what, file, play, stop, playing_lua=None):
    """That the sound play() starts, looped, which Mudlet's events name file, plays one pass to its end and starts the next,
    with no media error naming it in logcat, and that playing_lua, if given, still finds it playing; then stop()s it.
    Each pass raises sysMediaStarted, and sysMediaFinished at its end, so one finished says nothing."""
    started = f"[smoke sound] sysMediaStarted {file}"
    playing = f"[smoke sound] playing {file}"

    def shown(s, text):
        return sum(text in line.get("text", "") for line in s.get("lines", []))

    def media_errors():
        return [ln for ln in dev.log_text().splitlines() if "media player error" in ln and f'/{file}"' in ln]

    play()
    try:
        dev.wait(f"{what} to play a pass and start the next", lambda s: shown(s, started) >= 2, 20)
    except SmokeFailure as e:
        raise SmokeFailure(f"{e}; the engine's media errors for it in logcat: {media_errors()[-3:]}")
    errors = media_errors()
    if errors:
        raise SmokeFailure(f"{what} played, but logcat has media errors for it: {errors[-3:]}")
    if playing_lua:
        dev.command("lua", code=f'if {playing_lua} then echo("{playing}\\n") end')
        dev.wait(f"{what} still playing", lambda s: shown(s, playing), 15)
    stop()


def serve_sounds(tls):
    """Serves native/tests/sounds on a port of this host the emulator reaches, over HTTPS with a new self-signed
    certificate when tls (Qt has FFmpeg verify none for the URL it opens), and returns the port."""
    handler = functools.partial(http.server.SimpleHTTPRequestHandler, directory=SOUNDS)
    server = http.server.ThreadingHTTPServer(("0.0.0.0", 0), handler)
    if tls:
        work = tempfile.mkdtemp()
        key, cert = os.path.join(work, "key.pem"), os.path.join(work, "cert.pem")
        subprocess.run(["openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-days", "2", "-subj",
                        f"/CN={HOST_FROM_EMULATOR}", "-keyout", key, "-out", cert], check=True, capture_output=True)
        ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        ctx.load_cert_chain(cert, key)
        server.socket = ctx.wrap_socket(server.socket, server_side=True)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    return server.server_address[1]


def engine_players(pid):
    """The (id, state, usage) of each audio player dumpsys audio lists for the process pid."""
    return [(int(m.group(1)), m.group(4), m.group(5)) for m in PLAYER.finditer(shell("dumpsys audio"))
            if m.group(3) == str(pid)]


def wait_for_player(pid, what, timeout):
    """The (id, usage) of each player of pid's that has started, once one has."""
    deadline = time.monotonic() + timeout
    while True:
        players = engine_players(pid)
        playing = [(player, usage) for player, state, usage in players if state == "started"]
        if playing:
            return playing
        if time.monotonic() > deadline:
            raise SmokeFailure(f"timed out after {timeout} s waiting for {what}; dumpsys audio lists for pid {pid}: "
                               f"{players}")
        time.sleep(0.5)


def check_engine_process(pid):
    """That the engine the UI is attached to is the one process named :engine."""
    pids = shell(f"pidof {ENGINE_PROCESS}", check=False).split()
    if pids != [str(pid)]:
        raise SmokeFailure(f"the UI is attached to pid {pid}, but {ENGINE_PROCESS} is {pids or 'not running'}")


LOG = None  # <out>/smoke.log: what this prints, for CI's job summary


def log(text):
    print(text, flush=True)
    if LOG:
        with open(LOG, "a") as f:
            f.write(text + "\n")


def step(text):
    log(f"--- {text}")


def ok(text):
    log(f"PASS {text}")


def run(dev, apk):
    port = fake_telnet.start_in_thread()
    step(f"fake game server on the host's port {port}, {HOST_FROM_EMULATOR}:{port} from the emulator")

    step("install and launch")
    install(apk, "-g")  # -g: POST_NOTIFICATIONS without the dialog
    for command in ("input keyevent KEYCODE_WAKEUP", "svc power stayon true", "wm dismiss-keyguard",
                    "settings put system screen_off_timeout 1800000"):
        shell(command, check=False)  # the UI detaches from the engine when its Activity stops
    dev.start_logcat()
    shell(f"am start -W -n {ACTIVITY}")

    step("the engine service, Qt in :engine, the UI attached")
    dev.command("start")
    state = dev.wait("the UI to attach to the libmudlet engine, with Qt up in :engine",
                     lambda s: s["link"].startswith("attached to pid") and s["status"].get("engineKind") == "libmudlet"
                     and "qtStartMsAfterAppOnCreate" in s["status"], 120)
    status = state["status"]
    engine_pid = state["enginePid"]
    check_engine_process(engine_pid)
    if engine_pid == state["uiPid"]:
        raise SmokeFailure("the engine runs in the UI's process")
    if status.get("serviceReadyWait") != "ok":
        raise SmokeFailure(f"the engine's main() did not get the service-ready call: {status.get('serviceReadyWait')}")
    ok(f"Qt up in {ENGINE_PROCESS} (pid {engine_pid}) {status['qtStartMsAfterAppOnCreate']} ms after "
       f"Application.onCreate, QPA {status.get('platform')}; the UI (pid {state['uiPid']}) is attached")

    state = dev.wait("the engine service in :engine, out of the foreground with no profile open",
                     lambda s: "foreground=false" in s["fgs"] and f"process={ENGINE_PROCESS}" in s["fgs"], 30)
    ok(f"engine service: {state['fgs']}")

    step(f"connect to {HOST_FROM_EMULATOR}:{port} as the profile '{PROFILE}': it is saved with a stored password and "
         "opened, it starts, and the game's lines arrive")
    dev.command("connect", host=HOST_FROM_EMULATOR, port=port, profile=PROFILE, login=LOGIN, password=PASSWORD)
    state = dev.wait("the profile to load and the game's banner to arrive",
                     lambda s: s["profileAnswer"] not in ("waiting", "ok")
                     or s["status"].get("profile", "").startswith("start failed")
                     or (s["status"].get("profile") == f"{PROFILE} loaded" and line_with(s, "bright blue 256 plain")), 180)
    if state["profileAnswer"] not in ("waiting", "ok"):
        raise SmokeFailure(f"the engine refused the profile: {state['profileAnswer']}")
    status = state["status"]
    if status["profile"].startswith("start failed"):
        raise SmokeFailure(f"the profile did not start: {status['profile']}")
    ok(f"profile '{PROFILE}' loaded in {status.get('profileLoadMs')} ms (Mudlet's Lua, luaL_openlibs and its Lua files)")
    if status.get("connection") != "connected":
        raise SmokeFailure(f"the game connection is '{status.get('connection')}'")
    red = line_with(state, "Red bold normal green")
    first = run_at(red, 0) if red else None
    if not first or first[1] != 8 or first[2] == -1 or not first[4] & BOLD:
        raise SmokeFailure(f"the banner's first line lacks its bold red run: {red}")
    green = run_at(red, red["text"].index("green"))
    if not green or green[2] in (-1, first[2]):
        raise SmokeFailure(f"the banner's first line lacks its green run: {red}")
    ok(f"coloured game lines in the UI: {red['text']!r} with runs {runs_of(red)}")
    listed = state["profiles"][0] if state["profiles"] else None
    expected = {"name": PROFILE, "host": HOST_FROM_EMULATOR, "port": port, "tls": False, "login": LOGIN,
                "autoReconnect": False}
    if listed != expected:
        raise SmokeFailure(f"the engine's profiles do not start with the one opened: {state['profiles']}")
    ok(f"the engine lists '{PROFILE}' first: {listed}")
    state = dev.wait("the engine service in the foreground with the profile open",
                     lambda s: "foreground=true" in s["fgs"] and f"process={ENGINE_PROCESS}" in s["fgs"], 30)
    ok(f"foreground service: {state['fgs']}")

    step("Mudlet's auto-login sends the profile's login, then the password the app stored and read back")
    deadline = time.monotonic() + 30
    while PASSWORD not in fake_telnet.RECEIVED:
        if time.monotonic() > deadline:
            raise SmokeFailure(f"the password never reached the game, which got {len(fake_telnet.RECEIVED)} lines")
        time.sleep(0.5)
    got = list(fake_telnet.RECEIVED)
    if LOGIN not in got or got.index(LOGIN) > got.index(PASSWORD):
        raise SmokeFailure(f"the login did not come before the password: the game got {len(got)} lines")
    ok("the game got the login, then the password")

    step("a Lua trigger: cecho() on the line, and a notification")
    dev.command("lua", code='tempTrigger("tells you", function() cecho("<green>[smoke trigger]") '
                            'showNotification("Smoke tell", line) end)')
    dev.wait("the trigger's Lua to run", lambda s: s["status"].get("luaResult") == "ran", 30)
    dev.command("send", text="tell")
    marked = "Alice tells you 'ping'[smoke trigger]"
    state = dev.wait("the trigger's cecho() and notification", lambda s: line_with(s, marked) and s["notifyCount"] >= 1, 30)
    cecho_run = run_at(line_with(state, marked), marked.index("[smoke"))
    if not cecho_run or cecho_run[2] == -1:
        raise SmokeFailure(f"cecho()'s text has no colour: {line_with(state, marked)}")
    ok(f"the trigger fired: {marked!r}, cecho() run {cecho_run}; the UI got {state['notifyCount']} notify")
    deadline = time.monotonic() + 15
    while "Smoke tell" not in shell("dumpsys notification --noredact"):
        if time.monotonic() > deadline:
            raise SmokeFailure("no Android notification titled 'Smoke tell' was posted")
        time.sleep(0.5)
    ok("the engine process posted the trigger's notification")

    step("memory short: EngineService.onTrimMemory() saves the profile through libengine")
    # RUNNING_LOW: am refuses the background levels for a process that runs a foreground service
    shell(f"am send-trim-memory {ENGINE_PROCESS} RUNNING_LOW")
    state = dev.wait("the profile's save", lambda s: s["status"].get("save", "").startswith(("saved", "not saved")), 60)
    if state["status"]["save"] != "saved":
        raise SmokeFailure(f"the save on trim memory failed: {state['status']['save']}")
    ok("the engine saved the profile when told memory is short")

    step("a Geyser mini console: the window and its line reach the UI")
    dev.command("lua", code='smokechat = Geyser.MiniConsole:new({name = "smokechat", x = 0, y = 0, width = "30%", '
                            'height = "40%"}) smokechat:cecho("<red>smoke window line\\n")')
    # luaResult is still the trigger's "ran" until the engine answers this
    state = dev.wait("the mini console and its line in the UI",
                     lambda s: s["status"].get("luaResult", "").startswith("refused")
                     or "smoke window line" in (window_named(s, "smokechat", "miniConsole") or {}).get("rows", []), 30)
    if state["status"].get("luaResult", "").startswith("refused"):
        raise SmokeFailure(f"the engine refused the Geyser script: {state['status']['luaResult']}")
    chat = window_named(state, "smokechat", "miniConsole")
    if not chat["shown"]:
        raise SmokeFailure(f"the mini console is hidden: {chat}")
    ok(f"the UI has the mini console and its line: {chat}")

    step("the starter UI in the upright phone's compact main window: a health bar and a button for each chat tab, no "
         "dock or map, and a button opening its tab and closing it again")
    tabs = ("all", "tells", "channels")
    dev.command("lua", code='BaseUI.build() BaseUI.ensureGauge("hp") BaseUI.fitDock()')

    def chat_pane(s):
        return window_named(s, "BaseUI_chat_tells", "miniConsole") or {}

    state = dev.wait("the starter UI's bar and buttons in the UI",
                     lambda s: s["status"].get("luaResult", "").startswith("refused")
                     or (all(window_named(s, f"BaseUI_chat_button_{t}", "label") for t in tabs)
                         and (window_named(s, "BaseUI_hp_gauge_back", "label") or {}).get("shown")), 30)
    if state["status"].get("luaResult", "").startswith("refused"):
        raise SmokeFailure(f"the engine refused the starter UI's build: {state['status']['luaResult']}")
    mapper = [w for w in state.get("windows", []) if w["kind"] == "mapper" and w["shown"]]
    if mapper or chat_pane(state).get("shown") is not False:
        raise SmokeFailure(f"the starter UI shows a map ({mapper}) or a chat tab before one is opened: {chat_pane(state)}")
    ok("the starter UI shows its health bar and the chat buttons, with no map and no chat tab open")
    for want in (True, False):
        dev.command("lua", code='BaseUI.toggleChat("tells")')
        dev.wait(f"the Tells tab {'open' if want else 'closed'}", lambda s: chat_pane(s).get("shown") is want, 30)
    ok("the Tells button's toggle opens its tab and closes it again")

    step("a script's sound plays from :engine through Android's media stream, and on with the screen off")
    if any(state == "started" for _, state, _ in engine_players(engine_pid)):
        raise SmokeFailure(f"the engine plays audio before any sound was asked for: {engine_players(engine_pid)}")
    asked = time.monotonic()
    dev.command("lua", code=TONE_LUA)
    try:
        playing = wait_for_player(engine_pid, "the engine to play the script's sound", 30)
    except SmokeFailure as e:
        raise SmokeFailure(f"{e}; the engine's last Lua answer: {dev.command('state')['status'].get('luaResult')}")
    usages = {usage for _, usage in playing}
    # USAGE_GAME plays on the media stream too, so the media volume buttons set both
    if not usages <= {"USAGE_MEDIA", "USAGE_GAME"}:
        raise SmokeFailure(f"the engine's sound plays as {sorted(usages)}, not on Android's media stream")
    ok(f"the engine plays the script's sound as {sorted(usages)}")
    shell("input keyevent KEYCODE_SLEEP")
    time.sleep(5)
    wakefulness = re.search(r"mWakefulness=(\w+)", shell("dumpsys power"))
    asleep = engine_players(engine_pid)
    took = time.monotonic() - asked
    shell("input keyevent KEYCODE_WAKEUP")
    shell("wm dismiss-keyguard", check=False)
    if not wakefulness or wakefulness.group(1) == "Awake":
        raise SmokeFailure(f"the screen did not go off: dumpsys power says {wakefulness and wakefulness.group(0)}")
    if took >= TONE_SECONDS:
        raise SmokeFailure(f"the screen-off check took {took:.1f} s, so the {TONE_SECONDS} s tone may have reached "
                           "the end of a pass, where its output is closed and another opened: nothing to tell")
    playing_ids = {player for player, _ in playing}
    if not any(player in playing_ids and state == "started" for player, state, _ in asleep):
        raise SmokeFailure(f"the sound stopped with the screen off: the output it played through, "
                           f"{sorted(playing_ids)}, is not playing; dumpsys audio lists {asleep}")
    ok(f"the sound plays on with the screen off, through the same output, {took:.1f} s after it was asked for")
    shell(f"am start -W -n {ACTIVITY}")
    dev.wait("the UI to attach again after the screen came back on",
             lambda s: s["link"].startswith("attached to pid") and s["enginePid"] == engine_pid, 60)
    dev.command("lua", code="stopSounds()")

    step("a sound in each common format decodes and plays, a sound streams over HTTPS and an HLS stream over HTTP")
    # After the first sound every sound plays through one output the engine mixes into, so the device cannot tell one
    # sound from another: Mudlet's own events and its lists of what plays can
    dev.command("lua", code='for _, e in ipairs({"sysMediaStarted", "sysMediaFinished"}) do '
                            'registerAnonymousEventHandler(e, function(name, file) '
                            'echo("[smoke sound] " .. name .. " " .. tostring(file) .. "\\n") end) end')
    for sound in SOUND_FILES:
        with open(os.path.join(SOUNDS, sound), "rb") as f:
            code = sound_lua(sound, f.read())
            check_sound_plays(dev, sound, f"smoke-format-{sound}", lambda: dev.command("lua", code=code),
                              lambda: dev.command("lua", code="stopSounds()"),
                              f'#getPlayingSounds({{name = getMudletHomeDir() .. "/smoke-format-{sound}"}}) > 0')
    ok(f"each of {', '.join(SOUND_FILES)} starts and plays on")
    # As a game streams with MCMP (GMCP Client.Media.Play with stream, which no Lua function has for sound), over
    # https, and HLS over http: FFmpeg opens each segment with options of its own, not Qt's tls_verify=0, so with no CA
    # store of its own it refuses every certificate there, the APK's as Qt's FFmpeg did
    for name, scheme, port in (("tone.mp3", "https", serve_sounds(True)), ("radio.m3u8", "http", serve_sounds(False))):
        play = json.dumps({"name": name, "url": f"{scheme}://{HOST_FROM_EMULATOR}:{port}/", "type": "music",
                           "stream": True, "loops": -1})
        check_sound_plays(dev, f"{name} streamed over {scheme}", name,
                          lambda: dev.command("send", text=f"gmcp Client.Media.Play {play}"),
                          lambda: dev.command("send", text="gmcp Client.Media.Stop {}"))
    ok("a sound streamed from an https URL plays, FFmpeg's TLS through the APK's OpenSSL, and an HLS stream over http")

    step("ttsSpeak(): the first thing a script says is spoken, while the engine is still starting")
    engines = [line.strip() for line in shell("cmd package query-services --brief -a android.intent.action.TTS_SERVICE",
                                              check=False).splitlines() if "/" in line]
    if not engines:
        log("  no text to speech engine on this device: nothing to check")
    else:
        # The first ttsSpeak() builds the engine, which binds to Android's TTS service in the background
        dev.command("lua", code='for _, e in ipairs({"ttsSpeechStarted", "ttsSpeechReady", "ttsSpeechError"}) do '
                                'registerAnonymousEventHandler(e, function(name) echo("[smoke tts] " .. name .. "\\n") '
                                'end) end ttsSpeak("Hello from Mudlet")')
        try:
            dev.wait("the first ttsSpeak() to raise ttsSpeechStarted",
                     lambda s: any("[smoke tts] ttsSpeechStarted" in line.get("text", "") for line in s.get("lines", [])),
                     30)
        except SmokeFailure as e:
            said = adb("logcat", "-d", "-s", "QtTextToSpeech:*", "TextToSpeech:*", check=False).splitlines()[-10:]
            raise SmokeFailure(f"{e}; text to speech in logcat: {said}")
        ok(f"the first ttsSpeak() is spoken, with ttsSpeechStarted, by {engines[0]}")

    step("memory per profile: the engine's PSS with one, two and three profiles open")
    pss = {1: engine_pss(engine_pid)}
    for count, name in ((2, "Smoke Two"), (3, "Smoke Three")):
        dev.command("openAlongside", profile=name, host=HOST_FROM_EMULATOR, port=port)
        loaded = f"{name} loaded"
        state = dev.wait(f"'{name}' to load beside the others",
                         lambda s: s["profileAnswer"] not in ("waiting", "ok")
                         or any(o["name"] == name and o["profile"] == loaded for o in s["open"]), 180)
        if state["profileAnswer"] not in ("waiting", "ok"):
            raise SmokeFailure(f"the engine refused '{name}' alongside: {state['profileAnswer']}")
        time.sleep(MEMORY_SETTLE_S)
        pss[count] = engine_pss(engine_pid)
    with open(os.path.join(dev.out, "memory.json"), "w") as f:
        json.dump({"pssKb": pss}, f, indent=1)
    ok(f"engine PSS by profiles open: {pss} kB; each profile after the first adds about "
       f"{(pss[3] - pss[1]) // 2} kB (ControlBridge::maxOpenProfiles caps them)")

    step("scrollback in the front game: the screen's and the engine's memory for 10,000 lines, a scroll, a catch-up")
    scrollback = {}
    try:
        scrollback_costs(dev, engine_pid, scrollback)
    finally:
        with open(os.path.join(dev.out, "scrollback.json"), "w") as f:
            json.dump(scrollback, f, indent=1)
        log(f"scrollback: {json.dumps(scrollback)}")
    ok("scrollback measured")

    step("kill the :engine process: the UI starts a new engine and attaches to it")
    dev.screenshot("before-kill.png")
    dev.command("kill")
    state = dev.wait("the UI to attach to a new engine",
                     lambda s: s["engineLosses"] >= 1 and s["enginePid"] not in (0, engine_pid)
                     and "new engine instance" in s["link"] and s["status"].get("engineKind") == "libmudlet", 120)
    new_pid = state["enginePid"]
    check_engine_process(new_pid)
    state = dev.wait("the new engine service in the foreground",
                     lambda s: "foreground=true" in s["fgs"] and f"pid={new_pid}" in s["fgs"], 30)
    ok(f"reattached to the new engine, pid {new_pid}: {state['link']}")
    # The kill is a signal, which Android records as the engine's exit (ApplicationExitInfo) from Android 11 on; the
    # UI reads that record to explain a stop in the background (EngineStopped.kt)
    dev.wait("the UI to take the kill for Android stopping the engine", lambda s: s["engineStoppedInBackground"], 30)
    ok("the UI explains the stop, as it does when Android stops the engine in the background")

    step("the password is nowhere in logcat")
    if PASSWORD in dev.log_text():
        raise SmokeFailure("logcat holds the profile's password")
    ok("logcat does not hold the password")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--apk", required=True)
    parser.add_argument("--out", required=True)
    parser.add_argument("--symbols", help="directory with the unstripped engine library, for ndk-stack")
    parser.add_argument("--package", default=PKG, help=f"the APK's application id ({PKG})")
    args = parser.parse_args()
    set_package(args.package)
    os.makedirs(args.out, exist_ok=True)
    global LOG
    LOG = os.path.join(args.out, "smoke.log")
    open(LOG, "w").close()
    apk = os.path.abspath(args.apk)
    dev = Device(args.out, apk, args.symbols)
    failure = None
    try:
        run(dev, apk)
    except (SmokeFailure, subprocess.TimeoutExpired) as e:
        failure = str(e)
    finally:
        try:
            dev.screenshot("screenshot.png")
        except (OSError, subprocess.SubprocessError) as e:
            log(f"no screenshot: {e}")
        dev.stop_logcat()
        if dev.last_state is not None:
            with open(os.path.join(args.out, "ui-state.json"), "w") as f:
                json.dump(dev.last_state, f, indent=1, ensure_ascii=False)
    if failure:
        log(f"\nFAIL {failure}")
        if os.environ.get("GITHUB_ACTIONS"):
            text = failure + "\n(logcat, screenshot and the UI's state are in the job's artifact)"
            text = text.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
            print(f"::error title=Emulator smoke test::{text}", flush=True)
        sys.exit(1)
    log("\nall passed")


if __name__ == "__main__":
    main()
