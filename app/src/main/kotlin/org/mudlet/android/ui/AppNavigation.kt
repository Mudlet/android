package org.mudlet.android.ui

import android.net.Uri
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import org.mudlet.android.BuildConfig
import org.mudlet.android.R
import org.mudlet.android.data.Settings
import org.mudlet.android.protocol.Profile
import org.mudlet.android.protocol.ScrollbackBudget
import org.mudlet.android.ui.about.AboutScreen
import org.mudlet.android.ui.about.ChangelogScreen
import org.mudlet.android.ui.about.LicenceScreen
import org.mudlet.android.ui.errors.ErrorConsoleButton
import org.mudlet.android.ui.errors.ErrorConsoleScreen
import org.mudlet.android.ui.game.AnnouncementRegion
import org.mudlet.android.ui.game.Announcer
import org.mudlet.android.ui.game.GameScreen
import org.mudlet.android.ui.game.GameTourShown
import org.mudlet.android.ui.packages.PackagesScreen
import org.mudlet.android.ui.profiles.GameLinkPrompt
import org.mudlet.android.ui.profiles.ProfileEditor
import org.mudlet.android.ui.profiles.ProfileListScreen
import org.mudlet.android.ui.profiles.TelnetLink
import org.mudlet.android.ui.remote.RemotePlay
import org.mudlet.android.ui.remote.RemoteScreen
import org.mudlet.android.ui.report.ReportProblemScreen
import org.mudlet.android.ui.scripts.LUA_FUNCTIONS_ASSET
import org.mudlet.android.ui.scripts.LuaFunction
import org.mudlet.android.ui.scripts.ScriptItemKey
import org.mudlet.android.ui.scripts.TriggerFromLineScreen
import org.mudlet.android.ui.scripts.VariablesScreen
import org.mudlet.android.ui.scripts.designs.OnePage
import org.mudlet.android.ui.scripts.designs.ScriptItemPage
import org.mudlet.android.ui.scripts.designs.ScriptLibrary
import org.mudlet.android.ui.scripts.parseLuaFunctions
import org.mudlet.android.ui.selftest.SelfTestScreen
import org.mudlet.android.ui.settings.SettingsPage
import org.mudlet.android.ui.settings.SettingsPageScreen
import org.mudlet.android.ui.settings.SettingsScreen
import org.mudlet.android.ui.theme.MudletMotion

// A profile's name is never empty, so the editor of a new one is open beside the list as this
private const val NEW_PROFILE = ""

// How far a screen slides as it comes and goes, as a fraction of the width
private const val SLIDE_FRACTION = 8

private object Routes {
    const val PROFILES = "profiles"
    const val GAME = "game"
    const val SETTINGS = "settings?game={game}"
    const val SETTINGS_PAGE = "settingsPage/{page}"
    const val SELF_TEST = "selfTest"
    const val PROFILE = "profile?name={name}"
    const val PROFILE_FROM_LINK = "profileFromLink/{link}?name={name}"
    const val ABOUT = "about"
    const val LICENCE = "licence/{id}"
    const val REPORT = "report"
    const val CHANGELOG = "changelog"
    const val SCRIPTS = "scripts"
    const val VARIABLES = "variables"
    const val SCRIPT_ITEM = "scriptItem/{key}"
    const val TRIGGER_FROM_LINE = "triggerFromLine/{line}"
    const val PACKAGES = "packages"
    const val ERRORS = "errors"
    const val REMOTE = "remote"

    fun profile(name: String?) = if (name == null) "profile" else "profile?name=${Uri.encode(name)}"

    fun profileFromLink(link: TelnetLink, name: String) = "profileFromLink/${Uri.encode(link.encode())}?name=${Uri.encode(name)}"

    fun licence(id: String) = "licence/${Uri.encode(id)}"

    fun settings(game: String?) = if (game == null) "settings" else "settings?game=${Uri.encode(game)}"

    fun settingsPage(page: SettingsPage) = "settingsPage/${Uri.encode(page.encode())}"

    fun scriptItem(key: ScriptItemKey) = "scriptItem/${Uri.encode(key.encode())}"

    fun triggerFromLine(line: String) = "triggerFromLine/${Uri.encode(line)}"
}

