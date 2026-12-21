# Google Play store listing

What the Play Console asks for before a release, and the answers for Mudlet, each checked against the code on `main`
in November 2026: the listing's text and graphics, the screenshots and how to take them, the accessibility statement,
the Data safety form and the other App content declarations, for Mudlet's listing, whose testing track carries the PTB.
[`ptb.md`](ptb.md) says where in Play Console each goes (step 6 of its one-time setup);
[`privacy-policy.md`](privacy-policy.md) is the privacy policy that Play links to, at
<https://github.com/Mudlet/android/blob/main/docs/privacy-policy.md>.

The listing describes the first usable client ([`roadmap.md`](roadmap.md), Phase E). Until a claim below is true on
`main`, the listing leaves it out; "Claims to check" says which ones wait for what. Evidence for Mudlet's own
code is given at Mudlet/Mudlet `development`, commit
[`bfc932d`](https://github.com/Mudlet/Mudlet/tree/bfc932d9e76004d9624b6925b5e0278c17fdae2a), and file:line references
without a repository are to this one. Facts about Mudlet move with Mudlet: check them again when Mudlet's CMake options
or networking change.

## Name and descriptions

- **App name** (30 characters at most; this one is 28): `Mudlet: Live Text Adventures`. It is the listing's title only:
  the launcher label stays `Mudlet`, and the PTB's `Mudlet PTB` (`resValue("string", "app_name", …)` in
  `app/build.gradle.kts`).
- **Short description** (80 characters at most; this one is 78):

  ```text
  A text adventure where the stranger on the road is a real person, playing now.
  ```

- **Full description** (4000 characters at most; this one is 1,793). It is written for someone who has never
  played a MUD or heard of Mudlet; players who know MUDs know Mudlet already:

  ```text
  You're standing at a crossroads. North of you, a dark forest. East, the lights of a town. Someone comes up the road and says hello.

  That someone is a real person, somewhere else in the world, playing right now.

  This is a MUD: an online game made of text. The game describes where you are. You type what you do (north, look, say hello) and the world answers. Mudlet is the app you play it in.

  Pick a world

  Open "More games" and you'll find more than forty MUDs. Tap one and it connects. There are fantasy worlds, war games, horror, a space trading game, a post-apocalyptic one. Some have been running for over thirty years. A few are in German, Spanish, Italian or Chinese.

  Most games ask you to make a character, with a name and a password. That account is the game's. Mudlet doesn't have one.

  Playing on a phone

  The first time you open a game, a short tour shows you the screen. Then:
  • Mudlet suggests commands as you type
  • Pin a command and it becomes a one-tap button
  • A movement pad lets you walk without typing
  • Switch apps and the game stays connected, with a notification when new text arrives

  When you want more

  Many games offer a map. Mudlet shows it beside the text or behind it. Keep several games open and swipe between them. Triggers, aliases and timers, written in Lua, let Mudlet react to the game for you. It's the same engine as Mudlet on Windows, macOS and Linux.

  Screen readers and bigger screens

  Every screen works with TalkBack, and TalkBack reads new game text as it arrives. On tablets and Chromebooks Mudlet works with a keyboard and mouse, and on Android TV with the remote.

  Free, open source, made by volunteers

  No ads, no in-app purchases in Mudlet itself, no tracking. It only connects to the games you choose.

  github.com/Mudlet/android
  mudlet.org
  ```

  While Mudlet's only release on Play is the nightly test ([`ptb.md`](ptb.md)), the listing starts with this
  paragraph, and a blank line, before the full description:

  ```text
  This is the nightly public test build of Mudlet for Android: built every night from the latest code, so it has the newest features and the newest bugs. Please report what breaks at github.com/Mudlet/android/issues.
  ```

Each line in these blocks is a paragraph, and the full description's headings and `•` lines are paragraphs of their
own, so they paste into Play Console as they are. Count them again after an edit (characters, not bytes, line breaks
included; `mawk`, Debian's and Ubuntu's `awk`, counts bytes, so `•` counts as three):

```sh
python3 -c 'import re,sys; [print("block", n, len(re.sub(r"(?m)^  ", "", b))) for n, b in
    enumerate(re.findall(r"(?ms)^  ```text\n(.*?)\n  ```$", open(sys.argv[1], encoding="utf-8").read()), 1)]' docs/store-listing.md
```

### Claims to check

