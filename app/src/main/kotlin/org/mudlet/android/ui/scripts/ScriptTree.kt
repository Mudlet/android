package org.mudlet.android.ui.scripts

import org.mudlet.android.protocol.EngineMessage
import org.mudlet.android.protocol.KeyModifier
import org.mudlet.android.protocol.ScriptItem
import org.mudlet.android.protocol.ScriptItemDetails
import org.mudlet.android.protocol.ScriptItemKind
import org.mudlet.android.protocol.ScriptItemNode
import org.mudlet.android.protocol.ScriptSearchField
import org.mudlet.android.protocol.ScriptSearchMatch
import org.mudlet.android.protocol.TriggerPattern
import org.mudlet.android.protocol.TriggerPatternType
import org.mudlet.android.ui.settings.searchMatches

/** An item of the script library, known across kinds: ids are unique within a kind only. */
data class ScriptItemKey(val kind: ScriptItemKind, val id: Int) {
    /** For a route or rememberSaveable: what [decode] reads back. */
    fun encode() = "${kind.wire}/$id"

    companion object {
        fun decode(text: String): ScriptItemKey? {
            val kind = ScriptItemKind.fromWire(text.substringBefore('/')) ?: return null
            val id = text.substringAfter('/', "").toIntOrNull() ?: return null
            return ScriptItemKey(kind, id)
        }
    }
}

/** What an item is known by. */
val ScriptItem.key: ScriptItemKey get() = ScriptItemKey(kind, node.id)

/** The items in the folder [parent] (0 for the top level), in the order the engine listed them. */
fun List<ScriptItemNode>.childrenOf(parent: Int): List<ScriptItemNode> = filter { it.parent == parent }

/** These, [kind]'s items, without those of [hidden] (deleted, with their Undo offered) and what is in them. */
fun List<ScriptItemNode>.withoutHidden(kind: ScriptItemKind, hidden: List<ScriptItemKey>): List<ScriptItemNode> {
    val gone = hidden.filter { it.kind == kind }.mapTo(HashSet()) { it.id }
    if (gone.isEmpty()) return this
    // Depth first, so each folder comes before what is in it
    return filter { item ->
        val inGone = item.id in gone || item.parent in gone
        if (inGone) gone.add(item.id)
        !inGone
    }
}

/** The folders from the top level down to [folder], [folder] last; empty for the top level or a folder not listed. */
fun List<ScriptItemNode>.pathTo(folder: Int): List<ScriptItemNode> {
    val byId = associateBy { it.id }
    val path = ArrayList<ScriptItemNode>()
    var at = byId[folder]
    // A parent's id names a listed folder, but a loop would never end, so each is visited once
    while (at != null && at !in path) {
        path.add(at)
        at = byId[at.parent]
    }
    return path.asReversed()
}

/**
 * Whether the library goes into this item on a tap, and opens its page from there: a folder, or an item with
 * [children] in it, as a trigger that others chain from and a timer with offset timers.
 */
fun ScriptItemNode.holdsItems(children: Int): Boolean = folder || children > 0

/** What an item's row says under its name and summary. */
sealed interface RowStatus {
    /** Why it cannot run, in English as Mudlet gives it. */
    data class NotRunning(val error: String) : RowStatus

    data class Holds(val items: Int) : RowStatus

    data object Off : RowStatus

    /** Switched on, but in a folder that is off, or new and never applied. */
    data object Idle : RowStatus

    data class FromPackage(val name: String) : RowStatus
}

/** The one thing most worth saying of this item, which has [children] items directly in it; null for one that just runs. */
fun ScriptItemNode.rowStatus(children: Int): RowStatus? = when {
    error.isNotEmpty() -> RowStatus.NotRunning(error)
    folder -> RowStatus.Holds(children)
    !enabled -> RowStatus.Off
    !active -> RowStatus.Idle
    children > 0 -> RowStatus.Holds(children)
    packageName.isNotEmpty() -> RowStatus.FromPackage(packageName)
    else -> null
}

/** What the library offers to add where it is. */
enum class Adds {
    ITEM_AND_FOLDER,

    /** At the buttons' top level and in a package's folder, where a folder is a toolbar and a button outside one is never drawn. */
    TOOLBAR,

    /** Inside an item that is not a folder: Mudlet's add takes only a folder to add to. */
    NOTHING,
}

/** What can be added to [parent], null for the top level, among the items of [kind]. */
fun adds(kind: ScriptItemKind, parent: ScriptItemNode?): Adds = when {
    parent != null && !parent.folder -> Adds.NOTHING
    kind == ScriptItemKind.BUTTON && (parent == null || parent.packageFolder) -> Adds.TOOLBAR
    else -> Adds.ITEM_AND_FOLDER
}