/**
 * The app's screens: the profile list, where it starts, a profile's editor, the game screen, the front profile's script
 * library with a screen for each item and one for its Lua variables, the settings with a screen for each of their
 * pages, About with a licence screen for each component it lists, its changelog and its "Take a UI tour" going to the
 * game screen's tour (which waits while [tourHeld]), playing through Mudlet on a PC, and, in debug builds only, the self-test. On an expanded screen,
 * a profile's editor, a script item, a settings page and a component's licence open beside their list ([ListDetail]).
 * A release build has no route to the self-test, so R8 drops it.
 *
 * On every screen, TalkBack says what the Announcer has to say; the first time TalkBack is on, the app asks whether
 * to tell games a screen reader is in use.
 */
@Composable
fun AppNavigation(
    onKillUi: () -> Unit,
    gamesShown: Int = 0,
    reportsAsked: Int = 0,
    tourHeld: Boolean = false,
    gameLink: TelnetLink? = null,
    onGameLinkDone: () -> Unit = {},
) {
    val nav = rememberNavController()
    // Each time a notification's tap brings its game to the front; at 0, none has
    LaunchedEffect(gamesShown) {
        if (gamesShown > 0) {
            nav.navigate(Routes.GAME) {
                popUpTo(Routes.PROFILES)
                launchSingleTop = true
            }
        }
    }
    // A pairing link shared with the app, which the screen of Mudlet on the PC asks the player about
    val offered = RemotePlay.offered
    LaunchedEffect(offered) {
        if (offered != null) nav.navigate(Routes.REMOTE) { launchSingleTop = true }
    }
    // Each time the player chooses to report a crash of the engine's; at 0, none has
    LaunchedEffect(reportsAsked) {
        if (reportsAsked > 0) nav.navigate(Routes.REPORT) { launchSingleTop = true }
    }
    Box(Modifier.fillMaxSize()) {
        // Material's shared axis: forward slides in from the end, Back (and its predictive gesture) the other way
        val end = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
        NavHost(
            nav,
            startDestination = Routes.PROFILES,
            enterTransition = { slideInFrom(end) },
            exitTransition = { slideOutTo(-end) },
            popEnterTransition = { slideInFrom(-end) },
            popExitTransition = { slideOutTo(end) },
        ) {
            composable(Routes.PROFILES) { entry ->
                // The profile whose editor is open beside the list: its name, or NEW_PROFILE
                var editing by rememberSaveable { mutableStateOf<String?>(null) }
                ListDetail(
                    editing,
                    onCloseDetail = { editing = null },
                    onNarrowed = {
                        editing = null
                        nav.navigate(Routes.profile(it.ifEmpty { null })) { launchSingleTop = true }
                    },
                    list = { twoPane ->
                        ProfileListScreen(
                            onOpenGame = entry.whileShown { nav.navigate(Routes.GAME) { launchSingleTop = true } },
                            onEditProfile = { name ->
                                if (twoPane) editing = name ?: NEW_PROFILE else nav.navigate(Routes.profile(name)) { launchSingleTop = true }
                            },
                            onOpenSelfTest = if (BuildConfig.DEBUG) ({ nav.navigate(Routes.SELF_TEST) { launchSingleTop = true } }) else null,
                            onOpenSettings = { nav.navigate(Routes.settings(null)) { launchSingleTop = true } },
                            onOpenAbout = { nav.navigate(Routes.ABOUT) { launchSingleTop = true } },
                            onOpenRemote = { nav.navigate(Routes.REMOTE) { launchSingleTop = true } },
                            selected = editing,
                        )
                    },
                    detailContent = { key ->
                        // The engine's answer can come once another profile's editor has taken this one's place
                        ProfileEditor(
                            key.ifEmpty { null },
                            onClose = { if (editing == key) editing = null },
                            onOpenGame = entry.whileShown {
                                editing = null
                                nav.navigate(Routes.GAME) { launchSingleTop = true }
                            },
                        )
                    },
                    empty = { DetailPlaceholder(stringResource(R.string.profiles_pick)) },
                )
            }
            composable(Routes.ABOUT) {
                var open by rememberSaveable { mutableStateOf<String?>(null) }
                val context = LocalContext.current
                ListDetail(
                    open,
                    onCloseDetail = { open = null },
                    onNarrowed = {
                        open = null
                        nav.navigate(Routes.licence(it)) { launchSingleTop = true }
                    },
                    list = { twoPane ->
                        AboutScreen(
                            onBack = { nav.navigateUp() },
                            onOpenComponent = { if (twoPane) open = it else nav.navigate(Routes.licence(it)) { launchSingleTop = true } },
                            selected = open,
                            onReportProblem = { nav.navigate(Routes.REPORT) { launchSingleTop = true } },
                            onTakeTour = {
                                GameTourShown.set(context, false)
                                // With the game screen under it (opened from its menu), back to that one rather than a second
                                if (!nav.popBackStack(Routes.GAME, inclusive = false)) nav.navigate(Routes.GAME) { launchSingleTop = true }
                            },
                            onShowChangelog = { nav.navigate(Routes.CHANGELOG) { launchSingleTop = true } },
                        )
                    },
                    detailContent = { LicenceScreen(it, onBack = { open = null }) },
                    empty = { DetailPlaceholder(stringResource(R.string.about_pick)) },
                )
            }
            composable(Routes.REPORT) { ReportProblemScreen(onBack = { nav.navigateUp() }) }
            composable(Routes.REMOTE) {
                RemoteScreen(
                    onBack = {
                        // Back from a shared link's question leaves the pairing as it was
                        RemotePlay.offered = null
                        nav.navigateUp()
                    },
                )
            }
            composable(Routes.CHANGELOG) { ChangelogScreen(onBack = { nav.navigateUp() }) }
            composable(Routes.LICENCE, listOf(navArgument("id") { type = NavType.StringType })) { entry ->
                LicenceScreen(componentId = entry.arguments?.getString("id").orEmpty(), onBack = { nav.navigateUp() })
            }
            val name = navArgument("name") {
                type = NavType.StringType
                nullable = true
            }
            composable(Routes.PROFILE, listOf(name)) { entry ->
                ProfileEditor(
                    entry.arguments?.getString("name"),
                    onClose = entry.whileShown { nav.navigateUp() },
                    onOpenGame = entry.whileShown {
                        nav.navigate(Routes.GAME) {
                            popUpTo(Routes.PROFILES)
                            launchSingleTop = true
                        }
                    },
                )
            }
            composable(Routes.PROFILE_FROM_LINK, listOf(navArgument("link") { type = NavType.StringType }, name)) { entry ->
                val link = entry.arguments?.getString("link")?.let(TelnetLink::parse)
                val back = entry.whileShown { nav.navigateUp() }
                if (link != null) {
                    val suggested = entry.arguments?.getString("name").orEmpty()
                    ProfileEditor(null, onClose = back, fromLink = Profile(suggested, link.host, link.port, link.tls, link.login, autoReconnect = false))
                } else {
                    LaunchedEffect(Unit) { back() }
                }
            }
            composable(Routes.GAME) {
                GameScreen(
                    onBack = { nav.navigateUp() },
                    onOpenSettings = { nav.navigate(Routes.settings(EngineClient.front.name.ifEmpty { null })) { launchSingleTop = true } },
                    onOpenScripts = { nav.navigate(Routes.SCRIPTS) { launchSingleTop = true } },
                    onMakeTrigger = { nav.navigate(Routes.triggerFromLine(it)) { launchSingleTop = true } },
                    onOpenPackages = { nav.navigate(Routes.PACKAGES) { launchSingleTop = true } },
                    onOpenAbout = { nav.navigate(Routes.ABOUT) { launchSingleTop = true } },
                    tourHeld = tourHeld,
                )
            }
            composable(Routes.PACKAGES) { entry ->
                val front = EngineClient.front
                PackagesScreen(front.packages, front.repository, front.windows, front.name, onBack = entry.whileShown { nav.navigateUp() })
            }
            composable(Routes.SCRIPTS) { entry ->
                val front = EngineClient.front
                val activity = LocalActivity.current
                // A delete whose Undo is still offered is done as the library goes, but not for a rotation, which brings it back
                DisposableEffect(front) { onDispose { if (activity?.isChangingConfigurations != true) front.scripts.commitDeletes() } }
                // The item open beside the library, or unfolded in One page, encoded: the same one stays open across a change of design
                var open by rememberSaveable { mutableStateOf<String?>(null) }
                val toGame = entry.whileShown { nav.popBackStack(Routes.GAME, inclusive = false) }
                val design = Settings.scriptEditorDesign.value
                val toVariables = { nav.navigate(Routes.VARIABLES) { launchSingleTop = true } }
                val toErrors: @Composable RowScope.() -> Unit = { ErrorConsoleButton(front.errors) { nav.navigate(Routes.ERRORS) { launchSingleTop = true } } }
                if (design == Settings.ScriptEditorDesign.ONE_PAGE) {
                    OnePage(
                        front.scripts,
                        front.name,
                        rememberLuaFunctions(),
                        onBack = { nav.navigateUp() },
                        console = { front.lines },
                        colors = ConsoleColors.of(front.status["consoleColors"]),
                        onVariables = toVariables,
                        changingConfigurations = { activity?.isChangingConfigurations == true },
                        start = open?.let(ScriptItemKey::decode),
                        onUnfold = { open = it?.encode() },
                        actions = toErrors,
                    )
                } else {
                    ListDetail(
                        open,
                        onCloseDetail = { open = null },
                        onNarrowed = {
                            open = null
                            ScriptItemKey.decode(it)?.let { key -> nav.navigate(Routes.scriptItem(key)) { launchSingleTop = true } }
                        },
                        list = { twoPane ->
                            ScriptLibrary(
                                design,
                                front.scripts,
                                front.name,
                                onBack = { nav.navigateUp() },
                                onOpen = { if (twoPane) open = it.encode() else nav.navigate(Routes.scriptItem(it)) { launchSingleTop = true } },
                                selected = open?.let(ScriptItemKey::decode),
                                console = { front.lines },
                                colors = ConsoleColors.of(front.status["consoleColors"]),
                                onVariables = toVariables,
                                actions = toErrors,
                            )
                        },
                        detailContent = { key ->
                            ScriptItemKey.decode(key)?.let {
                                ScriptItemPage(design, front.scripts, it, rememberLuaFunctions(), onBack = { if (open == key) open = null }, onGame = toGame)
                            }
                        },
                        empty = { DetailPlaceholder(stringResource(R.string.scripts_pick)) },
                    )
                }
            }
            composable(Routes.ERRORS) { entry ->
                ErrorConsoleScreen(
                    EngineClient.front.errors,
                    EngineClient.front.name,
                    onBack = entry.whileShown { nav.navigateUp() },
                    onOpen = { key -> nav.navigate(Routes.scriptItem(key)) { launchSingleTop = true } },
                )
            }
            composable(Routes.VARIABLES) { entry ->
                val front = EngineClient.front
                VariablesScreen(front.variables, front.name, onBack = entry.whileShown { nav.navigateUp() })
            }
            composable(Routes.SCRIPT_ITEM, listOf(navArgument("key") { type = NavType.StringType })) { entry ->
                val key = entry.arguments?.getString("key")?.let(ScriptItemKey::decode)
                val back = entry.whileShown { nav.navigateUp() }
                val design = Settings.scriptEditorDesign.value
                if (key != null && design == Settings.ScriptEditorDesign.ONE_PAGE) {
                    val front = EngineClient.front
                    val activity = LocalActivity.current
                    OnePage(
                        front.scripts,
                        front.name,
                        rememberLuaFunctions(),
                        onBack = back,
                        console = { front.lines },
                        colors = ConsoleColors.of(front.status["consoleColors"]),
                        onVariables = { nav.navigate(Routes.VARIABLES) { launchSingleTop = true } },
                        changingConfigurations = { activity?.isChangingConfigurations == true },
                        start = key,
                    )
                } else if (key != null) {
                    ScriptItemPage(
                        design,
                        EngineClient.front.scripts,
                        key,
                        rememberLuaFunctions(),
                        onBack = back,
                        onGame = entry.whileShown { nav.popBackStack(Routes.GAME, inclusive = false) },
                    )
                } else {
                    LaunchedEffect(Unit) { back() }
                }
            }
            composable(Routes.TRIGGER_FROM_LINE, listOf(navArgument("line") { type = NavType.StringType })) { entry ->
                val front = EngineClient.front
                TriggerFromLineScreen(
                    front.scripts,
                    entry.arguments?.getString("line").orEmpty(),
                    // The draft's pattern is tried on each in composition as it changes: as many as the screen always kept
                    recent = { front.lines.takeLast(ScrollbackBudget.LEAST).filterNot { it.marker }.map { it.text } },
                    onBack = entry.whileShown { nav.navigateUp() },
                    // The trigger's page takes the builder's place: Back from it is the game
                    onMade = { key -> entry.whileShown { nav.navigate(Routes.scriptItem(key)) { popUpTo(Routes.TRIGGER_FROM_LINE) { inclusive = true } } }() },
                )
            }
            val game = navArgument("game") {
                type = NavType.StringType
                nullable = true
            }
            composable(Routes.SETTINGS, listOf(game)) { entry ->
                // The page open beside the hub, encoded
                var open by rememberSaveable { mutableStateOf<String?>(null) }
                ListDetail(
                    open,
                    onCloseDetail = { open = null },
                    onNarrowed = {
                        open = null
                        SettingsPage.decode(it)?.let { page -> nav.navigate(Routes.settingsPage(page)) { launchSingleTop = true } }
                    },
                    list = { twoPane ->
                        SettingsScreen(
                            game = entry.arguments?.getString("game"),
                            onBack = { nav.navigateUp() },
                            onOpen = { if (twoPane) open = it.encode() else nav.navigate(Routes.settingsPage(it)) { launchSingleTop = true } },
                            selected = open?.let(SettingsPage::decode),
                        )
                    },
                    detailContent = { key ->
                        SettingsPage.decode(key)?.let { SettingsPageScreen(it, onBack = { if (open == key) open = null }) }
                    },
                    empty = { DetailPlaceholder(stringResource(R.string.settings_pick)) },
                )
            }
            composable(Routes.SETTINGS_PAGE, listOf(navArgument("page") { type = NavType.StringType })) { entry ->
                val page = entry.arguments?.getString("page")?.let(SettingsPage::decode)
                val back = entry.whileShown { nav.navigateUp() }
                if (page != null) SettingsPageScreen(page, onBack = back) else LaunchedEffect(Unit) { back() }
            }
            if (BuildConfig.DEBUG) {
                composable(Routes.SELF_TEST) { SelfTestScreen(onBack = { nav.navigateUp() }, onKillUi = onKillUi) }
            }
        }
        if (gameLink != null) {
            GameLinkPrompt(
                gameLink,
                onDone = onGameLinkDone,
                onOpenGame = {
                    nav.navigate(Routes.GAME) {
                        popUpTo(Routes.PROFILES)
                        launchSingleTop = true
                    }
                },
                onNewProfile = { link, suggested -> nav.navigate(Routes.profileFromLink(link, suggested)) { popUpTo(Routes.PROFILES) } },
            )
        }
        // At the foot, so it comes last for TalkBack and is out of the way of a finger exploring the screen
        AnnouncementRegion(Modifier.align(Alignment.BottomStart))
    }
    if (Announcer.touchExploration && !Settings.screenReaderOffered.value) OfferScreenReaderSetting()
}