Each claim, and what on `main` makes it true. "Not yet" claims are left out of a listing until the roadmap item lands.

| Claim | On `main` | Evidence, or what it waits for |
|---|---|---|
| More than forty games in "More games"; a tap connects | Yes | `app/src/main/assets/games/games.json` (46, from Mudlet's `TGameDetails.h` by `scripts/sync-mudlet-games.py`); `ProfileListScreen.kt`, `connectGame` |
| Fantasy, war, horror, space trading, post-apocalyptic; over thirty years; German, Spanish, Italian, Chinese | Yes | The games' own descriptions in `games.json`: one online since 1989, several since 1991; MorgenGrauen and Avalon.de, Petria and Reinos de Leyenda, Clessidra, Pku XKX. Check again after `sync-mudlet-games.py` runs |
| The game's account is the game's; no Mudlet account | Yes | Nothing in the app is behind a login ("App access" below); "Data safety" below |
| A short tour the first time a game opens | Yes | `ui/game/GameTour.kt`; `GameTourTest`; [`divergences.md`](divergences.md), "The UI tour" |
| Suggestions as you type, one-tap pinned commands, movement pad | Yes | `suggest/`, [`architecture.md`](architecture.md), "Command suggestions"; `QuickBar.kt`; `MovementPad.kt`, `MovementPadTest` |
| Stays connected in the background; a notification for new text | Yes | `engine-service/src/main/AndroidManifest.xml`; `EngineNotifications.kt`; `NewTextNotificationTest`; [`divergences.md`](divergences.md), "New game text while the app is away" |
| Several games open, swiped between | Yes | `GameSwitcherTest`; the `gameSwitching` callout (`ui/FeatureCallout.kt`) |
| The game's map, beside or behind the text | Yes | `ui/game/AppMap.kt`; `mapBesideText` and `mapBehindText` in `data/Settings.kt`; `AppMapTest` |
| Triggers, aliases and timers in Lua; the same engine as the desktop | Yes, in the engine | libmudlet's `THeadlessSession` runs Mudlet's own core ([`architecture.md`](architecture.md), "libmudlet as the engine"); `ui/scripts/` |
| Every screen works with TalkBack; new game text read as it arrives | Yes | "Accessibility" below; `ui/game/Announcer.kt`, `readNewText` in `data/Settings.kt` |
| Keyboard and mouse on tablets and Chromebooks; the remote on Android TV | Yes, once the listing opts in to TV | `app/src/main/AndroidManifest.xml` (touchscreen and leanback not required); `MouseSelectTest`, `TvTextFieldsTest`; "Android TV and Google TV" below |
| No ads, no in-app purchases in Mudlet, no tracking; only the games you choose | Yes | "Data safety" below; no billing, ads or analytics library in `gradle/libs.versions.toml` |

## Category, tags and contact

- **App or game**: Game. **Category**: Role Playing is the suggestion for both listings, as most MUDs are
  role-playing games; the maintainers choose it when they make each listing.
- **Tags**: up to five, chosen from Play's own list when the listing is made; look for role playing, adventure,
  fantasy, multiplayer and text-based ones.
- **Contact details**: the email address Play requires (the one the maintainers choose, typed into Play Console, not
  kept here),
  the website `https://www.mudlet.org`, and the privacy policy URL,
  `https://github.com/Mudlet/android/blob/main/docs/privacy-policy.md`. The privacy policy's own contact is the issues
  page, <https://github.com/Mudlet/android/issues>.
- **Content rating** (the IARC questionnaire): Mudlet itself has no violence, language or gambling, but players
  meet whatever the game they connect to has, and talk to other players there. Answer yes to "users can interact or
  exchange content", and no to the content questions about the app's own material. The listing then shows the interactive
  element "Users Interact".
- **Target audience**: 13 and over. Mudlet has no content for children and lets them reach game servers it does not
  control, so it is not for under-13s and does not opt in to Teacher Approved or the Families programme.
- **Ads**: none.
- **App access**: nothing in the app is behind a login; a game's own login is the game's.

## Graphics

- **App icon**: 512 × 512 PNG, 32-bit with alpha, up to 1 MB. Mudlet's icon is `icon_1024x1204.png` in Mudlet/Mudlet,
  and the PTB's `icon_ptb_1024x1204.png`; scale them down. They match the launcher icons
  ([`launcher-icon.md`](launcher-icon.md)).
- **Feature graphic**: 1024 × 500, JPEG or 24-bit PNG without alpha. Play may crop it and lay its own controls over
  it, so keep the logo and words in the middle and away from the edges, and put nothing there that only reads at full
  size. A suggestion: Mudlet's logo and name on the left half, a phone showing the game screen with coloured text on
  the right; the PTB's carries "PTB" or "Nightly" as Mudlet's PTB icon does. The phone shows the demo server's text,
  as the screenshots do (below).
- **Video**: optional; skip it. Play may ask for one separately for the foreground service declaration.

### Screenshots

Play takes 2 to 8 screenshots per device type, PNG or JPEG, each side 320 to 3840 px and the long side at most twice
the short one. At least four screenshots of 1080 px or more make the app eligible for Play's larger, featured
layouts, and a 7-inch and a 10-inch tablet set let Play show it as a tablet app. Take each in portrait on a phone, and
in landscape on the tablets.

Every screenshot shows only the test game: the text of `native/tests/fake_telnet.py`, the demo server the host tests
use, and the app's own screens. No real game's text, name or world appears in the listing, so no game's permission is
needed. The demo server's lines come from a test script (its docstring lists the commands: `flood`, `tell`,
`password` and the rest): coloured lines, a tell and a password prompt, which is what the screenshots show.

