#pragma once

#include <QByteArray>
#include <QDateTime>
#include <QList>
#include <QPointF>
#include <QRect>
#include <QSize>
#include <QString>
#include <QStringList>

#include <optional>

struct ColorRun
{
    int start = 0;
    int length = 0;
    // 0-15 for the ANSI palette, rgbFlag | 0xRRGGBB for an exact colour, -1 for the default
    int fg = -1;
    int bg = -1;
    int attributes = 0;
    // The link the run is part of among the engine's links, 0 for none
    int link = 0;
    static constexpr int rgbFlag = 0x1000000;
    enum Attribute { bold = 1, italic = 2, underline = 4, strikeOut = 8, reverse = 16, overline = 32, blink = 64, fastBlink = 128, concealed = 256 };
    bool operator==(const ColorRun&) const = default;
};

// A window a profile's scripts made, as THeadlessSession::ScriptWindow describes it, for the UI to draw
struct ScriptWindowInfo
{
    QString name;
    // Upstream's enum name: miniConsole, userWindow, label, commandLine, textBox, scrollBox, mapper or mxpFrame
    QString kind;
    // The window it is in, and that window's kind; both empty for the main window's area, a dock or an external frame
    QString parent;
    QString parentKind;
    // In the parent's pixels; empty for a console's own command line
    QRect geometry;
    bool visible = false;
    bool shown = false;
    int stackOrder = 0;
    // As ColorRun's, -1 for none; its alpha from 0 to 255, which a label's may have below 255
    int background = -1;
    int backgroundAlpha = 255;
    // Empty and 0 for none
    QString fontFamily;
    double fontSize = 0;
    bool inDock = false;
    // A user window's
    struct Dock
    {
        bool autoDock = true;
        // left, right, top or bottom
        QString area;
        bool floating = false;
        QString title;
        bool operator==(const Dock&) const = default;
    };
    std::optional<Dock> dock;
    // A mini console's, user window's or MXP frame's
    struct Console
    {
        // The row it is scrolled back to, none while it follows new lines
        std::optional<int> scrolledBackTo;
        int columns = 0;
        int rows = 0;
        bool scrollBar = false;
        bool timeStamps = false;
        bool operator==(const Console&) const = default;
    };
    std::optional<Console> console;
    // An MXP frame's tab header, drawn along its top above its console: each page by the name of the MXP frame it
    // shows, the first being this frame's own console, with the title on its tab, and the index of the one in front.
    // None for a frame without a header, a page among them, and the other kinds
    struct FrameTabs
    {
        QStringList pages;
        QStringList titles;
        int current = 0;
        bool operator==(const FrameTabs&) const = default;
    };
    std::optional<FrameTabs> frameTabs;
    // A command line's own Qt style sheet, as setCmdLineStyleSheet() gave it; empty for none and the other kinds
    QString styleSheet;
    // The packages whose code made it, sorted; empty for the profile's own, a mapper and an MXP frame. mobile is false
    // only when none of them declares an interface that fits a phone, for the UI to leave it out
    QStringList packages;
    bool mobile = true;
    bool operator==(const ScriptWindowInfo&) const = default;
};

// Rows of a mini console, user window or MXP frame, after its wrap
struct WindowText
{
    struct Row
    {
        QString text;
        // A fg is always a colour, as the UI does not know the console's own; a bg of -1 is the window's
        QList<ColorRun> runs;
        bool prompt = false;
        // Carries on from the row above
        bool wrapped = false;
    };
    // How many rows the console holds, and the one rows starts at, from 0
    int lineCount = 0;
    int first = 0;
    QList<Row> rows;
    // The last rows a window's text is sent with unasked
    static constexpr int recentRows = 300;
};