/** The folder a package or module's items came in, at the top level: the items in it have its package too. */
private val ScriptItemNode.packageFolder: Boolean get() = folder && parent == 0 && packageName.isNotEmpty()

/**
 * Whether [item], one of these, is the folder a package or module's items came in, wherever it was moved since: the
 * items in it have its package too, but the folder it was moved into does not.
 */
fun List<ScriptItemNode>.isPackageFolder(item: ScriptItemNode): Boolean = item.packageFolder ||
    (item.folder && item.packageName.isNotEmpty() && firstOrNull { it.id == item.parent }.let { it != null && it.packageName != item.packageName })

/**
 * The folders [item] can be moved into among these, [kind]'s items as listed, in their order: null first for the top
 * level. Not the folder it is in, nor itself or a folder inside it, as Mudlet refuses those; where [adds] takes only
 * toolbars, only a folder; and none for a module's own folder, which Mudlet keeps where it is. Only folders take it,
 * though the desktop editor also drops a trigger on another to chain it.
 */
fun List<ScriptItemNode>.moveTargets(kind: ScriptItemKind, item: ScriptItemNode): List<ScriptItemNode?> {
    if (item.pinned) return emptyList()
    val inside = hashSetOf(item.id)
    // Depth first, so each folder comes before what is in it
    for (node in this) if (node.parent in inside) inside.add(node.id)
    return (listOf(null) + filter { it.folder }).filter { target ->
        val id = target?.id ?: 0
        id != item.parent && id !in inside && when (adds(kind, target)) {
            Adds.ITEM_AND_FOLDER -> true
            Adds.TOOLBAR -> item.folder
            Adds.NOTHING -> false
        }
    }
}

/** Why an item cannot be moved everywhere. */
enum class Stays {
    /** The folder a module's items came in: Mudlet refuses every move of it. */
    MODULE,

    /** In an item that is not a folder, as a trigger another chains from: the engine puts nothing in one, so it can only leave. */
    INSIDE_ITEM,
}

/** What keeps [item], one of these, from being moved everywhere; null for nothing. */
fun List<ScriptItemNode>.stays(item: ScriptItemNode): Stays? = when {
    item.pinned -> Stays.MODULE
    item.parent != 0 && firstOrNull { it.id == item.parent }?.folder != true -> Stays.INSIDE_ITEM
    else -> null
}

/**
 * Whether [item], one of these, is a module's folder or in one: Mudlet writes what changes there to the module's file
 * alone, and only for a module that is synced, so for any other it is gone when the profile is next opened.
 */
fun List<ScriptItemNode>.inModule(item: ScriptItemNode): Boolean = pathTo(item.id).firstOrNull()?.pinned == true

/**
 * The position moveScriptItem takes to put [item] before the item over it, or for not [up] after the one under it; null
 * where there is none, or it [stays]. These are all the engine lists, as it counts them, and [shown] those the player
 * sees, without the ones deleted with their Undo still offered, which are stepped over; so is a module's folder, as Mudlet
 * loads the modules after the profile's own items each time, whatever their order was. With [alike] a folder steps
 * over folders and an item over items, for a screen that lists the two apart.
 */
fun List<ScriptItemNode>.stepPosition(item: ScriptItemNode, up: Boolean, shown: List<ScriptItemNode>, alike: Boolean = false): Int? {
    if (stays(item) != null) return null
    val siblings = childrenOf(item.parent)
    val at = siblings.indexOfFirst { it.id == item.id }
    if (at < 0) return null
    val seen = shown.childrenOf(item.parent).filter { !it.pinned && (!alike || it.folder == item.folder) }.mapTo(HashSet()) { it.id }
    val over = if (up) (at - 1 downTo 0).firstOrNull { siblings[it].id in seen } else (at + 1..siblings.lastIndex).firstOrNull { siblings[it].id in seen }
    // The engine counts the position with the item taken out, so past the one now at [over] is at that index either way
    return over
}

/** The engine's search options, the desktop editor's: only text in the case typed, and only whole words. */
data class SearchOptions(val caseSensitive: Boolean = false, val wholeWord: Boolean = false)

/**
 * An item a search found, with the folders it is in, the outermost first, and the [places] the engine's search found
 * the text in it, in its order, but for its name, which its row shows.
 */
data class ScriptSearchResult(
    val kind: ScriptItemKind,
    val item: ScriptItemNode,
    val folders: List<ScriptItemNode>,
    val places: List<ScriptSearchMatch> = emptyList(),
)

/**
 * The items of every kind, in each kind's order, that the engine's search found [query] in, by [options], with where:
 * [found], once it answers that search; and with neither option, also those whose name or summary (its patterns, time,
 * key or command) has each word of [query], as the settings' search matches, which needs no engine and finds a timer
 * by its time and a key by its name.
 */