| # | Screen | Phone | 7" tablet | 10" tablet | Notes |
|---|---|---|---|---|---|
| 1 | Game screen, connected to the demo server: `flood 40`'s coloured lines, the prompt at the bottom, the input line and the game title | light, dark | dark | light, dark | The first screenshot is what most people see: make the text readable at thumbnail size |
| 2 | Game screen scrolled up, with "Jump to the bottom: 12 new lines" | dark | | dark | Shows the scrollback holds still |
| 3 | The masked password field as a game asks for the password | light | | light | `password` on the demo server below |
| 4 | A tell as an Android notification, over the game screen, and the engine's notification in the shade | dark | dark | | Pull the shade down; `tell` on the demo server |
| 5 | TalkBack on, its focus on the input line's Send button, with TalkBack's "Display speech output" captions | light | | light | Shows the labels; TalkBack, Settings, Advanced settings, Developer settings |
| 6 | The game screen at the largest font size, the game title and the title bar's buttons in one row above the console | light | | | Shows the layout holds at 200% |
| 7 | The profile list, with the demo server's profile only | light, dark | light | light | Crop it above "More games", which shows real games' names and icons |

Light and dark follow the system setting (`app/src/main/kotlin/org/mudlet/android/ui/theme/Theme.kt`); the console
itself stays black (`CONSOLE_BACKGROUND` in `AnsiText.kt`), as Mudlet's does, so the difference shows in the bars around
it.

**How to take them.** The smoke build has the release's look (no self-test button) and the debug hook that drives the
UI, so it can connect without a profile editor. Build it as [`ptb.md`](ptb.md) "Building a release locally" says, for
`x86_64`, which gives `app/build/outputs/apk/smoke/app-x86_64-smoke.apk`. Then, with an emulator running from a
Google APIs system image (it has TalkBack), make one AVD per device type in Android Studio's Device Manager: a Pixel 8
(phone), a Nexus 7 (2013; a 7-inch tablet) and a Pixel Tablet (10-inch):

```sh
adb install -r app/build/outputs/apk/smoke/app-x86_64-smoke.apk
# Notifications allowed up front, so the app skips its "Allow notifications?" screen and can post the tell
adb shell pm grant org.mudlet.mudlet android.permission.POST_NOTIFICATIONS
# A clean status bar: 12:00, full battery and signal, no notifications
adb shell settings put global sysui_demo_allowed 1
adb shell am broadcast -a com.android.systemui.demo -e command enter
adb shell am broadcast -a com.android.systemui.demo -e command clock -e hhmm 1200
adb shell am broadcast -a com.android.systemui.demo -e command notifications -e visible false
# The game: the demo server on this host, which the emulator sees as 10.0.2.2
python3 native/tests/fake_telnet.py 4000 &
adb shell am start -n org.mudlet.mudlet/org.mudlet.android.ui.MainActivity     # then tap "Open the game screen"
adb shell am broadcast -n org.mudlet.mudlet/org.mudlet.android.debug.SmokeTestReceiver \
    --es cmd connect --es host 10.0.2.2 --ei port 4000
adb shell am broadcast -n org.mudlet.mudlet/org.mudlet.android.debug.SmokeTestReceiver --es cmd send --es text 'flood 40'
# Dark or light, the font size, and the screenshot itself
adb shell cmd uimode night yes                 # or no
adb shell settings put system font_scale 2.0   # back to 1.0 afterwards
adb exec-out screencap -p > game-dark-phone.png
# TalkBack on and off (the Google APIs image's Android Accessibility Suite)
adb shell settings put secure enabled_accessibility_services \
    com.google.android.marvin.talkback/com.google.android.marvin.talkback.TalkBackService
adb shell settings delete secure enabled_accessibility_services
adb shell am broadcast -a com.android.systemui.demo -e command exit
```

