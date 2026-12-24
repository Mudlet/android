# Where the app differs from Mudlet desktop

Mudlet desktop is the reference for anything a script or a game can see. A gap is closed upstream, carried in
`scripts/mudlet-patches/` until Mudlet/Mudlet has it, or in the app's renderer, and never with an Android-only Lua
function or event. What is left here differs on purpose. Each entry says what differs, why matching the desktop would
be worse, and where the behaviour is described. A pull request that adds a difference adds its entry; one that takes a
difference away removes it.

## The size the game is told

The game (telnet NAWS) is told the columns and rows of the app's console in the font and text size the app draws in,
while scripts see the main window at the size the app gives in pixels (`setGameScreenSize()`, from
Mudlet/Mudlet#12962; `docs/protocol.md`, `setScreenSize`). The desktop tells the game the grid of
the console Mudlet draws. Telling the game that grid on a phone would make it wrap lines for a console the player does
not see, while the layout scripts made for their window size would break if that size followed the phone's console.

## The main console's font

The player picks the font of the game's text in the app's settings (Appearance, Font), for every game, as the text
size is. The desktop keeps a display font in each profile, and "Preferences > Main display" and a script's
`setFont("main", ...)` change it there. The app leaves that one alone: `setFont()` on the main console still changes it
in the engine and is saved with the profile, `getFont("main")` gives it, and the app does not draw in it. A profile goes
back to a desktop with the font it came with, and a font a script chose for a desktop's screen, which the phone may not
have, does not change what the player picked for a small one. So `getFont("main")` can name another font than the one
on the screen, as it always could while the app drew in the device's monospace alone.

The device's own monospace is the choice until the player makes another, where the desktop starts in Bitstream Vera Sans
Mono: the two are nearly the same width, and the device's has the letters of more languages.

A font that is not monospaced can be picked, as on the desktop with "monospaced fonts only" off, and says under it that
maps and tables will not line up. The desktop still draws it in cells of its average width. The app lays each line out
in the font's own widths ("A console's font" below says why it draws no cells), so nothing lines up in it, and tells
the game as many columns as printable ASCII characters of their average width fit; a line wider than the console wraps.

The input line and the search bar keep the app's own font at the app's size, where the desktop's take the console's:
they are Android text fields, whose size a finger needs, and nothing in them stands in columns.

## The name the game is told

The game is told the app is `Mudlet-Android`, in the desktop's case: `MUDLET-ANDROID` in TTYPE's first answer and
NEW-ENVIRON's `CLIENT_NAME`, where the desktop says `MUDLET`, and `Mudlet-Android` in MSDP's `CLIENT_NAME`, GMCP's
`Core.Hello`, ATCP's `hello` and MXP's `<VERSION>` reply, where it says `Mudlet` (`THeadlessSession::setClientName()`,
from Mudlet/Mudlet#13051). Mudlet Web says `MUDLET-WEB` in all six. Told the desktop's name, a game would count the
app's players as the desktop's, and could offer it what only the desktop does. The version beside the name is the Mudlet
the app is built from, and a download's User-Agent stays Mudlet's, as Mudlet Web leaves its browser's. Scripts see no
difference: no Lua function reads the name, here, on the desktop or on the web.

## The app's own map

The game screen shows the profile's map with no script mapper, behind the text or in front of it. Once shown, scripts
see the map as open (`Host::mapOpen()`), as after the player opens the desktop's mapper, so a mapper script's
`centerview()` moves the player on it; they hear no `sysMapAreaChanged` or `sysMapWindowMousePressEvent` from it, as
they did not make it (Mudlet/Mudlet#13044; `docs/architecture.md`, "The map behind the text"). The desktop's
main window always offers its mapper; a phone has no room for that window beside the console, and a player should not
need a script to see the map.
On an expanded screen the map stands beside the console, as the desktop's dock does, unless the player turns "Map beside
the text" off.

## A script's small mapper

A mapper window smaller than two fifths of the game area is drawn that large on the screen, its shape kept, and its
zoom buttons, edit switch, the button that centres it on the player, its area and level and its map info go in a
panel beside it rather than over it (`docs/architecture.md`, "The map"). The window's size scripts see, and the size
the engine draws the map at, stay what the script set. A desktop's mapper is laid out for a screen many times a
phone's: scaled to fit, a 200 pixel mapper is a few dp across, too small to read a room or touch one, and controls
drawn over it hide most of it.
Its map is laid out in the dp it is shown at, as the app's own map is, and drawn scaled down to the window's pixels
(`setMapScale`'s `density`): laid out in those and magnified, its rooms would get the outlines, exits and levels above
and below desktop draws for a room a few pixels across, not those of a room the size the player sees.
The panel shows only once a small button over the map's top corner is pressed, and Back or a touch elsewhere hides it
again. Desktop's mapper shows its panel until the player hides it with the thin button between the two; beside a map
that small on a phone, a panel left showing covers the game's text, so it shows only while the player wants it.

## The app's map in the corner

With the see-through map off, a profile with a map and no script mapper shows the app's map small in a corner of the
game's text, placed and sized as a script's small mapper is, which the player can hide (`docs/architecture.md`, "The
map in the corner"). The desktop draws no map of its own in a corner: its mapper is a window the player opens beside
the console. A phone has no room for that window, the map in front hides the text, and without a corner map a player
with no mapper script would see where they are only by bringing the map to the front.

## The map the game offers

The first time a game offers its map (GMCP's `Client.Map`) to a profile whose map has no rooms, the app downloads and
loads it by itself, and says so on the game screen, which TalkBack reads; it never does so again for that profile, nor
into a map with rooms (`docs/architecture.md`, "Downloading the map"). The desktop only offers it, as "Download from
game" in the empty map's right-click menu and a button in the profile's mapper settings. A phone player starting a
game expects the map the game offers, and the desktop's offer is in menus and settings a touch player rarely finds. It
could go to the desktop as an option.
Like the button, it downloads only from the web: the engine refuses a `Client.Map` that is not an `http` or `https`
URL with a host, as the desktop does (Mudlet/Mudlet#13022).

## The map info box

The map info (the built-in `Short` and `Full`, and a script's `registerMapInfo()`) is text the app lays over its own
map and beside a script's (above, "A script's small mapper"),
not part of the map's picture: in the app's font at Android's font scale, wrapped to the map's width, with a line
break at a part's end trimmed and a part of nothing but space left out, at most two fifths of the map's height, and
not shown on the map behind the text. The parts, their order, colours, bold and italic and the box's colour are the
desktop's, and scripts see no difference (Mudlet/Mudlet#13044; `docs/architecture.md`, "The map info"). The
desktop paints the box into the map in the profile's display font. Painted into a picture on a phone it cannot be
read by TalkBack, does not follow the player's font size, and moves and scales with the picture under a finger until
the engine's next frame.

## The Map settings page

A game's Map page has the desktop's Mapper tab sizes, room borders, large area exit arrows and player room marker, and
the Mapper colors tab's colours, through `getConfig()` keys (Mudlet/Mudlet#13043). A colour is picked as
`#rrggbb` and keeps the alpha the profile had for it, so the grid stays faint; the desktop can pick an alpha too. Left
out: "Draw rooms on upper and lower levels", which Mudlet keeps for every profile in `Mudlet.ini`, not with the
profile; "Show the default area", which Mudlet does not save and no area list in the app reads; the symbol font, which
needs the engine's list of fonts; the 3D map style, as the engine has no 3D map; the map info background, which the
app's own info box does not use (see "The map info box"); and the desktop's anti-aliasing, grid width and zoom
direction, which are how its window draws and scrolls rather than what the map holds.

## Saving when the app leaves the front

When the app goes to the background, the open profiles are saved as Mudlet saves them at a close, but with no
`sysExitEvent` (`docs/protocol.md`, `setAppState`). Android may stop the engine without warning once the app is not in
front, so waiting for a close as the desktop does would lose what the session changed; raising `sysExitEvent` would
tell scripts the profile is closing when it is not.

## New game text while the app is away

Where desktop Mudlet flashes its taskbar button, the app posts a notification on its "New game text" channel, one per
game, that follows the game's unread count until the player comes back, as a flash needs a window to flash and the app
has none in the background. The game asks for it when desktop would flash: its "Notify on new text in the background"
(Mudlet's `mAlertOnNewData`, on by default, as desktop's), a script's `alert()` or the game's bell. The notification
shows the game's newest line only when the player turns on "Show game text in notifications", and never on a locked
screen that hides private content.

## A script's notification

A script's `showNotification()` stays in the notification shade until the player dismisses it unless the script gave
how long it shows, where desktop's tray message goes after the system's 10 s: a phone in a pocket would miss it. It is
silent while the app is in front, as the player is already looking at the game, and a locked screen shows it only as
the player's system setting for private content allows. It has no Reply: desktop's tray message has none, and a reply
from the shade would send to the game without its screen in view.

## A script and the clipboard

A script's `getClipboardText()` reads the device's clipboard only while the app is in front, as Android lets only the
app with focus read it: in the background, or with another app's window focused beside it, the script reads an empty
clipboard. It waits for the app's answer at most half a second, and reads empty if none comes. Its `setClipboardText()`
puts the text on the clipboard only while the app is attached to the engine; in the background the text goes nowhere,
though the call still returns true. Desktop Mudlet reads and writes its clipboard at any time. The engine runs in a
service, which Android does not let read the clipboard, and a script that waited for the app to come back would stall
the game. From Android 12 the system says so when the app reads what another app put there, as for any app.

## A script asks for a file

A script's `invokeFileDialog()` asking for a file shows a dialog of the app's own with the script's title, as Android's
file picker shows none, and Choose opens that picker, which needs no storage permission. The file chosen is copied into
the folder the desktop's dialog would have opened at, the profile's folder or the script's own, beside any file of the
same name rather than over it, and the copy's path is what the script gets: a file elsewhere on the device has no path
the engine may open. A folder outside the app's own files takes no copy, and the script gets an empty string, as for a
cancel. Asking for a folder gives an empty string at once, as does asking with no app attached or while another
script's request waits: Android's picker lends a folder only as a URI, not as a path a script could open. While the
dialog and the picker show, the game, its timers and other scripts go on, as they do behind the desktop's dialog.

## A script opens a web page

A script's `openUrl()` or `openWebPage()` opens the page, in the app Android gives the link to, while the app is in
front with the game's screen showing, and the script gets true, as on the desktop. In the background, from another of
the app's screens, or for a scheme other than `http`, `https` and `mailto`, it is refused and the script gets false, as
desktop Mudlet answers a page it could not open. The engine runs in a service, from which Android does not let an app
start a browser, and a page that opened over another app while the player was elsewhere would take them away from what
they were doing. A `file:`, `content:` or `intent:` link, or a game's own scheme, would reach the app's files or other
apps' components rather than a page. Opening a page sends the player to another app, so a second one opens only once
they come back: a script that opens pages in a loop opens one ("Calls the user may overrule" below). The script waits
for the app's answer at most half a second, and gets false if none comes. A script of a game open beside the one
showing can open a page too, as the engine does not say whose script asked.

## The Variables view

The script library's Variables screen opens a table only under a string, number or boolean key; one under a table or
a function key shows its type and size but does not open, where the desktop editor's Variables view opens it. The
desktop holds the tree it read between clicks, while the engine is asked again for each table, and Mudlet names a
table or function key by a reference it makes anew at each read, so the path to such a table would name nothing the
next time (`docs/protocol.md`, "Reading the Lua variables").

## Settings the app keeps for every profile

"Read new text aloud", "Tell games I use a screen reader" and what becomes of blank lines are the app's settings: each
profile that loads is given the app's values, over its own, so a script's `getConfig()` reads them
(`app/src/main/kotlin/org/mudlet/android/data/Settings.kt`, `mudletSettings`). The desktop keeps them per profile. On a
phone they belong with the player and the device, as TalkBack itself does: kept per profile, every new profile would
start without the player's choice.

## Where Mudlet's MXP message says the switch is

When a game sends MXP that was never agreed, Mudlet turns "Force MXP processing on" on itself and prints that it can be
turned off in "Settings > Special Options", the desktop's tab (`cTelnet::autoEnableMXPProcessor`). The app has no such
tab: the switch is "Read MXP the game does not offer" on a game's Advanced page, and searching the settings for
"Special Options" finds it (`settings_force_mxp_on_keywords`). The message is left as the desktop prints it, as it is a
line of the main console that scripts read; giving the engine the app's place for one message would need a frontend
hook upstream.

## The changelog

About's "Show changelog" (`ui/about/ChangelogScreen.kt`) lists the app's own release notes
([`release-notes.md`](release-notes.md)), where desktop Mudlet's Help > "Show changelog" shows Mudlet's, from its
updater's feed. The app is released apart from Mudlet, and what a player notices in it is mostly the app's own change;
the engine's Mudlet version and commit are in About. The desktop also shows its changelog once after an update, which
the app leaves to Google Play's "What's new", the same text.

## A newer test build

Desktop Mudlet's updater asks its feed at start and every 12 hours, and downloads and installs a new release itself
unless the player has turned automatic updates off (`Updater::checkUpdatesOnStart`, `src/updater.cpp`). The app has no
updater: Google Play updates its copies. Only a PTB installed from GitHub asks, at most once a day, as PTBs are built
once a night, and it only tells the player, its Download opening the release page in the browser
([`ptb.md`](ptb.md), "A newer build from GitHub"). Installing the APK itself would take `REQUEST_INSTALL_PACKAGES`,
which Play reviews and the app has no other use for, and a download and install the player did not start.

## The UI tour

The game screen's tour (`ui/game/GameTour.kt`; `docs/architecture.md`, "On-device checklist") shows the first time the
game screen does to every player, where the desktop leaves its tour out for a player it judges experienced from their
profiles and how long Mudlet has been there (`TUiTour::shouldShowOnFirstProfile`). The app's controls are not the
desktop's, so a desktop player meets them new too, and Skip ends the tour at the first step. Scripts see no tour:
the desktop sets `mudlet.uiTourPending` while its tour is due and raises `sysUiTourFinished` when it closes, both from
its connection dialog, which the engine here does not run. Telling scripts would take the engine a message from the UI
for the tour's end. Of the packages Mudlet ships, two wait on the flag: the Mudlet Tutorial, which the app does not
offer ("The games the start screen offers"), and the starter UI (`mudlet-base-ui`), whose introduction then comes on
the console under the tour, where it stays to be read after. The last step leaves out the desktop's pointer to the
tutorial.

## A new game's input line is emptied after a send

A game added in the app starts with "Clear the input line after sending" on, and so does every game that was there
before the app had the setting (`Settings.clearInputAfterSend`, `ProfileSession.onLoaded`; `docs/architecture.md`,
"Settings"). The desktop starts a profile with "Auto clear the input line after you sent text" off: the command stays,
selected, for Enter to send again or the next key to replace. With a keyboard that is one key to repeat a command. On
a phone the on-screen keyboard's suggestions and the app's greyed completion work on what is typed after the cursor,
a tap on the line to fix a word drops the selection and leaves the old command to delete, and the up button and the
history sheet already repeat a command. The setting is the profile's own (`autoClearInputLine`), so a player who
wants the desktop's way turns it off for a game, or for new games, and a profile copied from the desktop keeps what
it had.

## A new game keeps 10,000 lines

A game added in the app starts with a scrollback length (`consoleBufferSize`, desktop Mudlet's "Main display size")
of 10,000 lines (`Settings.consoleBufferSize`), where the desktop starts a profile with 100,000. The engine keeps each
line with a colour and a format for every character, so 100,000 lines of a busy game take hundreds of megabytes, for
each of up to four games open at once, on a phone that may stop the engine to get its memory back. 10,000 is what the
engine kept before it took the profile's setting, and what the screen keeps of it on most phones. The setting is the
profile's own, so a player who wants more sets it for a game, or for new games, and a profile copied from the desktop
keeps what it had.

## The most lines a game keeps comes from the phone

Desktop Mudlet's "Use maximum lines possible" gives the main console as many lines as four fifths of the computer's
memory would hold, and clips a bigger scrollback length, the profile's or a script's `setConsoleBufferSize()`, to the
same. On a phone with 8 GB that is millions of lines for each game, and Android stops the engine, and with it every
game's connection, long before they are kept. The app names its own most instead (`ScrollbackBudget.maxLines`): a
sixteenth of the device's memory, a thirty-second on a low-RAM one, for the four games the engine can have open at
once, at Mudlet's own estimate of 1,600 bytes a line, in whole thousands and never below 2,000. A phone
with 8 GB keeps up to 73,000 lines in each game. Past it a console sheds its oldest lines a batch at a time, with
`sysBufferShrinkEvent`, as on the desktop; `getConsoleBufferSize()` answers the clipped size, as the desktop does on a
computer with less memory than the one a profile was saved on, and the profile keeps the size it saved.

## A script's style sheet for the input line

A script's `setCmdLineStyleSheet()` with no name, or with `"main"`, styles the desktop's main command line. The app
draws a window's command line with its sheet's background and text colour (`docs/phase-f.md`, "Mini consoles and user
windows"), but not its input line with the main one's: the input line is the app's own, laid out for a phone with its
history, completion and send buttons, in the theme's colours the player's light or dark choice sets, and a sheet made
for the desktop's line, a dark one for a dark profile, can leave its text unreadable there. The engine keeps the sheet,
so `getCmdLineStyleSheet()` reads it back as on the desktop, and does not send it (`docs/protocol.md`, "Script
windows").

## A game's details changed while it is open

What the editor saves reaches a game that is open, and the game stays open. Its next connection logs in with the
character name saved, and the password stored or forgotten there (`THeadlessSession::setLogin()` and `setPassword()`,
from Mudlet/Mudlet#13043; `docs/architecture.md`, "Profiles in the app"). The connections after
the one that is open, Mudlet's automatic reconnect and Lua's `reconnect()` among them, go to the server saved, over
TLS or not as saved, and whether Mudlet reconnects by itself follows the switch (`setAddress()` and
`setAutoReconnect()`, from Mudlet/Mudlet#13043). On the desktop the connection dialog's
boxes write the profile's files and never reach an open profile, which logs in with what it loaded, and reconnects to
where it last connected, until it is closed and opened again (`dlgConnectionProfiles::loadProfile()`); only its
preferences change the TLS choice of a profile that runs. A phone's player reconnects far more often than a
desktop's, and closing the game to make it read its own details loses what its scripts hold.

## Back on the game's offer of a secure port

The question asked when a game offers its secure port has the desktop's Yes and No ("Connect securely", "No, don't
ask again"), but Back answers neither: the dialog goes, the connection stays as it is, and the game's next offer asks
again. On the desktop Escape is No, which connects again and turns "Offer a secure connection" off for good
(`mudlet.cpp`, `signal_promptTlsAvailable`). Back on a phone is pressed far more readily than Escape on a question, and
a stray press should not cost a reconnect and the game's future offers.

## Asked about a refused certificate

When a game's certificate is refused, the desktop prints the reasons in the console and shows the certificate on the
Security tab of the profile's preferences, where the player may tick "Accept self-signed certificates" or "Accept
expired certificates" and connect again. The app asks as the connection ends, in a dialog with the same facts, and
its "Accept and connect" turns on those same settings for the game. A certificate with any other error offers the
game's settings, where "Ignore all certificate errors" is, rather than a button that ignores them all: the desktop
puts that box beside the other two, but a phone's dialog is tapped through too readily for it.

## A copy of a profile

The editor's Copy and "Copy settings only" make what the two buttons of the desktop's connection dialog make
(`dlgConnectionProfiles::slot_copyProfile()` and `slot_copyOnlySettingsOfProfile()`; `data/ProfileFolderCopy.kt`,
`ui/profiles/ProfileCopy.kt`), with these differences. The desktop copies the profile's password with either button,
and shows it, masked, in its password box. The app's editor never shows a stored password, so a copy would put one
under a second name unseen: the app stores the password for the copy only when the player turns on "Copy the stored
password too" in the dialog that names the copy, and leaves the password files a profile from the desktop may hold
out of a copy, as out of an export. The desktop follows a link in the profile's folder and the app leaves it out, as
a link can lead to files that are not the profile's. Where a file cannot be copied the desktop keeps the incomplete
copy and warns; the app makes the copy beside the profiles and adds it whole or not at all, as a phone runs out of
space sooner and a copy without its map looks like a profile that lost one. The desktop names the copy itself and
lets the player rename it; a profile's name cannot change in the app, so its dialog offers the desktop's name and asks
first. A game that is open is copied once it has closed and saved, as it is exported.
The desktop also copies its credential store (`encryption_key`, `passwords/`) when its keychain is off; the app leaves
it out, with the sign-in record `reconnect` that the desktop removes, as an export and the backup do.

## The games the start screen offers

The start screen offers each of the games in Mudlet's connection dialog (`src/TGameDetails.h`, copied by
`scripts/sync-mudlet-games.py`) but the Mudlet Tutorial, which the desktop plays offline at `localhost`, port 0, from
its own package. The engine's profiles take a port from 1 to 65535 (`ControlBridge`, `ProfileStore`) and the app
connects when it opens one, so the tutorial would take a profile kind and an offline open of its own, for a lesson
that points at the desktop's menus and windows, which the app does not have.

## Hiding one of Mudlet's games

The desktop's connection dialog has no way to hide one of Mudlet's games: its "My games" tab lists only the games the
player has profiles for, and its list of games the player removed (`deletedDefaultMuds`) serves only the self-test and
is cleared once a profile of that name is saved. The app's "Find a game" lists every game of Mudlet's, more than forty,
so a player scrolls past the same games each time to reach the end. A swipe either way on one of them, or the action
TalkBack offers on it, hides it, with an Undo; "Show N hidden games" at the end lists those hidden, each still able to
connect and tell of itself, with a button that shows it again. The names are kept in the `ui` preferences, which stay on
the phone, as the other choices of what the screen shows do. A hidden game the player then has a profile for, of its
name or at its address, is forgotten, as `deletedDefaultMuds` forgets a name, so a game whose profile is deleted later
is offered again in view rather than lost under the button.

## Deleting a profile

Desktop's Remove deletes any profile with nothing to lose at once, and asks for the profile's name, typed, before it
deletes one with more. The app deletes at once only a game's profile with nothing to lose and no password stored, and
asks the rest with a dialog, Delete or Cancel, with no name to type (`docs/architecture.md`, "Delete is off while the
game is open"). After a game's profile goes, the line above the list says the game stays offered, and TalkBack reads it;
the player's own profile would leave only its absence from the list, so it is asked about first. Typing a name on a
phone's keyboard, over the dialog it is in, is a long way round for a choice one tap on Delete makes clear.

## The package repository

The package manager's Explore and Updates views (`docs/architecture.md`, "The package manager") follow the desktop's
`dlgPackageManager`, with three differences:

- A package installed at the repository's version, or a later one, reads "Installed" and has no Install button. The
  desktop's Explore installs it again, which removes it first, and with it every change the player made to its
  triggers, aliases and scripts; on a phone that is one stray tap on a long list.
- A Refresh button downloads the index again. The desktop downloads it only when the kept one cannot be read, or
  after a package is not found in it, and leaves keeping it fresh to the mpkg package. A phone loses and finds its
  network often, so a first download that failed would leave the views empty until the screen is opened again.
- A downloaded package's file is saved in the app's cache, in a folder of its own, where a picked file is copied
  (`sysInstallPackage` gives that path), not in the profile's folder: the cache is the app's to clear, and the profile
  folder goes into the player's backups.

## Removing a package asks first

The package manager asks before it removes a package (`docs/architecture.md`, "The package manager"); the desktop's
Remove removes the packages selected at once. On a phone a tap meant to expand a package's description lands near its
Remove button, and what a removal takes, the package's items and files, does not come back.

## A package's interface made for larger screens

The app leaves out the windows, gauges and borders a package made unless the package declares that its interface fits
a phone (`mobile = [[yes]]` in its `config.lua`, or `setPackageInfo`), or the player turns on "Show its interface
anyway" under it in the package manager (`docs/architecture.md`, "Packages' interfaces on a phone"); the desktop
draws every package's. Its triggers, aliases, scripts, buttons and commands work as on the desktop, and a mapper always
shows. Scripts see no difference: the windows stay, with the sizes they would have if drawn, and Mudlet's main window
is told the size it would have. Most packages lay out for a desktop window: drawn on a phone, their labels and consoles
cover the game's text, and a beginner who installed a game's interface, or was sent one over GMCP, would be left with a
screen they cannot read or use and no idea why. Package authors who have made theirs fit a phone say so, and the player
can still show any other.
Scripts read `getConfig("mobileLayout")` as true, where the desktop reads false: the starter UI, which declares that it
fits a phone, reads it so as not to stand aside for a game's interface the app leaves out, which would leave none.
A new profile for a game Mudlet knows to bring its own interface, by Client.GUI or a bundled loader, gets the starter
UI too, which the desktop leaves out for it: none of those interfaces declares that it fits a phone yet,
so the profile would otherwise show no interface at all.
Once the player shows a package's interface anyway, the app leaves out the starter UI's windows and borders, map and
all, as the desktop has it stand aside for a game's interface; the starter UI cannot see the player's choice, and both
drawn would cover each other. The desktop keeps the starter UI beside a package it does not stand aside for, as one
the player installed: the app cannot tell such a package from a game's interface.
On a large window, a tablet, an unfolded foldable or a Chromebook, where Mudlet's main window is compact in neither
width nor height, the app draws every package's interface as the desktop does, and the starter UI stands aside for
it; folded or made narrow, it leaves them out again.

## A telnet:// link from another app

A `telnet://` link opened outside Mudlet connects on the desktop at once (`mudlet::handleTelnetUri`): to the profile
at its address, or to a new profile it makes, named after the host and saved; a `telnets://` link also turns on the
saved profile's TLS. The app asks first, naming the address, as the desktop asks for a link inside a game
(`connectFromGameLink`), opens an unknown address in a new game's editor for the player to check and save, and
never changes a saved profile, so a `telnets://` link to a profile that does not connect securely opens a new game.
A phone opens links from messages and web pages a tap away, often by mistake: a link that connected at once would
reach whatever server it named, or log in to one of the player's games with its saved details, unasked.

## A link's Unicode host on Android 9 to 14

A `telnet://` link's host in Unicode is written in ASCII by UTS #46 with nontransitional processing, as desktop's
`QUrl::toAce` does (`TelnetLink`), through the ICU Android carries. That ICU's Unicode data is the phone's: Android 9
to 14 carry ICU 60 to 72, older than the Qt 6.12 desktop's tables, and the few characters whose mapping Unicode has
changed since come out as that older data has them. Before Unicode 15.1, capital sharp s ("ẞ.example") became "ss"
("ss.example") rather than "ß" ("xn--zca.example"), and older ICU refuses a few symbols, such as "≠", that newer
data allows. Matching the desktop there would mean shipping an ICU of the app's own, several megabytes in every APK, for
host names almost no game has; a game's ASCII name, and an xn-- name a link gives, are the same on every phone.

## Labels and TalkBack

- A label's cursor shape is not drawn: a touch screen has no pointer to shape (`docs/phase-f.md`, `label`).
- TalkBack also reads a live label when a script makes it live or changes its region, when its name changes, and (its
  name alone) when a named one's text goes blank, and the app does not wait for the profile's "Make script buttons
  reachable with the keyboard" setting (`accessibleLabels`), which the desktop waits for (`docs/phase-f.md`, "Touch
  and TalkBack"). On a phone TalkBack is the only way a blind player reaches a script's buttons, and a change
  TalkBack does not say is a change that player never learns of.
- A clickable label and a text box take touches 48 dp around, however small a script draws them, and are drawn at
  their own size (`docs/phase-f.md`, "Touch and TalkBack"). Script geometry is made for a mouse; a finger needs
  Android's minimum touch target.
- A web link in a label's text is opened by the app, with an intent, and never takes the label's visited style
  (`docs/protocol.md`, "Labels"). The engine, a service, has no activity to open a browser from, so it is not sent the
  link: Mudlet/Mudlet#13045 marks a link visited only as it follows it, and marking a web link alone would take a call
  of its own in the patch and a way to ask for it in the protocol, for a colour.
- A `prompt:` link in a label is refused while the game hides input (`docs/protocol.md`, "Labels"); the desktop puts
  its text in the password box. The app's input line takes no text from the engine in that mode, so following the link
  would mark it visited and do nothing the player can see. A `prompt:` link in the game's text is followed then, as
  the engine follows it, but its text does not reach the masked field either.
- A link Qt draws in a label's text is followed when tapped, also in a label where Mudlet's own check
  (`containsAnchorTag()`) finds no link, as when every link in it has a raw `<` in its quoted `href` or a space after
  the tag's `<`: the desktop draws those as links but does not make them clickable (`docs/protocol.md`, "Labels"). A
  link the player sees and cannot follow is a fault, not a choice a script makes, unless the script made the label
  click-through: its links are then not followed, as on the desktop (`docs/phase-f.md`, "Labels").
  Mudlet/Mudlet#13159 has the engine follow them, without marking them visited, as the desktop restyles only the links
  its check finds.
- No length in the style sheet of a label, a text box, a bar or a button is longer than 4096 of its pixels, where the
  desktop draws one of any size (`docs/phase-f.md`, "Labels"). 4096 pixels are past the side of any screen the app draws
  on, while a length of dozens of digits is infinite once it is multiplied into a screen's pixels, and Compose and
  Android throw on a corner or a size that is infinite. A `qlineargradient`'s coordinates are bounded the same way, and
  one that is not a number is 0, as Android has no gradient between such points.
- Of a label's or a text box's own sheet, a rule with a pseudo-state is not drawn (`QLabel:hover`, and also one for a
  state the widget would be in, such as `:enabled`, `:!hover` or a focused text box's `:focus`), nor one with a
  descendant or child selector (`QWidget QLabel`), an object name (`#label_<profile>_<name>`) or an attribute; the
  desktop applies those that match (`docs/phase-f.md`, "Labels"). The app's widgets are not Qt's, so no state, name,
  property or parent of one is there to match, and a touch screen has no pointer to hover.
- A label made not to fill its background (`createLabel()`'s `fillBackground` 0) is drawn with its own colour, the one
  `setBackgroundColor()` gave it, where its sheet draws no box of its own, as one made to fill is; the desktop draws
  that colour on such a label only where it is a declaration of the sheet that Qt reads (`docs/phase-f.md`, "Labels").
  The engine sends the colour as the label's `bg` (`docs/protocol.md`, "Script windows") but not `fillBackground`,
  which the headless `createLabel()` does not keep. Geyser fills its labels but a gauge's text label, whose colour is
  wholly see-through.
- A sheet's `border-image` or `background-image` of a file that does not load still counts as drawing the label's box,
  so the label's own colour is not drawn under it; the desktop draws the colour there (`docs/phase-f.md`, "Labels").
  The app asks the engine for the file only as it draws, so it does not know in time whether the file loads.
- A box's length in `em` or `ex` is not read: `padding: 1em` leaves the padding set before it, and the `border`
  shorthand with one (`border: 2em solid red`) leaves the border with no width, so none is drawn. The desktop measures
  them by its font: at Qt's default 9 pt font `2em` is 30 px and `2ex` 14 px (`docs/phase-f.md`, "Labels"). Those are
  the heights of a line and of an x in the desktop's font, which the app, drawing with Android's fonts, does not have.
- A comment between a rule's selector and its brace (`QLabel /* note */ { ... }`) is read as space; Qt drops that rule,
  and reads the rules after it. The app takes comments out of a sheet before it reads it, which keeps its reader to one
  kind of space, for a place where Geyser's sheets have no comment.
- A colour of the palette's, `palette(highlight)` and the like, is no colour in a label's, a bar's or a button's sheet,
  so it is read as one Qt reads no colour off: a property set back to none, a border in the sheet's `color`, and in a
  label's rich text black for its text and no change to its background; Qt takes the colour from the widget's palette
  (`docs/phase-f.md`, "Labels"). The app's widgets have no Qt palette, and the desktop's palette, which differs with its
  style and theme, does not reach it.
- A table in a label's text is drawn a row to a line, with its cells four spaces apart and a cell's paragraphs a space
  apart; Qt lays the cells out in a grid, each column as wide as its widest cell, so a column's cells line up, and a
  cell's paragraphs one under another in it. Nor does the app leave the room Qt leaves above and below a heading, a
  paragraph or a table (`docs/phase-f.md`, "Labels"). A label is drawn as one text, whose lines Compose lays out as a
  paragraph each, which keeps a label's links, taps and reading in one place; a grid of its own would take a layout of
  cells the size of a table, for the few labels that hold one.
- An image in a label's text that the engine cannot read is not drawn; Qt draws a small file icon in its place, 16
  pixels a side or the size the `img` gives (`docs/phase-f.md`, "Labels"). The app has no such icon of Qt's. Nor is a
  file drawn that is over 4096 pixels a side, which the engine does not send, nor the image of a `data:` URL that is not
  in base64, is an SVG or is over 4096 pixels a side, which Qt draws (an SVG where Qt's SVG image plugin is loaded, as
  Mudlet's builds load it): the app decodes only base64, as scripts write such an image, with Android's own decoder,
  which reads no SVG, and no image larger than the engine sends. Along a side whose `width` or `height` is no number or
  a negative one, Qt draws the file's own size but leaves it no room along it: with such a width the text after it is
  drawn over it, and with such a height, or one worked out from such a width, it hangs below the baseline over the line
  below. The app leaves it its room, its bottom on the baseline, as a placeholder in the line is as big as what is drawn
  in it. A label whose only text is linked images and that has no tool tip TalkBack reads by an image's `alt` or
  `title`, else its link's target, so its links can be reached; Mudlet, which reads a label of only images by its tool
  tip as the app does, reads it as nothing.
- A border whose colour the sheet does not name (`border: 2px solid`, or `border-width` and `border-style` alone) is
  drawn in the text's colour, the sheet's `color` or else the app's; Qt draws it black whatever the `color`. One it
  names but Qt reads no colour off (`border: 2px solid none`) is drawn as Qt draws it, in the sheet's `color`, or clear
  where it has none (`docs/phase-f.md`, "Labels"). A black frame on the app's dark theme would not show, and the text's
  colour is what a frame with no colour has in CSS and in the browsers that scripts' authors test their sheets in.
- A border of a gradient (`border: 2px solid qlineargradient(...)`) is drawn in one colour: a linear gradient's at
  the middle of its box, which is the colour Qt draws at the middle of each edge, and a radial or conical gradient's
  first stop (`docs/phase-f.md`, "Labels"). Qt fills each edge with the gradient across the edge's own box, so the
  colour changes along an edge and across it. The app draws a border as one stroke of one colour, which the middle
  colour stands for on every edge.
- A border whose top edge is left native (`border: 2px solid red; border-top-style: native`) is not drawn on a label,
  a text box or a bar, and leaves its content no room, as on the desktop; where the sheet also has a background, Qt
  draws the other edges, in their style (`docs/phase-f.md`, "Labels"). The app draws one border for all four edges,
  and a native top edge is what Qt draws no border of where the sheet draws nothing else.
- A text box whose style sheet sets no colours has the theme's surface and text colours; the desktop's has the
  profile's command-line colours, dark grey on black unless the player changed them (`docs/phase-f.md`, "Text
  boxes"). They make it look like the desktop's command line, which has them too. The engine does not send them, and
  the app's input line and a command line whose sheet sets no colours have the theme's colours, so a text box looks like
  the fields the player types in, as on the desktop.

## A label's border

A label's border is drawn as one solid line of one width and colour on all four sides, whatever its `border-style`
(`LabelStyle`). Where a sheet gives each side its own, the top's is taken, the first value as Qt reads it:
`border-style: solid dashed` draws all four sides solid, and `border-style: none solid` draws none, where the desktop
draws the left and right sides only and moves the text in by their width. Drawing each side apart, in Qt's dashes,
dots, grooves and ridges, would take a border of four parts for sheets that almost always give one style to all four.

## Scripts' speech and TalkBack

While TalkBack is on and the app is on screen, what a script says with `ttsSpeak()` or `ttsQueue()` is said by
TalkBack, and the script reads it as said at once: `ttsSpeechStarted` and then `ttsSpeechReady` as it is handed over,
`ttsGetState()` reading `ttsSpeechReady` and `ttsGetQueue()` empty. A new `ttsSpeak()` waits for what TalkBack is saying
rather than cutting it off, `ttsPause()`, `ttsResume()` and `ttsSkip()` cannot stop TalkBack, and the rate, pitch,
volume and voice a script sets are kept for the text to speech voice but not heard. A game line the script speaks word
for word within a second is read once. "Scripts speak through TalkBack" off, or TalkBack off, scripts speak as on the
desktop (`docs/architecture.md`, "Scripts' speech"). On the desktop a screen reader and Mudlet's speech are two voices
at once; on a phone both share one text to speech service, so a script's long line holds TalkBack's answer to the
player's touch back until it ends, and a package that speaks each line is heard twice.

## A see-through user window or switcher page

A user window whose colour a script made partly or wholly transparent shows the game area's black under it, docked or as
a page of the window switcher (`docs/phase-f.md`, "Mini consoles and user windows"). On the desktop a user window is a
dock widget, and what shows under it is the colour of Mudlet's main window, or of its own window when floating: the
desktop style's, or what the profile's style sheet gives. The app's user windows are part of the game area, with no
window or Qt style of their own, and a desktop theme's window colour drawn there would sit in the game screen beside the
console's black. A mini console in the game area shows what is under it, as on the desktop; one the stacked layout makes
a page of the switcher, from a side border, shows black too, as that layout draws no label from those borders and the
page's pane covers the console.

## A console's scroll bar

A mini console or user window a script gave a scroll bar (`enableScrollBar()`) has a thin thumb drawn over its right
edge, which takes no width from the text (`docs/phase-f.md`, "Mini consoles and user windows"). On the desktop the bar
is a widget 15 pixels wide beside the text, with a pixel between them, so the text has 16 pixels less. A script that
wraps by the window's width leaves that room itself: Geyser's `autoWrap` takes 15 pixels off before it counts the
columns to wrap at, so in such a console nothing is under the app's thumb. In one wrapped at a width the script chose
(`setWindowWrap()`), the desktop cuts the columns past the narrower text off, and the app draws them, the last under
the thumb where it is. Taking the width would make every row's text smaller, as the app sizes a console's
text to fit the columns the engine reports, and those count the whole width with or without a bar.
A finger takes the thumb in a strip 24 dp wide, wider than the thumb drawn and than the desktop's bar, which lies over
the rows' right edge: a link there under the strip goes to the thumb, not the link, until the rows or the thumb move.
The desktop's bar is beside the text and covers no link. A console too short for the thumb to move in (under about
48 dp tall) has none, where the desktop's bar is there at any height.

The thumb is also all there is of the bar: no track to tap for a page, and no arrows, as a finger scrolls the rows
themselves. It tells where the rows in view are among those the app holds, the console's newest, not among every
line the console has. The main console has no scroll bar in the app, where the desktop's has one unless a script takes
it off: it scrolls by touch, with a button back to the newest line.

## A console's font

A mini console, user window or MXP frame is drawn in the device's monospace, sans serif, serif or cursive font,
whichever the name of the font family the engine reports for it (`fontFamily`, which a script's `setFont()` sets)
points to, and in monospace for a name that points to none (`docs/phase-f.md`, "Mini consoles and user windows"). The
desktop draws the family itself. The app does so for the two of Mudlet's fonts it carries for the main console
(`ConsoleFonts.forWindow`): Ubuntu Mono, and Bitstream Vera Sans Mono once the player has picked that for the game's
text. Vera is also what the engine reports for every console no script gave a font, so until then the device's monospace
stands in for it, as it does on the main console: drawn by name, it would change the windows of every player who picked
nothing. Otherwise the app draws in Compose's four generic families:
Android gives an app the device's fonts by the generic names in its font list, not by a font's own family name, so
drawing the named font would mean finding it by the names inside each of the device's font files, and carrying the
rest of Mudlet's fonts (the proportional Bitstream Vera and Ubuntu) in the app a second time. On Android's own fonts the serif is Noto Serif, the sans serif Roboto and the monospace a font much like Mudlet's console
fonts; Mudlet's Bitstream Vera Sans and Serif are drawn in those, and its Ubuntu, a sans serif, in the sans serif. The
few device fonts with a generic name of their own besides the four, such as Coming Soon (`casual`), Carrois Gothic SC
(`sans-serif-smallcaps`) and Cutive Mono (`serif-monospace`), are not drawn by that name either: the app maps a name
by its words to the four families only, so Coming Soon is drawn in cursive, Cutive Mono in monospace, and Carrois
Gothic SC, with none of the words, in monospace, though AOSP's font list has that very font. Those generic names are
AOSP's, which a device maker's font list need not keep, so a console drawn by them could change its font from one
device to the next, where the four names always give a font: the first three are on every device, and on one whose list
has no cursive Android gives the sans serif in its place, which the size is then measured in too, so the rows still
fit. The engine takes only a family it has, as the desktop does: a script's `setFont()` with one it lacks fails, and
the console keeps its font.

The desktop keeps a console's grid in any family: `TTextEdit` draws each character centred in a cell of the font's
average width (`QFontMetrics::averageCharWidth()`), so a proportional font's letters stand in columns, unevenly spaced,
and a row of the console's columns is as wide as the console. The engine counts those columns by the same average. The
app draws the text at the size those columns give in the window, by the average width of the device font it draws in,
its printable ASCII characters', where Qt's average, under FreeType as in the engine, is the font's own OS/2 figure, of
all its glyphs or, in an older font, of its lowercase letters weighted by use, which Android's text measuring does not
give short of reading the font's file. The two differ by as much as a fifth either way even in the very font the script
named (Bitstream Vera Serif's is 0.51 em to its ASCII 0.62, as is DejaVu Serif's), and further when the device font
stands in for another, as cursive does for Coming Soon, so a console in a proportional family can be drawn a little
smaller or larger than on the desktop. A CJK font's average, of glyphs mostly a full em wide, is nearly an em, so the
engine gives a console in one about half the columns the app's ASCII average would, and the app draws it much larger
than the desktop does, though its rows still fit. The app lays each row out in the family's own widths, not a letter to
a cell. So text a game or script lines up in columns does not line up, a row of narrow letters ends short of the right
edge, and a row whose first columns would run past the width it has, as a full row of capitals does, is squeezed
sideways to it rather than cut off; what a row has past the console's columns, which a console does not wrap at unless a
script says so, is cut off at the edge, as on the desktop, though where its first columns end short of the edge some of
it shows before the edge, where the desktop's columns reach it: cutting the row at its columns instead would leave blank
a width the console has, for text the player could read. The columns are counted as the desktop counts its cells, a
grapheme at a time, two for a wide East Asian character or an emoji and none for a combining mark, but an East Asian
ambiguous character always takes one, where a profile set to draw those wide gives it two; the graphemes and the marks
are found by the device's Unicode data, older on an older Android than the Qt the desktop is built with, rather than by
Unicode's grapheme and category tables carried in the app beside the device's (the wide characters are the desktop's own
table's). Drawing each letter in a cell would need each letter's own width measured and the letter spaced out to the
cell, by a span for every letter of every row, which splits the row into as many runs of text as it has letters, each
measured and drawn on its own, as each row scrolls into view, where the app's row has a run only where its style
changes; and a letter wider than its cell would be drawn over its neighbours, as on the desktop, where the app squeezes
the row so no letter covers another. Drawing a row a letter at a time would also leave it no longer the one line of text
that links are found in under a finger and that TalkBack reads.

A console's own command line (`enableCommandLine()`) is drawn in the same font as its rows, monospace by default, as
the desktop gives it the console's font when it is made and on `setFont()`, but at the theme's size, the input
field's, which the field and a finger are sized for, a console's text being as small as 9 sp, where the desktop's takes
the font's size as well. A command line a script made in the console (`createCommandLine()`) keeps the theme's font,
where the desktop's follows the main console's font, not the console it is in (`TConsole::setFont()`): the app's input
line, the main console's own here, is in the theme's font, so the script's line stays like it, as on the desktop. A
line's style sheet (`setCmdLineStyleSheet()`) with a `font-family` that maps to one of the four families gives any
command line that family, a script's on the main window too, as a style sheet's font wins over `setFont()` on the
desktop.

## A scroll box

A scroll box draws no frame and no scroll bars (`docs/phase-f.md`, "Scroll boxes"). On the desktop it is a `QScrollArea`
with a one-pixel frame and, where its content is larger, the desktop style's scroll bars, which take their room from
what shows. On a touch screen the box scrolls under a finger and with TalkBack's scroll actions, and bars of a few
pixels would only take room the script gave its windows. A box with nothing in it to size its content, none of its
windows both visible and of some size, does not scroll: on the desktop its content keeps the size it last had, or that
of the window the box was made in, which is no part of what a script laid out. One whose windows lie so far above or
left of its top left that Qt would give its content a negative size does not scroll either, where the desktop keeps the
size it had.
A box hidden and shown again, or moved to or from a page of the switcher, starts at its top left: its scroll is kept
only while it is drawn, where a hidden `QScrollArea` keeps its scroll bars' values.

A mouse does not drag a `QScrollArea`, so on the desktop a press on a label in one is always the label's. Here a drag
that starts on a label in a box that scrolls is the box's once the box takes it, which it does along an axis it scrolls
on even at the end of its range, and so is a tap that stops its fling:
the label gets neither, not even `enter`, which comes once the touch is the label's rather than as the finger lands. A
drag the box has not taken by twice the touch slop, as along an axis it does not scroll on, is the label's.

## The error console

The error console keeps the last 1000 entries since the profile loaded or was cleared, fewer once their texts pass a
million characters, and cuts a text over 10000 characters with `…` (`docs/protocol.md`, `errorConsole`;
`docs/architecture.md`, "The error console"). Each entry shows when it came, and one raised by a trigger, alias,
script, timer, key or button opens that item's page. The desktop's console keeps what its buffer holds, as text, with
no time or way to the item. Unbounded, the list the engine gives each UI that attaches could outgrow the socket's
frame; on a phone, scrolling to the item by hand from a name in a message is slow with a finger and slower with
TalkBack.

## Log options

A game's Logging page has desktop Mudlet's log options but "Save log files in:": a game's logs always go in its
profile's `log` folder (`docs/architecture.md`, "Settings"). On the desktop a player can pick any folder for them.
On Android the folders a player can pick are the system's documents, which Mudlet's files cannot write to by a path,
and a folder of the profile's goes with it when the profile is backed up or deleted.

## Button bars

A bar and its buttons draw the touch subset of their style sheets (`docs/phase-f.md`, "Button bars and commands").

- `:hover` and `:focus` rules never apply, nor a rule for a state the app does not give a button (`:selected`,
  `:indeterminate`), even negated. A touch screen has no pointer to hover, and a focused look would stay on a button
  after each tap.
- Rules with descendant or child selectors (`QWidget QPushButton`), an object name (`#flipButton`) or an attribute
  (`[flat="true"]`) are not drawn; the desktop applies those that match. The app's widgets are not Qt's, so no name,
  property or parent of one is there to match.
- A button is as big as its content and at least 48 dp, whatever `width`, `height` and their `min-` and `max-`
  forms ask (`docs/phase-f.md`, "Touch and TalkBack"). Sizes in a sheet are made for a mouse; a finger needs
  Android's minimum touch target.
- A down push-down button keeps its tick, and a folder its arrow, whatever the sheet; `::menu-indicator` and other
  sub-controls, `text-align`, `icon-size` and `qproperty-*` are not drawn (`docs/phase-f.md`, "Button bars and
  commands"). A sheet's colours alone would leave a player who cannot tell them apart unable to see which buttons are
  down, and the button lays out its icon, name and arrow itself, as the other buttons of the app do.
- Where the sheets set a button's background, or a bar's behind a border of their own, but no `color`, its text is black
  or white, whichever reads on it; the desktop uses its palette's button text colour. Where the button is on the app's
  colour, the sheets' `color` is drawn only where it reads on it at 4.5:1, and the app's text colour where it does not;
  where a colour of the sheets' that is more than half see-through tints the app's, the app's text colour too is drawn
  only where it reads, and black or white where it does not. The app's theme may be dark or light, which a sheet written
  for the desktop's colours never saw.
- A folder's menu keeps the app's look; the desktop gives a folder's `QMenu` the bar's sheet. The app's menu is a
  Material menu with a Back entry for a folder in it, which a `QMenu` sheet's rules (`QMenu::item`) do not describe.
- A bar draws its sheet's background, images and border, not its own padding, margin or sizes; its rules for its buttons
  still set theirs. A bar is a row or strip the app lays out to fit the screen, not a window of the size Mudlet gives
  it.
- A button is no bigger than the game area: its margin, border and padding shrink by one share until they leave its
  content 48 dp of the area, and a name too long for it ends in an ellipsis, which TalkBack still reads whole; the
  desktop makes a button as big as its sheet and its name ask. A sheet's lengths are made for a desktop's window, and a
  button whose content they push off the screen could be neither read nor touched. Compose also measures nothing wider
  than 2^18 pixels, so a vertical bar of so many columns that its places add up to more has them narrower than its
  buttons ask.
- A button's `font-size` is in sp, one to each of the sheet's pixels, so its name grows with the system's font size; a
  label's is in the label's own pixels (`docs/phase-f.md`, "Labels"). A label is a drawing a script laid out to the
  pixel, which larger letters would break; a button is a control the app lays out, to be read at the size the player
  chose for text.
- The app draws its own button's colour where the desktop draws its native button, with no background colour in the
  sheets and its native frame left (`docs/phase-f.md`, "Button bars and commands"), under their `background-image`
  where they set one. Qt may also draw that native frame
  instead of a background a sheet sets without a border, as some desktop styles do, where the app draws the sheet's
  background. What the button looks like then depends on the desktop's style, and the sheet asked for the background.

## The emergency stop

Desktop Mudlet's emergency stop, a button under the main console that stops a profile's triggers, aliases, timers, key
bindings and events in one click, is a switch on the game sheet's card for the game in front, two taps away, and the
game title shows a stop sign while it holds (`docs/architecture.md`, "The emergency stop"). The row below a phone's
input line has room for a few controls only, and a button there that one stray tap turns on would leave the game's
scripts silently off; the stop sign keeps the state in sight, and TalkBack reads it with the title. What it stops, and
that it holds across a reconnect but not once the profile closes, are the desktop's.

## Recording a replay

Desktop Mudlet's replay recording button, under the main console, is a switch on the game sheet's card for the game in
front, as the emergency stop is, for the same reason (`docs/architecture.md`, "Recording a replay"). The desktop leaves
a recording in the profile's log folder for the player to find; the app, whose folders the player cannot browse, offers
the last one to Android's share sheet. The file, its name and what it holds are the desktop's.

## Playing a replay

Desktop Mudlet's replay button is on the game sheet's card, and its replay toolbar a bar under the input line while a
replay plays (`docs/architecture.md`, "Playing a replay"). The bar has no clock: libmudlet does not say when it moves,
and asking every second would keep the engine awake through a whole replay for a number TalkBack would read over the
game's text. Pause, speed and stop are the desktop's, from 1 to 1024 times.

## Timestamps and the lag

Desktop Mudlet's timestamp button and latency box, under the main console, are a switch and a line on the game sheet's
card for the game in front, for the reason the emergency stop is (`docs/architecture.md`, "Timestamps and the lag").
The desktop wraps a line in its buffer before it draws it, so each row of a long line has a timestamp of its own; the
app wraps what the engine sends as one line, so its rows after the first start under the line's text, not under a
time. The times, their format and colour, and the lag's figures are the desktop's.

## Selecting the game's text

Desktop Mudlet selects the main console's text by the character, from where a drag starts to where it ends; the app
selects whole lines, from the line a long press or TalkBack's "Select from here" started on to the one a handle, which
snaps to lines, or "Select to here" took it to (`docs/architecture.md`, "Copying the game's text"). A character under a fingertip in monospaced
game text is a fraction of the finger's width, and dragging a handle across a list that scrolls as new lines arrive
lands short or long more often than not; a line is a target a thumb and TalkBack both hit. The lines are copied as the
desktop copies a selection of whole lines, up to 200,000 characters at once: Android hands the text to the clipboard or
the share sheet in one transaction, which more would overflow, and the desktop has no such limit. The desktop's "Copy
as HTML" and "Copy as image" are not offered yet.

## The movement pad

The game screen has a movement pad over its text, or below its bottom row as the player chooses, a strip to swipe across unless the player picks keys: a way for each of the eight compass directions and for up,
down, in and out (`docs/architecture.md`, "The movement pad"). Desktop Mudlet has no such control. Its players walk
with the keyboard's number pad, which a phone does not have, and typing a direction for every room with the on-screen
keyboard up is the slowest part of playing on one. The pad adds nothing a script or a game can see: a compass key
presses the profile's key binding on the number pad key desktop players walk that way with, where the profile has one,
and otherwise sends the direction's short word as if typed, as the keys with no number pad key always do. It is the
app's own, shows for every game, without the diagonal ways in a game whose player turned its "Diagonal directions"
off, and stays away with a hardware keyboard, with which the app walks as the desktop does.
The short word is the generic mapper's for the way while the mapper translates, read from its `map.configs` at each
tap, so the pad walks in the game's language as the mapper's speedwalk does (`MapperDirections`).

## A TV remote's arrows

A TV remote's D-pad, or a game controller's, moves the focus between the game screen's controls and never presses a
profile's key binding on an arrow, nor recalls the input line's history (`HardwareKeys.fromRemote`,
`docs/architecture.md`). The desktop has no remote: its arrows are a keyboard's, which bind and recall as before, and
still do with a keyboard on a TV. A remote's arrows are the only way it has around the screen, so a profile that binds
them would leave the player stuck in the input line. Its Up from the input line reads the game's lines in desktop's
caret mode instead, a line at a time, where its centre opens the line's actions that TalkBack and a long press offer
elsewhere. Nothing a script or a game can see changes.

## Sound files with a video track

A sound or music file with a video track in it, such as an MP4 or WebM video given to `playSoundFile` or
`playMusicFile`, does not play: Qt's FFmpeg backend fails a file whose video track it has no decoder for, and the
APK's FFmpeg has none (`docs/architecture.md`, "Sound: FFmpeg"). Desktop Mudlet plays its sound. An audio file's
cover art is no video track, and the file plays. The engine shows no video at all (`playVideoFile` finds no video
widget), and Qt's FFmpeg, with its video decoders, is 17.3 MB of the APK, six times the audio-only build's 2.9 MB, for
the sound of a video.

## The Sound button

The game screen's Sound button, desktop Mudlet's toolbar "Mute all media", is there only once the game has played a
sound, music or video since it loaded, or while either mute is on (`docs/architecture.md`, "The Sound button"). The
desktop's toolbar always has it. The row below a phone's input line has room for a few controls only, which a button
for a game that never plays a sound would take from the pinned commands. The two mutes are on each game's Sound
settings page at all times, and are Mudlet's own, shared by every game, as on the desktop.

## Calls the user may overrule

Differences the app chose rather than had to, which the user may decide otherwise:

- Game text left off new-text notifications until the player turns it on, and the new-text channel quiet (no sound, no
  pop-up), as the taskbar flash is ("New game text while the app is away").
- A script's notification silent while the app is in front, and with no Reply ("A script's notification").
- One web page a script opens each time the player comes back to the app, where the desktop opens every page a script
  asks for ("A script opens a web page").
- A game's profile with nothing to lose deleted without asking, but the player's own asked about first, where the
  desktop deletes any profile with nothing to lose at once ("Deleting a profile").
- Hidden games kept on the phone alone, not in the backup or on a new phone, and forgotten once the game has a
  profile, where the desktop has no hiding at all ("Hiding one of Mudlet's games").
- No reinstall of a package the repository has at the version installed, and a Refresh button the desktop's Package
  Manager has not ("The package repository").
