# The device pass: trying the app on a real phone

The app is tested by machines on every change, but only on emulators. Some things only a real phone shows: whether a
game stays connected with the screen off for an hour, whether a phone maker's battery saver stops it, how the keyboard
feels, whether sound plays, and how TalkBack reads it all. This page asks you to try those things and write down what
you see. You do not need to be a developer, or to have a computer: a phone and a game you can log in to are enough.

Allow about two hours, spread over a day and a night. You do not have to do every part: the table below says which
parts matter most on your kind of phone. A part you skip is fine; say so in your report.

## What kind of phone you have

| Your phone | Parts to do | Why |
|---|---|---|
| An older or low-cost phone (Android 9 or 10, 3 GB of memory or less) | 1 to 7, and 12 | Is it fast enough, and does Android close the app when memory is short? |
| A Samsung, Xiaomi, Redmi, Poco, OnePlus, Oppo, Vivo, Realme, Huawei or Honor phone | 1 to 8 | These makers add their own battery savers, which may stop the app (parts 5 and 6 matter most). |
| A Google Pixel, ideally on Android 16 | All parts, 1 to 14 | The plain Android every other phone starts from. |
| A tablet, a foldable or a Chromebook | 1 to 4, 10, 11, 13 to 17 | Bigger screens show windows side by side, and often have a keyboard, a mouse or a touchpad. |
| An Android TV or Google TV (a TV, or a box or stick plugged into one) | 1 to 4, 8, 10, 18 | The app is used with the remote alone, from across the room. |

Your Android version is in the phone's Settings, under "About phone" (on some phones "Software information").

## Before you start: things the app does not do yet

Please do not report these; they are known and being worked on:

- Links in the game's main text (words the game underlines) cannot be tapped yet. Links in a script's own windows can.
- **Uninstalling the app deletes your games, scripts and maps**, and so does "Clear storage" in the phone's settings.
  Android's backup brings them back only if it made one, which needs a screen lock, and without your passwords. The
  test app is a separate app from Mudlet, so it cannot touch the real Mudlet's games.

## How to write things down

Open a new note on your phone, or use paper. For each part, write its number, then "ok", or the step number and what
happened, in your own words. "3.2: the keyboard closed after Send" is a perfect report. Some steps ask for a time or a
number: write it down as you go. A screenshot (on most phones, the power and volume-down buttons together) helps
whenever something looks wrong.

When something goes wrong, the app can collect what the developers need to find out why: tap the "?" button at the
top of "Profiles" (Help and about), then "Report a problem". The screen shows the whole report first: the app's recent log, its version
and your phone's model, with saved passwords, logins, profile names and game addresses taken out. Tap Copy and paste
it into your report under the step's number, or Share to send it another way. Nothing leaves your phone until you do.

When you are done, copy your notes into the report form (the last section).

Commands in this page are long: copying them from this page on your phone and pasting them into the input line is
easier than typing them.

## Part 1. Install and start