### Android TV and Google TV

The app is offered to TVs as well as phones and tablets: the manifest declares `android.software.leanback` as not
required, gives `MainActivity` the TV launcher's `LEANBACK_LAUNCHER` category and the application a banner
(`app/src/main/res/drawable/tv_banner.xml`, the launcher icon's arch on its background, 320 × 180 dp), and requires no
hardware feature; `scripts/check-apk.sh` fails a build that loses any of them. Play still offers the app to TVs only
once the listing has opted in, and reviews it against its TV app quality guidelines first:

- **Opt in**: Play Console, Test and release, Advanced settings, Form factors: add Android TV, then send the release
  for review.
- **TV banner**: 1280 × 720, JPEG or 24-bit PNG without alpha. The in-launcher banner scaled up, with Mudlet's name
  beside the arch, as Play shows it among other apps' banners.
- **TV screenshots**: 1 to 8, landscape 16:9, 1920 × 1080 (an `Android TV (1080p)` AVD gives it). Take, in dark:
  the game screen connected to the demo server after `flood 40`, with the input line focused; the profile list with
  the remote's focus on the demo server's profile; and the game menu open. The commands above work on a TV AVD made
  from an Android TV system image, but for the status bar ones (a TV has no status bar) and TalkBack, which the
  image does not have.


## Accessibility

What the app on `main` does, for the listing's TalkBack sentence and for anyone who asks. It claims nothing the code
does not do.

**Works with TalkBack now:**

- Every button has a label TalkBack reads: Back, Send, Previous command, Next command, Complete the word, Close the
  password field, History, the game title, the connection banner's buttons, Reconnect, Disconnect, and the jump-to-the-bottom button with
  its count of new lines (`app/src/main/res/values/strings.xml`; `MudletTopBar.kt`, `InputLine` in `InputLine.kt`,
  `GameTitle.kt`, `ConnectionBanner.kt`, `GameSheet.kt`, `JumpToNewest.kt`).
- The game title reads the game's name and connection state ("Connecting to host:port…", "Connected", "Disconnected",
  "Connection lost", "Connection error: …"), and TalkBack is told each change once (`GameScreen.kt`). "Not sent" and
  "No completion" under the input line are polite live regions (`liveRegion` in `InputLine.kt`).
- The password field has password semantics: TalkBack says "password", not what is typed, and it never goes out as a
  command (`OutlinedSecureTextField` in `InputLine.kt`;
  `InputLineTest.theMaskedFieldTakesTheLinesPlaceWhileTheGameHidesInput`).
- The order TalkBack moves in is the game title, then the console, then the input line and its buttons (`GameScreen.kt`;
  `GameScreenTest.theGameTitleThenTheConsoleThenTheInputLineThenItsButtonsTopToBottom`), and after a send the focus stays on the input
  line (the Send button in `InputLine`).
- The console's lines are text TalkBack can read one by one by swiping through the list.
- The UI tests run Google's Accessibility Test Framework checks on every screen they open, on the API 36 emulator in
  CI, so a missing label, a touch target under 48 dp or low contrast fails the build (`enableAccessibilityChecks()` in
  `app/src/androidTest/kotlin/org/mudlet/android/ui/GameScreenTest.kt`, `InputLineTest.kt`, `NavigationTest.kt`).

**No gesture-only actions.** Everything is a button or a key: history has Previous and Next buttons as well as a
hardware keyboard's arrow keys, completion has a button as well as Tab (`InputLine.kt`), and the way back to
the newest text after scrolling is a button. The app has no swipe, long press or pinch of its own.