// [side] is 1 for the right, -1 for the left
private fun slideInFrom(side: Int) = slideInHorizontally(MudletMotion.slide) { side * it / SLIDE_FRACTION } + fadeIn(MudletMotion.effects())

private fun slideOutTo(side: Int) = slideOutHorizontally(MudletMotion.slide) { side * it / SLIDE_FRACTION } + fadeOut(MudletMotion.effects())

/** Mudlet's functions, for the Lua field to offer: none when their list cannot be read. */
@Composable
private fun rememberLuaFunctions(): List<LuaFunction> {
    val assets = LocalContext.current.assets
    return remember { runCatching { assets.open(LUA_FUNCTIONS_ASSET).bufferedReader().use { it.readText() } }.map(::parseLuaFunctions).getOrDefault(emptyList()) }
}

/** Asks once whether games are to be told a screen reader is in use; the answer is the setting, which can change later. */
@Composable
private fun OfferScreenReaderSetting() {
    fun answer(yes: Boolean) {
        EngineClient.setForEveryGame(Settings.advertiseScreenReader, yes)
        Settings.screenReaderOffered.set(true)
    }
    AlertDialog(
        onDismissRequest = { Settings.screenReaderOffered.set(true) },
        confirmButton = { TextButton({ answer(true) }) { Text(stringResource(R.string.screen_reader_offer_yes)) } },
        dismissButton = { TextButton({ answer(false) }) { Text(stringResource(R.string.screen_reader_offer_no)) } },
        title = { Text(stringResource(R.string.screen_reader_offer_title)) },
        text = { Text(stringResource(R.string.screen_reader_offer_text)) },
    )
}

// The engine's answer can come once the user has left the screen that asked, and must not move them on from elsewhere
private fun NavBackStackEntry.whileShown(action: () -> Unit): () -> Unit = {
    if (lifecycle.currentState == Lifecycle.State.RESUMED) action()
}