// What a label shows, as THeadlessSession::LabelContent describes it: its geometry, background and font are its
// ScriptWindowInfo's
struct LabelInfo
{
    QString name;
    // Qt rich text; empty while an image or movie shows
    QString text;
    // The file of a raster image while it shows, or of an SVG one, drawn under the text with the tint, rotation and shear
    QString image;
    bool svg = false;
    // As ColorRun's, -1 for none, with its alpha from 0 to 255
    int svgTint = -1;
    int svgTintAlpha = 255;
    double svgRotation = 0;
    double svgShearX = 0;
    double svgShearY = 0;
    // The file of a movie while it plays or is paused; the frame it shows while paused, -1 while it plays
    QString movie;
    bool moviePaused = false;
    int movieFrame = -1;
    // In percent of the file's own speed
    int movieSpeed = 100;
    // Invalid for the file's own
    QSize movieSize;
    QString toolTip;
    bool clickThrough = false;
    QString accessibleName;
    bool accessibleButton = false;
    // How a screen reader is told of new text, as setLabelLiveRegion() gave it: "polite" or "assertive", empty for off
    QString liveRegion;
    // What a screen reader reads it as, as a progress bar's, as setLabelAccessibleValue() gave it: value, from min to
    // max. Geyser gives a gauge's back label the gauge's value. None for a label without one
    struct AccessibleValue
    {
        double value = 0;
        double min = 0;
        double max = 100;
        bool operator==(const AccessibleValue&) const = default;
    };
    std::optional<AccessibleValue> accessibleValue;
    // The label's own, which Mudlet does not interpret
    QString styleSheet;
    bool operator==(const LabelInfo&) const = default;
};

// What a text box from createTextEdit() holds, as THeadlessSession::TextBoxContent describes it
struct TextBoxInfo
{
    QString name;
    // Plain text, lines split by newlines
    QString text;
    // The player cannot type in it; a script still sets its text
    bool readOnly = false;
    // Shown while it is empty
    QString placeholder;
    // The box's own, which Mudlet does not interpret
    QString styleSheet;
    // Tab moves on to the next control rather than typing a tab
    bool tabMovesFocus = false;
    bool operator==(const TextBoxInfo&) const = default;
};

// A button on a button bar, or an entry of a button's menu, as THeadlessSession::Button describes it
struct BarButton
{
    // Its action's id, which IEngine::pressButton() takes
    int id = 0;
    QString name;
    // The icon's file, for IEngine::image(); empty for none
    QString icon;
    // Its own, over its bar's; empty for a menu entry
    QString styleSheet;
    // A push-down button stays down, checked, from one press to the next
    bool pushDown = false;
    bool checked = false;
    // A folder, whose press opens a menu of its children
    bool menu = false;
    QList<BarButton> children;
};

// A key and its modifiers as Qt's key event gives them, as THeadlessSession::keyBindings() lists them
struct KeyBinding
{
    int key = 0;
    int modifiers = 0;
    bool operator==(const KeyBinding&) const = default;
};

// A bar of buttons a profile's scripts or packages made, as THeadlessSession::ButtonBar describes it
struct ButtonBar
{
    int id = 0;
    QString name;
    QString styleSheet;
    // Upstream's enum name: top, left or right for the strip of the main console it is in, floating for a toolbar
    QString place;
    bool vertical = false;
    // A horizontal bar fills each column top to bottom with this many buttons, a vertical one each row left to right
    int columns = 1;
    // How many places of that grid are left empty before the first button
    int fillerOffset = 0;
    QList<BarButton> buttons;
};

// A command a package's addCommand() added, as THeadlessSession::AddonCommand describes it; its pulse colours and
// interval are left out
struct AddonCommandInfo
{
    // What addCommand() returned, which IEngine::activateCommand() takes
    int id = 0;
    // Empty for one no package's code added
    QString package;
    QString name;
    QString icon;
    QString tooltip;
    // The submenus it sits in, separated by '/', and its shortcut as the script wrote it; both empty off the menu
    QString menuPath;
    QString shortcut;
    bool onMenu = false;
    bool onToolbar = false;
    bool enabled = true;
    bool checkable = false;
    bool checked = false;
    bool pinned = false;
    bool pulse = false;
};