**Text size.** All text is in sp, so it follows Android's font size setting (`Theme.kt`); the console is monospace, 14
sp by default (`Settings.textSize`). The row of pinned commands below the input line scrolls
sideways when its buttons do not fit (`QuickBar.kt`). The keyboard pushes the screen up and the console keeps its bottom
line in view.

**Read aloud.** New game lines are read as they arrive while TalkBack is on and the game's "Read new text aloud"
holds, and what a script's `announce()` asks for is said, a burst as its count and its last lines
(`ui/game/Announcer.kt`). The console's links are TalkBack actions on their line (`Console.kt`). The app has a text size
setting (`textSizeSp` in `data/Settings.kt`) with pinch-to-zoom on the console as its gesture (`Console.kt`,
`pinchToZoom`), and offers "tell games I use a screen reader" (`advertiseScreenReader`) on the first run with
TalkBack on (`AppNavigation.kt`).

## Data safety

Play's Data safety form asks what the app collects (sends off the device) and shares (passes to a third party), and
how. The answers below come from what the code does. Mudlet runs no server the app talks to, and the Mudlet team
receives nothing from it. Everything the app sends goes to the game server the player chose, to addresses that game
or the player's scripts name, or to the PC the player paired with; to reach that PC, the
introducing server its pairing link names gets the phone's network addresses, the PC's id and the certificate
fingerprint and proof of this connection, and Google's public STUN servers see the phone's internet address. The answer is therefore **no data collected, no data shared**.

### The answers

| Question | Answer | Why |
|---|---|---|
| Does the app collect or share any of the required user data types? | **No** | Below: everything the app sends goes to the game server the player chose, to addresses that game or the player's scripts ask for, or to the player's own PC and the servers that help find it |
| Is all of the user data encrypted in transit? | Not asked once the answer above is No | Games choose plain telnet or TLS; Mudlet offers TLS where the game does |
| Do you provide a way for users to request that their data is deleted? | Not asked once the answer above is No | The app keeps data only on the device; uninstalling or clearing its storage deletes it |

Should a Play review ever read player-to-game traffic as collection, the answer it would want is "Messages: Other
in-app messages" and "App activity: Other user-generated content", collected, not shared, required for app
functionality.

### The evidence

**Network: only the player's game, and what it or their scripts ask for.**

- The app's UI process opens no network connection. It talks to the engine over a filesystem `LocalSocket` in the
  app's own files (`EngineClient.connectLocal`), and the engine drops any peer that is not the app's own user id
  (`SocketBridge::onNewConnection`). `INTERNET` and `ACCESS_NETWORK_STATE` are declared only for the engine service
  (`engine-service/src/main/AndroidManifest.xml`).