1. Install the test version. With Google Play: join the
   [Mudlet Android Testers](https://groups.google.com/g/mudlet-ptb-testers) group, open
   <https://play.google.com/apps/testing/org.mudlet.mudlet>, tap "Become a tester", then install Mudlet from Play.
   Without Play (some Huawei phones, or if you prefer), install **Mudlet PTB**: download `mudlet-ptb-arm64-v8a.apk` from
   <https://github.com/Mudlet/android/releases/tag/ptb> and open it; your phone asks to allow installing apps from
   the browser. On a Chromebook with an Intel or AMD chip, take `mudlet-ptb-x86_64.apk` instead.
2. Open it. On Android 13 and later it explains its notification and asks to allow notifications: allow them.
3. It opens on "Find a game": a welcome, then the games Mudlet knows. Once you have a game of your own it opens on "My
   games", with the game you last played large, and the games Mudlet knows are behind "Find a game".
4. Tap the "?" button at the top (Help and about) and write down the **version** shown at the top. Go back.

**Write down:** your phone's make and model, its Android version, the app's version, and whether you installed from
Play or from GitHub.

## Part 2. Get a game ready

Most later parts use a game you can log in to. Use a game you already play if it is listed under "Find a game", or add
it with "Add a game" (its name, address and port, which the game's website gives). If you have no game, Aardwolf and
Multi-Users in Middle-earth (MUME) in the list let you make a character in a few minutes.

1. Tap the game under "Find a game" (it connects at once), or Play for a game you added. The game's text
   appears, in colour.
2. **Write down** how many seconds it took from your tap to the first text.
3. Log in with your character.
4. Some steps below ask you to type a command that starts with `lua`. As on desktop Mudlet, a game gets Mudlet's
   default packages the first time it opens, and one of them, run-lua-code, understands these. Type `lua 1 + 1` and
   Send. The answer `2` shows in the game's text. If it does not, write down what showed.

## Part 3. Play

1. Tap the input line at the bottom. The keyboard opens, and the game's text moves up with its newest line still in
   view.
2. Type a command (`look`) and tap the keyboard's Send key. It is sent and the keyboard stays open for the next one.
   Write down what the keyboard's action key shows (it should be Send) and whether the keyboard changed what you
   typed (a capital first letter, a "correction").
3. Type half of a command you sent before: the rest of it shows greyed after what you typed. Tap the grey text: it
   goes on the line, not yet sent.
4. Tap the up arrow beside the line: your last command comes back.
5. Tap "History" below the line: the commands you sent are listed. Tap one to put it on the line.
6. Scroll the game's text up while the game is sending text: the text stays where you are, and a "Jump to the bottom"
   button counts the new lines. Tap it: you are back at the newest line.
   Before you tap it, **write down** whether the game's text shows through the button and whether its own words are
   still easy to read over that text; while your finger is on it, it is solid.
7. Turn the phone sideways and back: nothing is lost or shown twice, and a half-typed command stays.
8. Pinch the game's text with two fingers: it grows and shrinks.
9. Walk with the strip over the game's text: swipe across it the way you want to go, one room per swipe, or tap it
   for a list of every way. **Write down** whether your thumb reaches it, whether it is in the way, and what the game
   answered if a swipe did not walk. Drag the four-way arrow button beside it to move the pad anywhere over the text;
   close the app and open it again: the pad is where you left it. The close button beside it puts it away;
   "Movement pad" in the app's settings, under Appearance, brings it back, and "Movement pad over the text" there puts
   it below the input line instead. The wand button beside it lists other designs to try, Classic's arrow buttons
   among them. **Write down** which you would keep, where you put it, and why.
10. Play for ten minutes as you normally would. **Write down** anything slow, odd or hard to do.

## Part 4. Leave and come back

1. Pull down the notifications: one reads "Keeping <your game> connected".
2. Go to the home screen, use another app for five minutes, and come back to Mudlet PTB. The game is still connected,
   and the text that came while you were away is there.
3. Open the recent apps and swipe Mudlet PTB away. Open it again from the home screen: the game is still connected.
4. Turn on airplane mode for a few seconds, then off. The game's name at the bottom turns red and says the connection
   was lost; it reconnects by itself or offers Reconnect.
5. In the notification, tap Quit. The notification goes and the game is disconnected and closed. Open the app again:
   no game is open, and it does not connect by itself.

**Write down** anything that did not happen as described.

## Part 5. An hour with the screen off

This is the most important part. Desktop Mudlet's timers (scripts that do something every so often) must keep running
while your phone sleeps.

1. Plug the phone out of the charger. Connect to your game and log in.
2. Send this command (it counts a tick every minute, and sends you a notification after half an hour):
   `lua dp = {os.time()}; tempTimer(60, function() dp[#dp + 1] = os.time() end, true); tempTimer(1800, function() showNotification("Mudlet test", "Half an hour, " .. os.date("%H:%M")) end); echo("Started at " .. os.date("%H:%M") .. "\n")`
3. It answers "Started at" and the time. **Write down** that time.
4. Turn the screen off and leave the phone alone, unplugged, for at least one hour. Do not use it.
5. After the hour, turn the screen on and open the app. **Write down:**
   - whether the game is still connected (the game's name at the bottom says "Connection lost" if not), and any line
     in the game's text that starts with "The engine restarted" (copy it exactly);
   - whether the "Mudlet test" notification came, and the time it gives (it was due half an hour after the start);
   - the result of this command:
     `lua local g = 0; for i = 2, #dp do g = math.max(g, dp[i] - dp[i - 1]) end; echo(#dp - 1 .. " ticks, longest gap " .. g .. " seconds, last one " .. os.time() - dp[#dp] .. " seconds ago\n")`
     After an hour, about 60 ticks with a longest gap near 60 seconds means the timers kept running. Fewer ticks, or
     a gap of several minutes, means the phone paused them.
     An answer that mentions `dp` and "nil" means the app's engine was stopped and started again while you were away,
     which also stopped the count: write that down.
6. Does your game log out characters who stay idle? Write down what it does, if you know (the game's help usually
   says), so a lost connection can be told from the game's own rule.

## Part 6. A night on battery

Phone makers' battery savers sometimes stop apps overnight. This part finds out whether yours does.

1. Find the app's battery setting: in the phone's Settings, Apps, Mudlet PTB, Battery (on Xiaomi phones, "Battery
   saver"). **Write down** what it is set to (for example "Optimised", "Unrestricted", "Restricted", "No
   restrictions"). Leave it as it is.
2. If your phone has a battery saver or power saving mode, **write down** whether it is on. Leave it as you normally
   have it.
3. In the evening, connect to your game, send the command from Part 5 step 2, and leave the phone unplugged overnight,
   screen off.
4. In the morning, open the app and do Part 5 step 5 again (the same three things to write down).
   If the app shows "Mudlet was stopped" when you open it, Android or a battery saver stopped it in the night:
   **write that down**, then tap "Battery settings", which opens the app's page in the phone's Settings.
5. If the game was not connected in the morning, or there were far fewer ticks than minutes passed, set the app's
   battery setting to "Unrestricted" (or "No restrictions"), and do this part once more the next night. **Write
   down** both results.

Many phone makers' battery savers are described at <https://dontkillmyapp.com>, which can help you find the setting.

## Part 7. Secure connections and downloads

1. Connect to Multi-Users in Middle-earth (MUME) from "Find a game": it uses a secure connection. The game's text
   appears. **Write down** how many seconds it took.
2. Connected to any game, send this command, all on one line:
   `lua registerAnonymousEventHandler("sysDownloadDone", function(_, f) echo("got " .. f .. "\n") end) registerAnonymousEventHandler("sysDownloadError", function(_, e) echo("failed: " .. e .. "\n") end) downloadFile(getMudletHomeDir() .. "/tls-check.html", "https://www.mudlet.org/")`
   After a moment, a line starting with "got" shows. **Write down** what showed if it says "failed".

## Part 8. Sound

1. Send `lua ttsSpeak("Hello from Mudlet")`. **Write down** whether the phone said it, and whether the media volume
   buttons change how loud it is.
2. If your game plays sounds or music (some do, often after you turn it on in the game's own options), play for a
   while. **Write down** whether you hear them, and whether they keep playing with the screen off.

## Part 9. TalkBack

TalkBack is Android's screen reader. Turn it on in the phone's Settings, Accessibility, TalkBack. It changes how you
use the phone: tap once to hear something, double tap to use it, swipe right or left with one finger to move from one
thing to the next. Skip this part if you are not comfortable with it.

1. On "My games": swiping goes through "My games", the game you last played (its name), its "Edit" and "Play" buttons,
   your other games, each with "Play" and "Edit", then "Find a game" and "Add a game".
2. Connect to a game. New text from the game is read as it comes, without you doing anything. A lot of text at once
   is read once, as how many lines and the last of them, not line by line.
3. Swiping goes from the game's lines to the input line ("Command, edit box"), then its buttons, then the game's name
   ("<game>, Connected, game 1 of 1").
4. At the game's password prompt, the input line becomes a password field: TalkBack says "dot" or nothing for what you
   type, never the letters.
5. Turn airplane mode on for a moment: TalkBack says the connection was lost once, with the game's name first.
6. Open the game's settings (the gear button at the top): the section titles are read as headings, and each switch
   reads its name and whether it is on.

**Write down** anything that was not read, read twice, read wrongly or impossible to reach. If you use TalkBack every
day, your general impression is the most useful thing you can write.

## Part 10. A keyboard

Only with a Bluetooth or USB keyboard, or a Chromebook's own.

1. Typing goes into the input line, and Enter sends.
2. Ctrl+R opens the History; Escape or Back closes it.
3. Type the start of a word the game sent, then Tab: the word is completed.
4. With two games open (Part 12), Ctrl+Tab switches between them.
5. The arrow buttons for walking (Part 3) are away while the keyboard is connected, and back once it is not.
6. Hold the Meta key (the Search or Windows key) and press /: Android's list of keyboard shortcuts shows Mudlet's
   under "In a game", among them Alt+E, Ctrl+R and Ctrl+Tab. A Chromebook may show its own list instead; note which.
7. In a game, type a command but do not send it, and press Escape: you stay in the game and the command is selected.
   Back (the button or the gesture) still leaves the game. Open the map with its button: Escape closes it.
8. In the Settings and in a profile's editor, Escape goes back, as Back does.
9. In a game, press Ctrl+F: the search bar opens. Escape closes it, and typing goes into the input line again.
10. In Help and about (the start screen's "?" button), press Tab again and again: it goes through every link and on through the
    licence list, and after the last licence to Back, then "Open the releases page" and "Report a problem".

## Part 11. Look and size

1. Turn the phone's dark theme on and off (Settings, Display): every screen of the app follows it.
2. Set the phone's font size to its largest (Settings, Display, Font size): the app's text grows and nothing is cut
   off. Set it back.
3. On Android 12 or later: the app takes its colours from your wallpaper. In the app's settings (the gear on
   "Profiles"), turn "Colours from my wallpaper" off: it uses Mudlet's own colours. The game's text keeps its colours
   either way.
4. Go back from any screen with the back gesture (a swipe from the screen's edge): the screen you are going back to
   shows as your finger moves.

## Part 12. Several games at once

1. Connected to a game, tap the game's name at the bottom, then "Open another game", and connect a second game. The
   name at the bottom shows "2".
2. Swipe the game's name sideways to switch games; tap it to see both games and switch from there.
3. Open a third game. On a phone with little memory, use the phone for a few minutes, then come back: **write down**
   whether all three are still connected.
4. Close one game from that list: it asks first if the game is connected.

## Part 13. Scripts

1. Tap the wand button (Scripts). Triggers, Aliases, Scripts, Timers, Keys and Buttons are listed, with the `lua`
   alias of the run-lua-code package among the aliases.
2. Tap Triggers, "New trigger". Add a pattern `You see` (or a few words your game often sends), type `echo("seen\n")`
   in the Lua field, and Apply. Go back to the game: after a line with those words, "seen" shows.
3. Tap Timers, "New timer". Set Seconds to 30 and "Send to the game" to `look`, Apply, go back and switch it on:
   `look` is sent every 30 seconds. Switch it off again.
4. **Write down** anything hard to do with a phone's keyboard, or that did not work.

## Part 14. The map

1. Connect to a game that offers its map (Achaea, Aetolia, Imperian, Lusternia or Starmourn from "Find a game"
   should; so do many others with a mapping script). Tap the Map button at the top. If there is no map yet, it offers to
   download it: tap that, and the map appears.
2. Walk around in the game: the map follows you. A tap on a room shows its name and exits, with "Walk here".
3. Pinch to zoom; "Find a room" with part of a room's name lists the matches.
4. Tap the Map button again: the map goes behind the game's text, faint, and follows you there.

## Part 15. Big screens

On a tablet, an unfolded foldable, or a Chromebook:

1. Turn it sideways: on "Profiles", Edit opens the game's editor beside the list, and Back closes it. Open it again,
   change the host, and fold the foldable (or turn the tablet upright): the editor fills the screen with your change in
   it; unfold (or turn it back), and it is beside the list again, the change still there.
2. On a Chromebook, resize the app's window: the game's text fits the new width.
3. If your game has its own screen layout with chat windows or gauges (many do), they show where the game put them,
   beside the text, without turning anything on. On a foldable, folded, they go and the text has the screen (unless
   "Show its interface anyway" is on for it in the packages); unfolded, they come back.
4. Fold and unfold a foldable while a game is connected: the game stays connected and nothing is shown twice.
5. Stand a foldable half open on a table, as a laptop, while a game is connected: the game's text is above the fold, and
   the input line and the movement pad are below it. Open it flat: the text reaches down to the input line again.

## Part 16. A mouse and a touchpad

On a Chromebook, or a tablet or phone with a mouse or a touchpad (a keyboard cover's counts), with a game connected.
The app should take the mouse as desktop Mudlet does.

1. Roll the mouse wheel over the game's text: it scrolls three lines a notch, one line with Shift held, and half the
   screen with Ctrl held. Scroll back to the bottom: new lines are followed again. A touchpad's two-finger scroll moves
   it smoothly.
2. Rest the pointer on a link in the game's text (words the game underlines): the pointer becomes a hand, and if the
   game gave the link a hint, it shows below the pointer and goes when you move off the link.
3. Right-click a link that offers a menu (a long press on it opens one): the menu opens. Right-click the text away from
   links: the line is selected, with Android's text toolbar (Copy, Share) beside it. Neither follows the link, and the
   screen does not go back.
4. Rest the pointer on the game's text away from links: it is an I-beam, as over text you can type in. Hold the left
   button on a line and drag down over two more lines: the three are selected, with the toolbar beside them; dragging
   to the bottom edge scrolls. Click the input line and press Ctrl+C: the selection ends, and pasting in another app
   gives the three lines. Type a word in the input line, select it and press Ctrl+C: with nothing selected in the
   game's text, the word is copied. A click on a link without a drag still follows it.
5. If your game's screen layout has chat windows, do steps 1 and 3 in one of them too.
6. Open the map (part 14). Roll the wheel over it: it zooms about the pointer, faster with Ctrl held. A touchpad's pinch
   zooms it too. Right-click a room: it is picked and its card shows. Right-click empty space: nothing changes.
7. If your game's screen layout has buttons or gauges, rest the pointer on one: a hint shows if the game gave it one.
   Right-click one that has a right-click menu on desktop Mudlet: the same menu opens.
8. Turn TalkBack on (part 9) with the mouse still plugged in: TalkBack reads the screen as before.
9. Drag a package's `.mpackage` or `.xml` file from the Files app onto the game's text: the text is outlined while the
   file is over it, and on the drop the package installs, as on desktop Mudlet, which the game's text says.
10. Rest the pointer on a button that is only an icon, such as the start screen's Help and about ("?") or the game's menu: after a
    moment its name shows under it, and goes when you move off it or click. A finger on it shows none.

## Part 17. A window you resize

On a Chromebook, or a tablet with Android's desktop windowing (on Android 16 and later: open the app's handle at the
top of the screen and pick the desktop view), with a game connected:

1. The app fills its window, with no black bars at the sides, maximised or not.
2. Drag the window's edge to make it narrow, then wide, then tall, then wide again. The game's text fits each new size,
   the game stays connected, what you typed in the input line stays, and the screen does not start again.
3. On a wide window, the map stands beside the text; on a narrow one, the map button brings it to the front.
4. Unplug or fold away the keyboard, and plug it back in: the screen does not start again, and the input line keeps
   what you typed.
5. Snap the window to half the screen, then maximise it again: the same as step 2.
6. Go back to "Profiles". Save a game's profile as a `.zip` (its Edit, then "Export to a file"), open the Files app
   beside the app, and drag the `.zip` onto the list: the list is outlined while the file is over it, and once you let
   go the app shows what the file holds and asks for a name, as opening the file with Mudlet does. Cancel writes
   nothing.
7. With a game connected, change the display size (on a Chromebook: Settings, Device, Displays, Display size; on a
   tablet: Settings, Display), or drag the window to a monitor of another size: the text and buttons grow or shrink,
   the game's text fits the window again, the game stays connected, what you typed stays, and the screen does not
   start again.

## Part 18. A TV and its remote

On an Android TV or Google TV, with the remote alone (no keyboard), from where you would sit:

1. Mudlet is in the TV's list of apps with its banner, and opens from it.
2. Nothing is cut off at the edges of the screen, on the start screen, the game screen or the settings, nor in a
   sheet or a long list that opens over them (the command history, the settings' list of languages).
3. You can always see which control the remote is on.
4. With the arrows and the centre button, open a game. Choose the input line: the TV's keyboard comes up, and what
   you type is sent.
5. From the input line, with the TV's keyboard put away (Back), Up goes to the game's last line, Up again to the line
   before, and Down past the last line back to the input line. On a line, the centre button opens a menu with "Copy line"; Back closes it.
6. Reach the game's menu, the settings and the scripts with the remote, and come back with Back.
7. Edit a game's profile, and search the settings: the arrows go through the text fields with no keyboard coming up,
   the centre button on one brings the TV's keyboard up, and Back puts it away.
8. Leave the game running, go to the TV's home screen for ten minutes, and come back: the game is still connected.
9. Open the TV's notifications, if it has any (on Google TV, in the settings panel): write down whether "Keeping
   <your game> connected" is there. Many TVs show no notifications at all, and the game stays connected either way.

## Sending your report

Open <https://github.com/Mudlet/android/issues/new?template=device-pass.md> (you need a free GitHub account), fill in
the form with your notes and screenshots (drag them into the text box, or tap it and attach them), and press
"Create". If you have no GitHub account, write your report in Google Play's feedback for Mudlet PTB instead.

Please never put your game password, or anything else private, in a report or a screenshot.

## For developers

Testers who have a computer with `adb` and CI's debug APK (`mudlet-debug-apk`, which has the Self-test
screen) can also run the full list behind this page: "On-device checklist" in [`architecture.md`](architecture.md),
whose items 2 to 13 and 33, and a few steps elsewhere, need the Self-test. Reports go in the same form, with the
checklist's item numbers.