fun searchScripts(
    query: String,
    lists: Map<ScriptItemKind, List<ScriptItemNode>>,
    options: SearchOptions = SearchOptions(),
    found: EngineMessage.ScriptSearch? = null,
): List<ScriptSearchResult> {
    val answers = found?.takeIf { it.text == query && SearchOptions(it.caseSensitive, it.wholeWord) == options }
    val places = answers?.matches.orEmpty().groupBy { ScriptItemKey(it.kind, it.item) }
    return ScriptItemKind.entries.flatMap { kind ->
        val items = lists[kind].orEmpty()
        items.mapNotNull { item ->
            val at = places[ScriptItemKey(kind, item.id)]
            val named = options == SearchOptions() && searchMatches(query, listOf(item.name, item.summary))
            if (at == null && !named) null else ScriptSearchResult(kind, item, items.pathTo(item.parent), at.orEmpty().filter { it.field != ScriptSearchField.NAME })
        }
    }
}

/** [patterns] with the one at [from] moved to [to]; as it was if either is out of range. */
fun List<TriggerPattern>.moved(from: Int, to: Int): List<TriggerPattern> {
    if (from !in indices || to !in indices) return this
    return toMutableList().apply { add(to, removeAt(from)) }
}

/**
 * A colour pattern's text, as the profile keeps it (`ANSI_COLORS_F{1}_B{IGNORE}`, Mudlet's
 * `TTrigger::createColorPatternText()`): each side an ANSI colour number, [DEFAULT_COLOR] for the game's default, or
 * [ANY_COLOR] to match any.
 */
data class ColorPattern(val foreground: Int, val background: Int) {
    /** Both sides match any colour, which Mudlet will not run: it wants one to match. */
    val matchesNothing: Boolean get() = foreground == ANY_COLOR && background == ANY_COLOR

    /** The text the profile keeps, as Mudlet's `TTrigger::createColorPatternText()` makes it: empty when [matchesNothing]. */
    val text: String get() = if (matchesNothing) "" else "ANSI_COLORS_F{${side(foreground)}}_B{${side(background)}}"

    private fun side(color: Int) = when (color) {
        ANY_COLOR -> "IGNORE"
        DEFAULT_COLOR -> "DEFAULT"
        else -> color.toString()
    }

    companion object {
        const val ANY_COLOR = -1
        const val DEFAULT_COLOR = -2

        /** The highest ANSI colour number a side can name. */
        const val MAX_ANSI = 255

        // Each } escaped: Android's ICU regex, unlike the JVM's, refuses a bare one (API 28 throws as the class loads)
        private val TEXT = Regex("^ANSI_COLORS_F\\{(\\d+|DEFAULT|IGNORE)\\}_B\\{(\\d+|DEFAULT|IGNORE)\\}$")

        /** As Mudlet's `TTrigger::decodeColorPatternText()`: text it does not read matches any colour on either side. */
        fun parse(text: String): ColorPattern {
            val match = TEXT.matchEntire(text) ?: return ColorPattern(ANY_COLOR, ANY_COLOR)
            fun side(value: String) = when (value) {
                "DEFAULT" -> DEFAULT_COLOR
                "IGNORE" -> ANY_COLOR
                else -> value.toIntOrNull() ?: ANY_COLOR
            }
            return ColorPattern(side(match.groupValues[1]), side(match.groupValues[2]))
        }
    }
}

/** Whether this, a draft, differs from [saved] in anything the detail page edits. */
fun ScriptItem.changedFrom(saved: ScriptItem?): Boolean = saved == null || node.name != saved.node.name || script != saved.script || details != saved.details

/**
 * A trigger's [ScriptItemDetails.Trigger.lineDelta] as the desktop editor's Match control sets it: -1 for Any, the
 * lines for All. A trigger of one pattern is saved as Any whatever this says, as on the desktop.
 */
fun ScriptItemDetails.Trigger.withMatchAll(all: Boolean, lines: Int = lineDelta.coerceAtLeast(0)): ScriptItemDetails.Trigger = copy(lineDelta = if (all) lines.coerceIn(0, MAX_MATCH_LINES) else -1)

/** The most lines a trigger's patterns may be spread over, as the desktop editor's Match control allows. */
const val MAX_MATCH_LINES = 99

/** The most lines a trigger keeps firing for, as the desktop editor's control allows; a spacer's lines are held to it too. */
const val MAX_FIRE_LINES = 999

/** A pattern of [type] with nothing in it yet, but a spacer's one line. */
fun newPattern(type: TriggerPatternType) = TriggerPattern(if (type == TriggerPatternType.SPACER) "1" else "", type)

/**
 * This pattern as [type]: its text kept, but a spacer's lines start at 1, a colour pattern keeps only text that already
 * names colours, and what a colour pattern names goes with it.
 */