- One exception is Mudlet PTB installed from GitHub, which no Play listing distributes: once a day it asks GitHub's
  API for the `ptb` pre-release, anonymously, with a User-Agent the same for every copy, to tell the player of a newer
  build (`app/src/main/kotlin/org/mudlet/android/update/PtbUpdates.kt`, [`ptb.md`](ptb.md#a-newer-build-from-github)).
  It sends no user data, and the answer stays on the device. The stable app has no such code (R8 drops it), and a PTB
  that Google Play installed never asks, so neither listing's copies make the request.
- The other is the package manager's view of Mudlet's package repository: when the player opens it with no index kept
  that it can read, or taps Refresh, Install or Update, it downloads the repository's index, the icons it shows and the
  package chosen from `raw.githubusercontent.com` and `github.com` only, over HTTPS, with a User-Agent the same for
  every copy and no other header of its own (`app/src/main/kotlin/org/mudlet/android/data/PackageRepository.kt`,
  `HTTPS`). The requests carry no user data; what comes back stays on the device, the index in the profile's folder
  where Mudlet's own mpkg package keeps it.
- The third is playing through Mudlet on the player's own PC or server, once the player has paired with it and while
  its screen is open (`RemotePlay`). The UI process connects over TLS to the introducing server the pairing link
  names, asks Google's public STUN servers for the phone's internet address, and then talks to the player's computer
  over a WebRTC data channel, encrypted from end to end and checked against the pairing's certificate
  (`RemoteConnector`, [`protocol.md`](protocol.md#playing-through-mudlet-on-a-pc)). The game's text and what the player
  types go to that computer alone.
- The app's libraries are AndroidX, Compose, `org.json`, Qt (`[libraries]` in `gradle/libs.versions.toml`) and libdatachannel: no
  analytics, advertising, crash reporting or Firebase SDK.
- The engine connects to the host and port of the profile the player opens (`MudletProfile::connectProfile`, in
  `native/enginehost/MudletProfile.cpp`).
- Mudlet's desktop-only parts that reach other servers are not built for Android:
  - the updater, which asks GitHub for new releases, is built only on Linux, Windows and macOS
    ([`CMakeLists.txt:180-185`](https://github.com/Mudlet/Mudlet/blob/bfc932d9e76004d9624b6925b5e0278c17fdae2a/CMakeLists.txt#L180-L185));
  - Discord Rich Presence and the MCP server are off on Android
    ([`CMakeLists.txt:188-205`](https://github.com/Mudlet/Mudlet/blob/bfc932d9e76004d9624b6925b5e0278c17fdae2a/CMakeLists.txt#L188-L205),
    [`:262-273`](https://github.com/Mudlet/Mudlet/blob/bfc932d9e76004d9624b6925b5e0278c17fdae2a/CMakeLists.txt#L262-L273));
  - Sentry crash reporting needs the desktop GUI
    ([`src/CMakeLists.txt:1204-1211`](https://github.com/Mudlet/Mudlet/blob/bfc932d9e76004d9624b6925b5e0278c17fdae2a/src/CMakeLists.txt#L1204-L1211)),
    which this build turns off (`-DUSE_GUI=OFF` in `scripts/build-libmudlet.sh`'s `cmake`);
  - the desktop's package manager, which lists packages from Mudlet's package repository on GitHub, the connection dialog
    with its list of games, and the About dialog's links are GUI code (`dlgPackageManager.cpp`,
    `dlgConnectionProfiles.cpp`, `mudlet.cpp` are in `mudlet_app_SRCS`,
    [`src/CMakeLists.txt:224-278`](https://github.com/Mudlet/Mudlet/blob/bfc932d9e76004d9624b6925b5e0278c17fdae2a/src/CMakeLists.txt#L224-L278)).

  `scripts/build-libmudlet.sh` (`desktop_only`) fails the build if any of their symbols (Qt Widgets, `QProcess`,
  `QHttpServer`, `sentry_`) leak into libmudlet.
- What Mudlet's core, which the app does run, may fetch, and when. None of it happens unless the game or the
  player's scripts ask:
  - a game's GUI package, from the URL the game sends in GMCP `Client.GUI`
    ([`ctelnet.cpp:5058-5104`](https://github.com/Mudlet/Mudlet/blob/bfc932d9e76004d9624b6925b5e0278c17fdae2a/src/ctelnet.cpp#L5058-L5104),
    downloaded at [`:4925-4938`](https://github.com/Mudlet/Mudlet/blob/bfc932d9e76004d9624b6925b5e0278c17fdae2a/src/ctelnet.cpp#L4925-L4938));
  - a game's map, from the address the game sends in `Client.Map`, else `https://www.<game host>/maps/map.xml`
    ([`TMap.cpp:2929-2938`](https://github.com/Mudlet/Mudlet/blob/bfc932d9e76004d9624b6925b5e0278c17fdae2a/src/TMap.cpp#L2929-L2938));
  - sounds and music a game plays over MSP or MCMP, from the game's media address, else `https://www.<game host>/media/`
    ([`TMedia.cpp:1214-1221`](https://github.com/Mudlet/Mudlet/blob/bfc932d9e76004d9624b6925b5e0278c17fdae2a/src/TMedia.cpp#L1214-L1221));
  - a game's sign-in through GMCP authentication, with the provider the game names (`GMCPAuthenticator.cpp`,
    `OAuthClientFlow.cpp`, in `mudlet_SRCS`);
  - anything a script asks for: Lua's `downloadFile`, `getHTTP`, `postHTTP` and the like
    ([`TLuaInterpreterNetworking.cpp:112`](https://github.com/Mudlet/Mudlet/blob/bfc932d9e76004d9624b6925b5e0278c17fdae2a/src/TLuaInterpreterNetworking.cpp#L112),
    [`:726`](https://github.com/Mudlet/Mudlet/blob/bfc932d9e76004d9624b6925b5e0278c17fdae2a/src/TLuaInterpreterNetworking.cpp#L726),
    [`:759`](https://github.com/Mudlet/Mudlet/blob/bfc932d9e76004d9624b6925b5e0278c17fdae2a/src/TLuaInterpreterNetworking.cpp#L759)), IRC through `sendIrc` (to `irc.libera.chat` unless the script sets another server,
    [`TIrcClient.h:62`](https://github.com/Mudlet/Mudlet/blob/bfc932d9e76004d9624b6925b5e0278c17fdae2a/src/TIrcClient.h#L62)),
    and MMCP chat with other players (`MMCPClient.cpp`).

  These are the game's and the player's choices, made in the game or in scripts they installed, so the data goes to
  parties the player chose. The privacy policy says so in plain words.

**Credentials.** The app keeps a profile's game and proxy password, when the player saves one, only on the device:
encrypted with an AES-GCM key that never leaves the Android Keystore, in `files/passwords/profiles.json`
(`PasswordStore`), which backups and device transfers leave out. The UI sends a password with each `openProfile`, for
that run only, and it is never part of a profile the engine lists (`Profile` in
`protocol/src/main/kotlin/org/mudlet/android/protocol/Protocol.kt`) or of the file the engine restores from
([`architecture.md`](architecture.md), "What is kept"). The input line's password field is not kept across a rotation
(`InputLine`'s `secret`, a plain `remember`). Passwords and sign-in tokens that Mudlet's core itself stores (a game's
GMCP sign-in token, or a character password if it is ever given one to keep) go to Mudlet's credential store, which on
Android is QtKeychain's backend: encrypted with a key held in the Android Keystore, on the device
([`architecture.md`](architecture.md), "libmudlet as the engine"; `scripts/build-libmudlet.sh` checks that backend is
linked).

**Crash reports and logs.** The app sends no crash report and no log. It writes to logcat, on the device: the engine's
state changes and errors (`native/enginehost/MudletEngine.cpp`, `SocketBridge.cpp`), Mudlet's error console lines
(`MudletProfile.cpp`, "mudlet error console"), which can quote what a failing script was handling. Never a password,
and none of the app's or the engine's own lines carries what the player typed, the game's text or a tell's.
About > Report a problem (`app/src/main/kotlin/org/mudlet/android/ui/report/ReportProblemScreen.kt`) shows the
player the app's recent logcat, the versions and the device, with every saved password and every profile's name, game
host and login taken out (`app/src/main/kotlin/org/mudlet/android/report/`), and sends nothing itself: the player passes
the text on through Android's share sheet, the clipboard or a GitHub issue in the browser, to whomever they choose. Data
a user moves out of the app by their own action, to a destination they pick, is neither collected nor shared in Play's
terms.
So is a log of a game the player shares or opens from the profile's editor or Logging page
(`app/src/main/kotlin/org/mudlet/android/ui/profiles/ProfileLogs.kt`): one file, at their tap, through a read-only
grant to the app they pick, with no storage permission.
Google Play's Android vitals gathers crashes and ANRs through Android itself, from users who allow it; that is
Google's, not the app's, and is not declared here. The release AAB carries the symbol tables those reports need
(`debugSymbolLevel` in `app/build.gradle.kts`).

**What is kept on the device.** Profiles, Mudlet's settings, scripts, packages, maps and logs a player turns on, in the
app's private files (`settleConfigDir` in `native/enginehost/MudletEngine.cpp`); the passwords a player saves, encrypted
(`PasswordStore`); the engine's restore file (`EngineSession.statePath`); whether the app has asked for notifications
(`MainActivity.shouldAskForNotifications`). Other apps cannot read them.

**Backups.** Android's own backup and device transfer, through `MudletBackupAgent`
(`app/src/main/kotlin/org/mudlet/android/data/MudletBackupAgent.kt`; `android:allowBackup`, `android:backupAgent` and
`android:fullBackupOnly` in `app/src/main/AndroidManifest.xml`). What it takes is `BackupScope`
(`app/src/main/kotlin/org/mudlet/android/data/BackupScope.kt`): the profiles, Mudlet's settings, pinned commands and the
app's settings to both a cloud backup and a new phone; the logs and command suggestions, which hold the game's text and
what the player typed, and each profile's older map and profile saves (all but the one Mudlet loads, to keep within
the cloud's 25 MB), to a new phone only; the passwords (`files/passwords/`), the sign-in tokens QtKeychain keeps
(`files/settings/`), the engine's restore file and stop marker, and the `engine` and `ui` preferences to neither. A
cloud backup is made only when the transport encrypts it with the screen lock (`FLAG_CLIENT_SIDE_ENCRYPTION_ENABLED`;
`disableIfNoEncryptionCapabilities` in `app/src/main/res/xml/data_extraction_rules.xml`). The XML rules
(`data_extraction_rules.xml` from Android 12, `backup_rules.xml` before it) exclude the same secrets and engine state,
and a restore keeps only what `BackupScope` takes, so a backup made elsewhere cannot bring a password back.
Nor does either take the secret and sign-in files a profile from desktop may hold (`ProfileArchive.credential`).
The backup is Google's service, in the user's own Google account and encrypted with their screen lock; it never reaches
the developer, so it is not data collected or shared. `BackupRulesTest` checks the rules.
A player can export one profile to a `.zip` (`app/src/main/kotlin/org/mudlet/android/ui/profiles/ProfileExport.kt`),
written only where they pick through Android's file picker, with no storage permission and the profile's password
files left out (`ProfileArchive.SECRETS`); nothing is sent to the developer, so it is not data collected. Import
(`ProfileImport.kt`) reads only the file the player picks, through the same picker, or the one they open with Mudlet
or share with it from another app, and leaves those files out too.
Desktop's credential store and GMCP sign-in record, which a desktop profile's folder holds when its keychain is off
(`encryption_key`, `passwords/`, `reconnect`), are left out both ways as well.

**Deleting data.** Uninstalling the app, or Settings, Apps, Mudlet, Storage, "Clear storage", deletes everything it
kept on the device; a backup Android made is in the user's Google account, where they delete it. No copy reaches the
Mudlet team and there is no account, so there is nothing for the Mudlet team to delete.

**Permissions** (`engine-service/src/main/AndroidManifest.xml`; the app's own manifest declares none):

| Permission | Why |
|---|---|
| `INTERNET` | The engine's connection to the game |
| `ACCESS_NETWORK_STATE` | Qt's networking checks the connection |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` | The engine's foreground service keeps the connection and scripts running in the background (`EngineService` in that manifest, with the reason Play reads in `PROPERTY_SPECIAL_USE_FGS_SUBTYPE`) |
| `POST_NOTIFICATIONS` | The engine's notification, and tells; on Android 13 and later asked after a screen that says why, and not again after "Not now" (`MainActivity.shouldAskForNotifications`) |

Libraries can add permissions in the merged manifest. Before each first submission, check the release APK's list
matches this one (AndroidX adds only its own signature permission, `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`):

```sh
"$ANDROID_SDK_ROOT"/build-tools/*/aapt2 dump permissions app/build/outputs/apk/release/app-arm64-v8a-release.apk
```

## Foreground service declaration

Play asks apps that declare a foreground service type to say why (App content, Foreground service permissions):
`specialUse`, with the reason in `engine-service/src/main/AndroidManifest.xml`'s `PROPERTY_SPECIAL_USE_FGS_SUBTYPE`. The
player sees it as the engine's notification, which names the open game (or counts the open games) and has a Quit action
(`EngineNotifications.kt`, `engineNotification`); the service leaves the foreground when no game is open
(`EngineService.kt`, `leaveForeground`). The same answers serve both listings:

- **What the app does in the foreground service**:

  ```text
  Mudlet keeps the player's connection to a text game (a MUD) open, and runs the player's own scripts (triggers, timers) on the game's text, while the player uses other apps or the screen is off. The game would disconnect the player, and their scripts would stop, if the connection closed.
  ```

- **Why it must start and continue in the background**:

  ```text
  The connection is a long-lived TCP or TLS session the player opened; no other API (WorkManager, JobScheduler) keeps a socket and its scripts running. A notification ("Keeping <game> connected") is always shown while it runs, with a Quit action, and the service leaves the foreground when no game is open.
  ```

- **The video** (30 to 60 seconds, a screen recording: `adb shell screenrecord /sdcard/fgs.mp4`), uploaded to YouTube
  as unlisted, its link pasted into the declaration:
  1. Open Mudlet and tap a game under "More games" (or the demo server's profile): the game's text appears.
  2. Pull down the notification "Keeping <game> connected".
  3. Go to the home screen, open another app and wait.
  4. Come back to Mudlet: still connected, with the text that arrived meanwhile.
  5. Tap Quit in the notification: the notification goes.