// The main window's area: the size the UI gave (empty for none), the main console's grid in characters, where its
// text goes in pixels, which is the area less the borders scripts set, and the colour of those borders
// (setBorderColor(), as ColorRun's: ColorRun::rgbFlag | 0xRRGGBB, -1 for none); and whether the profile's scripts lay
// out for a main window of any shape (setAdaptiveLayout())
struct MainArea
{
    QSize size;
    QSize grid;
    QRect textRect;
    int borderColor = -1;
    bool adaptive = false;
    // What a package's code set for the whole profile: a border, the main background image or a style sheet
    // (borderTop, borderRight, borderBottom, borderLeft, backgroundImage, appStyleSheet or profileStyleSheet), the
    // packages that set it last, sorted, and whether one of them declares an interface that fits a phone. Only those a
    // package set, in that order
    struct Look
    {
        QString look;
        QStringList packages;
        bool mobile = true;
        bool operator==(const Look&) const = default;
    };
    QList<Look> looks;
    bool operator==(const MainArea&) const = default;
};

// The map the game offers for download (GMCP's Client.Map), and how the download IEngine::downloadMap() began goes
struct MapDownload
{
    enum class State { none, downloading, loaded, failed, cancelled };
    bool offered = false;
    // The offered URL's host alone: never its user name, password, path or query
    QString host;
    // none until a download is asked for since the profile loaded; cancelled once IEngine::cancelMapDownload() stopped it
    State state = State::none;
    // While downloading, what Mudlet's progress dialog says, and how far it has got of maximum: 0 until its progress
    // starts, then Mudlet's guess of 4000000 bytes until the server says the size, so value can pass it
    QString label;
    int value = 0;
    int maximum = 0;
    // While downloading, until it has arrived and is being loaded
    bool cancelable = false;
    // Why it failed, as Mudlet said in the console, with no more of any URL than its scheme and host
    QString error;

    bool operator==(const MapDownload&) const = default;
};

// A map file IEngine::loadMapFile() or saveMapFile() loads or saves, which runs within that call, and how it ended
struct MapFile
{
    enum class Operation { load, save };
    enum class State { running, done, failed, cancelled };
    Operation operation = Operation::load;
    State state = State::running;
    // While running, what Mudlet's progress dialog says and how many rooms of maximum it has gone through: empty and
    // 0 for a binary map, which shows none, and until a JSON or XML map's progress starts
    QString label;
    int value = 0;
    int maximum = 0;
    // While running, once a JSON map's progress has started: an XML or binary map cannot be stopped
    bool cancelable = false;
    // Why it failed, as Mudlet says; the main console says more
    QString error;

    bool operator==(const MapFile&) const = default;
};

// A replay playing in the profile, as the GUI's replay toolbar shows it: held by IEngine::setReplayPaused(), and how
// many times its recorded pace it plays at, 1 to 1024; 0 with none playing
struct Replay
{
    bool playing = false;
    bool paused = false;
    int speed = 0;

    bool operator==(const Replay&) const = default;
};

// Whether the profile has set a sound, music or video going since it loaded, and the main window's mutes, which are
// every profile's: the sounds scripts play (Mudlet's muteMediaAPI) and those the game sends (muteMediaGame)
struct Sounds
{
    bool played = false;
    bool scriptsMuted = false;
    bool gameMuted = false;

    bool operator==(const Sounds&) const = default;
};

// The game's certificate the profile's last secure connection was refused for, as THeadlessSession::RefusedCertificate
struct RefusedCertificate
{
    QString issuedTo;
    QString issuer;
    QDateTime expires;
    QString serial;
    bool expired = false;
    bool selfSigned = false;
    // Any other error, which only sslIgnoreAll lets past
    bool others = false;
    // In Qt's words, English
    QStringList errors;

    bool operator==(const RefusedCertificate&) const = default;
};