fun TriggerPattern.withType(type: TriggerPatternType): TriggerPattern = when {
    type == this.type -> this
    type == TriggerPatternType.SPACER || this.type == TriggerPatternType.SPACER || this.type == TriggerPatternType.COLOR -> newPattern(type)
    type == TriggerPatternType.COLOR -> TriggerPattern(ColorPattern.parse(text).text, type)
    else -> copy(type = type)
}

/** A part of a timer's time, as the desktop editor's four fields split it: what one of it is in milliseconds, and its most. */
enum class TimePart(val millis: Int, val max: Int) {
    HOURS(3_600_000, 23),
    MINUTES(60_000, 59),
    SECONDS(1_000, 59),
    MILLISECONDS(1, 999),
}

/** This many milliseconds' [part]. */
fun Int.timePart(part: TimePart): Int = this / part.millis % (part.max + 1)

/** This many milliseconds with its [part] set to [value], held to the part's range. */
fun Int.withTimePart(part: TimePart, value: Int): Int = this + (value.coerceIn(0, part.max) - timePart(part)) * part.millis

/** The most columns a toolbar's field takes, as the desktop editor's does. */
const val MAX_BAR_COLUMNS = 99

/** What an item of the buttons is, as the desktop editor tells them apart, each with fields of its own. */
enum class ButtonPart {
    /** The folder a package or module's buttons came in, which Mudlet keeps as the package made it. */
    PACKAGE,

    /** A folder at the top level or in a package's folder: it has a place, a direction and columns. */
    TOOLBAR,

    /** A folder in a toolbar, which opens as a menu of what is in it. */
    MENU,

    BUTTON,
}

/** What [node] is among these, the buttons as listed. Until its folder is listed, a folder inside another is taken for a menu. */
fun List<ScriptItemNode>.buttonPart(node: ScriptItemNode): ButtonPart = when {
    !node.folder -> ButtonPart.BUTTON
    isPackageFolder(node) -> ButtonPart.PACKAGE
    node.parent == 0 || firstOrNull { it.id == node.parent }?.packageFolder == true -> ButtonPart.TOOLBAR
    else -> ButtonPart.MENU
}

/** The keys a key binding is picked from on a phone, by their Qt::Key codes: those named, F1 to F12, digits, letters, then the number pad's signs. */
object QtKeys {
    const val ESCAPE = 0x01000000
    const val TAB = 0x01000001
    const val BACKSPACE = 0x01000003
    const val RETURN = 0x01000004
    const val ENTER = 0x01000005
    const val INSERT = 0x01000006
    const val DELETE = 0x01000007
    const val PAUSE = 0x01000008
    const val HOME = 0x01000010
    const val END = 0x01000011
    const val LEFT = 0x01000012
    const val UP = 0x01000013
    const val RIGHT = 0x01000014
    const val DOWN = 0x01000015
    const val PAGE_UP = 0x01000016
    const val PAGE_DOWN = 0x01000017
    const val SPACE = 0x20
    const val F1 = 0x01000030
    private const val FUNCTION_KEYS = 12
    private val SIGNS = "+-*/.".map { it.code }

    /** The keys with a name of their own, which the screen gives in the player's language. */
    val NAMED = listOf(ESCAPE, TAB, BACKSPACE, RETURN, ENTER, INSERT, DELETE, PAUSE, HOME, END, LEFT, UP, RIGHT, DOWN, PAGE_UP, PAGE_DOWN, SPACE)

    val PICKABLE: List<Int> = NAMED + (F1 until F1 + FUNCTION_KEYS) + ('0'..'9').map { it.code } + ('A'..'Z').map { it.code } + SIGNS

    /** How a key with no name of its own is written: F1, a digit, a letter or a sign; null for a named key or one not here. */
    fun symbol(key: Int): String? = when (key) {
        in F1 until F1 + FUNCTION_KEYS -> "F${key - F1 + 1}"
        in '0'.code..'9'.code, in 'A'.code..'Z'.code, in SIGNS -> key.toChar().toString()
        else -> null
    }
}

/**
 * The key's name as the engine wrote it, in English, without the keys held: for a key the app has no name for, which
 * can only be the one the engine gave with [ScriptItemDetails.Key.keyName]. Empty when it gave none.
 */
val ScriptItemDetails.Key.engineKeyName: String get() = keyName.substringAfterLast(" + ")

/** The [KeyModifier]s whose bits [modifiers] has, in the order the desktop writes them. */
fun heldKeys(modifiers: Int): List<KeyModifier> = KeyModifier.entries.filter { modifiers and it.bit != 0 }

/** [modifiers] with [modifier] held or not. */
fun withHeld(modifiers: Int, modifier: KeyModifier, held: Boolean): Int = if (held) modifiers or modifier.bit else modifiers and modifier.bit.inv()