// A room a map frame drew, at its middle in the frame's pixels
struct MapRoomPlace
{
    int id = 0;
    QPointF position;
    QString name;
    bool operator==(const MapRoomPlace&) const = default;
};

// What a map frame laid out, as THeadlessSession::mapView() says, and the last IEngine::moveMap() it draws
struct MapViewInfo
{
    int area = 0;
    QString areaName;
    int level = 0;
    // Rooms across the frame's narrow side, and the least and most IEngine::moveMap() zooms to
    double zoom = 0;
    double minZoom = 0;
    double maxZoom = 0;
    bool following = true;
    int playerRoom = 0;
    // A room's cell in the frame's pixels
    double roomSize = 0;
    // The seq of the last IEngine::moveMap() on this map that the frame draws, 0 for none
    qint64 moved = 0;
    QList<MapRoomPlace> rooms;
    // The levels of the area that have rooms, lowest first
    QList<int> levels;
    bool operator==(const MapViewInfo&) const = default;
};

// A contributor's part of the map info box (THeadlessSession::mapInfo()), its colour as #rrggbb
struct MapInfoLine
{
    QString text;
    bool bold = false;
    bool italic = false;
    QString color;
    bool operator==(const MapInfoLine&) const = default;
};

// The map info box of a map frame, which the frame's picture leaves out for the UI to show as text: no box with no
// lines; its background as #rrggbb, with its alpha from 0 to 255
struct MapInfo
{
    QList<MapInfoLine> lines;
    QString background;
    int backgroundAlpha = 255;
    bool operator==(const MapInfo&) const = default;
};

// The profile's 2D map as its mapper window shows it, its size the window's in pixels, so that a point of it is a
// point of the window, with the PNG at that size times IEngine::setMapScale()'s scale; or the app's own map, whose
// size is in the map's pixels as IEngine::setAppMapSize() asked for it, with the PNG at that size times the scale
// asked for
struct MapFrame
{
    QByteArray png;
    QSize size;
    // Whether the map is only viewed, not edited
    bool viewOnly = true;
    // None where the frame showed no area
    std::optional<MapViewInfo> view;
    MapInfo info;
    bool operator==(const MapFrame&) const = default;
};

// A room of the map that IEngine::findRooms() found: its id, its name, its area's id and name, how the text matched
// it, and the fewest exits from the player's room to it, -1 for no way there
struct RoomMatch
{
    // The name is the text, ignoring case, or starts with it, or holds it; or the text is the room's id
    enum class Match { exact, prefix, contains, id };
    int id = 0;
    QString name;
    int areaId = 0;
    QString area;
    Match match = Match::contains;
    int steps = -1;
};

// What IEngine::findRooms() found, best first (RoomMatch::Match in order, with id as exact, then the rooms in the
// player's area, then the fewest steps, then by name and id); more when there were more than maxRooms
struct RoomList
{
    static constexpr int maxRooms = 100;
    QList<RoomMatch> rooms;
    bool more = false;
};

// A way out of a room: one of the twelve directions, "n" to "out", or a special exit's command
struct RoomExitInfo
{
    QString direction;
    int to = 0;
    QString toName;
    bool locked = false;
};

// A room of the map, as IEngine::roomInfo() gives it; steps as RoomMatch's
struct RoomDetails
{
    int id = 0;
    QString name;
    int areaId = 0;
    QString area;
    int x = 0;
    int y = 0;
    int z = 0;
    int steps = -1;
    QList<RoomExitInfo> exits;
    // What the map's editing sets: the symbol drawn on it, its environment and the colour that draws, as #rrggbb, its
    // weight for the speedwalk and whether the speedwalk avoids it
    QString symbol;
    int env = -1;
    QString color;
    int weight = 1;
    bool locked = false;
};

// An environment a room of the map can be given, with the colour it draws rooms in, as #rrggbb
struct MapEnvInfo
{
    int env = 0;
    QString color;
};

// An area of the map that has rooms
struct MapAreaInfo
{
    int id = 0;
    QString name;
};

// A trigger, alias, script, timer, key or button of the profile, as the desktop's script editor lists it
struct ScriptItemInfo
{
    int id = 0;
    // 0 for the top level
    int parent = 0;
    QString name;
    bool folder = false;
    // Switched on, whether or not it can run
    bool enabled = false;
    // Runs: switched on, compiled, and in folders that run
    bool active = false;
    // The package or module it came with; empty for the player's own
    QString package;
    // Why it cannot run, as plain text
    QString error;
    // What a list shows under the name, as plain text: its patterns, event handlers, time, key or command
    QString summary;
    // The folder a module's items came in, which Mudlet neither moves nor deletes
    bool pinned = false;
};

// A package the profile has installed, as the desktop's Package Manager lists it: all but name empty for one that
// gave no details
struct PackageInfo
{
    QString name;
    QString title;
    QString author;
    QString version;
    // Markdown, with $packagePath already standing for the package's folder
    QString description;
    // The icon's file, for getImage; empty for none
    QString icon;
    // Its config.lua, setPackageInfo() or setModuleInfo() declares an interface that fits a phone (mobile = [[yes]])
    bool mobile = false;
};

// What IEngine::installPackage() did, as THeadlessSession::PackageResult says it
enum class PackageInstallResult { installed, installedWithErrors, alreadyInstalled, failed };

// An entry of the editor's error console, as THeadlessSession::ErrorConsoleEntry gives it: a Lua error, a
// printError() or, for debug, a debugc(). kind and item are the trigger, alias, script, timer, key or button that
// raised it, as ScriptItemInfo names them, empty and 0 where Mudlet names none the editor shows; line is the line of its
// Lua the message names, 0 for none. n counts the profile's entries from 1; at is when, in ms since the epoch
struct ErrorConsoleEntry
{
    qint64 n = 0;
    qint64 at = 0;
    bool debug = false;
    QString object;
    QString function;
    QString event;
    QString message;
    QString kind;
    int item = 0;
    int line = 0;
};

// Everything the engine tells its host. Every method must be implementable
// over a byte stream, so arguments are plain values only.
class IFrontend
{
public:
    // The fewest lines of the main console a UI keeps and the frontend replays to one (status scrollback), whatever
    // the profile's scrollback length
    static constexpr int leastScrollbackLines = 2000;

    virtual ~IFrontend() = default;
    // time: when the game's text arrived, or the profile wrote it, in milliseconds since the epoch, as the console's
    // timestamps show it. lineId: what lineUpdated names the line by, 0 for a line it never does.
    virtual void line(const QString& text, const QList<ColorRun>& runs, bool isPrompt, qint64 time, qint64 lineId) = 0;
    // A script changed or deleted a line already sent by line(), named by its lineId
    virtual void lineUpdated(qint64 lineId, const QString& text, const QList<ColorRun>& runs, bool isPrompt, bool deleted) = 0;
    // The line still being written below the last one, shown until it is replaced; empty for none
    virtual void tail(const QString& text, const QList<ColorRun>& runs, bool isPrompt, qint64 time) = 0;
    // The console was emptied: every line sent before, and the tail, are gone
    virtual void cleared() = 0;
    // A script's showNotification(); expireMs: how long it shows, as the script asked, or 0 for none given
    virtual void notify(const QString& title, const QString& text, int expireMs) = 0;
    virtual void status(const QString& key, const QString& value) = 0;
    // The game hides what the player types, as for a password, or has stopped
    virtual void hiddenInput(bool wanted) = 0;
    // The input line's history, newest first, once a profile has loaded; IEngine::history() is read at other times
    virtual void history(const QStringList& lines) = 0;
    // A script set the whole input line
    virtual void commandLine(const QString& text) = 0;
    // What a script asks screen readers to say; assertive interrupts what they are saying
    virtual void announce(const QString& text, bool assertive) = 0;
    // What IEngine::link() gives for these links may have changed
    virtual void linksChanged(const QList<int>& ids) = 0;
    // A script's alert() or the game's bell asks for the player's attention for that long, 0 until they come back
    virtual void attention(int ms) = 0;
    // What the player typed ahead of the game hiding input is to move from the input line into the masked one
    virtual void moveTypedLine() = 0;
    // Every window the profile's scripts made, parents first, and what each of its labels shows and text boxes hold:
    // whole each time, empty with no profile open
    virtual void windows(const QList<ScriptWindowInfo>& windows, const QList<LabelInfo>& labels, const QList<TextBoxInfo>& textBoxes) = 0;
    // A console's last WindowText::recentRows rows, as they may have changed; IEngine::windowText() is read at other times
    virtual void windowText(const QString& window, const WindowText& text) = 0;
    // Sent when it changes
    virtual void mainArea(const MainArea& area) = 0;
    // A script set a window's command line, or Mudlet emptied it after a command
    virtual void windowCommandLine(const QString& name, const QString& text) = 0;
    // The profile's button bars, in the order of its actions: whole each time, empty with no profile open
    virtual void buttonBars(const QList<ButtonBar>& bars) = 0;
    // The commands the profile's packages added, in the order they were added: whole each time, empty with no profile
    // open
    virtual void commands(const QList<AddonCommandInfo>& commands) = 0;
    // The keys IEngine::pressKey() gives a binding of the profile now, each once: whole each time, empty with no
    // profile open
    virtual void keyBindings(const QList<KeyBinding>& bindings) = 0;
    // The map drawn again while the mapper window shows; none once it hides or goes, or the map could not be drawn
    virtual void map(const std::optional<MapFrame>& frame) = 0;
    // The app's own map (IEngine::setAppMapSize()) drawn again, as it was asked for or as it changed; none while
    // there is nothing to draw, as with no profile open or a map with no rooms, and once as an empty size stops it,
    // with nothing more until a size is asked for again
    virtual void appMap(const std::optional<MapFrame>& frame) = 0;
    // The map the game offers and the download of it, on each change; as none offered once a profile closes
    virtual void mapDownload(const MapDownload& download) = 0;
    // A map file being loaded or saved, from inside the call that does it, so each is written out before it returns
    virtual void mapFile(const MapFile& file) = 0;
    // On each change; as none played and nothing muted once a profile closes
    virtual void sounds(const Sounds& sounds) = 0;
    // A package was installed or removed, by the UI, a script or the profile's default packages
    virtual void packagesChanged() = 0;
    // The answer to IEngine::installPackage() for the file at path: why, where it did not install cleanly
    virtual void packageInstalled(const QString& path, PackageInstallResult result, const QString& error) = 0;
    // A new entry of the error console; IEngine::errorConsole() is read at other times
    virtual void errorConsoleEntry(const ErrorConsoleEntry& entry) = 0;
    // IEngine::clearErrorConsole() emptied it
    virtual void errorConsoleCleared() = 0;
    // The game offers its secure port while the connection is not encrypted, for IEngine::answerSecureOffer(); not
    // offered once answered, once its connection ends and with no profile open
    virtual void secureOffer(bool offered) = 0;
    // Why the last secure connection ended, when it was the game's certificate; none once the next connection is tried
    // and with no profile open
    virtual void certificateRefused(const std::optional<RefusedCertificate>& certificate) = 0;
    // Whether the profile's scripts are stopped, by IEngine::setScriptsStopped(), on each change, and false once it closes
    virtual void scriptsStopped(bool stopped) = 0;
    // Whether the profile records a replay, on each change, and the name of the file in its log folder of the last
    // recording saved since it loaded, empty for none; false and empty once it closes
    virtual void replayRecording(bool recording, const QString& file) = 0;
    // A replay of the profile, whether the player or a script began it, as it starts, is held or let go, changes speed
    // and ends; none playing once the profile closes
    virtual void replay(const Replay& replay) = 0;
};
