package app.renzoshiori.client

import top.levitatemedia.renzo.hub.core.tour.tourKeys
import app.renzoshiori.client.ShioriRuntime
import app.renzoshiori.client.data.demo.DemoMode
import app.renzoshiori.client.ui.onboarding.TourState
import app.renzoshiori.client.ui.onboarding.WalkthroughOverlay
import app.renzoshiori.client.ui.onboarding.beginTour
import app.renzoshiori.client.data.network.encodeFilename
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import app.renzoshiori.client.ui.tv.LocalIsTv
import app.renzoshiori.client.ui.tv.TvUseAComputerScreen
import app.renzoshiori.client.ui.tv.rememberIsTvDevice
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.navigation.NavType
import androidx.savedstate.read
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.renzoshiori.client.ui.auth.AuthStep
import app.renzoshiori.client.ui.auth.AuthViewModel
import app.renzoshiori.client.ui.auth.ConnectScreen
import app.renzoshiori.client.ui.auth.LoginScreen
import app.renzoshiori.client.ui.home.AccountAction
import app.renzoshiori.client.ui.home.AccountDialog
import app.renzoshiori.client.ui.home.AccountDialogHost
import app.renzoshiori.client.ui.home.HomeShell
import app.renzoshiori.client.ui.home.Section
import app.renzoshiori.client.ui.home.ShioriCommandBar
import app.renzoshiori.client.ui.importwizard.ImportWizardScreen
import app.renzoshiori.client.ui.reader.ReaderScreen
import app.renzoshiori.client.ui.settings.AppearanceScreen
import app.renzoshiori.client.ui.settings.DEFAULT_CUSTOM_ACCENT
import app.renzoshiori.client.ui.settings.hslStrToColor
import app.renzoshiori.client.ui.settings.prefString
import app.renzoshiori.client.ui.settings.presetById
import app.renzoshiori.client.ui.theme.RenzoColors
import app.renzoshiori.client.ui.settings.ServerSettingsScreen
import app.renzoshiori.client.ui.settings.TrackersScreen
import app.renzoshiori.client.ui.settings.UsersScreen
import app.renzoshiori.client.ui.series.OfflineSeriesScreen
import app.renzoshiori.client.ui.series.SeriesDetailScreen
import app.renzoshiori.client.ui.settings.AccountScreen
import app.renzoshiori.client.ui.theme.RenzoTheme

/**
 * Native Compose rewrite — replaces the old WebView shell entirely (no more
 * window.__RenzoAndroid JS bridge; this app talks to RenzoBackend's REST API
 * directly). Auth gate (Connect → Login) wraps a NavHost with the signed-in
 * graph: Library → Series/OfflineSeries → Reader, plus Account.
 */
/**
 * The Shiori half's entry point into the Hub.
 *
 * The MainActivity that used to wrap this is gone — the Hub hosts both halves
 * in one activity so switching is a navigation event rather than a task-stack
 * change. Everything below is byte-for-byte the old `setContent` body; only its
 * container changed.
 *
 * @param onSwitchApp invoked by the account menu's "Switch to Renzo". Both
 *   hosts (HubActivity on phone and TV, the desktop window) always pass it;
 *   null only hides the menu entry.
 */
@Composable
fun ShioriRoot(onSwitchApp: (() -> Unit)? = null, onBackToPicker: (() -> Unit)? = null) {
    val crashFile = androidx.compose.runtime.remember {
        top.levitatemedia.renzo.hub.core.hubCrashFile()
    }

    val authViewModel: AuthViewModel = viewModel(factory = AuthViewModel.factory())

    // Provided once, here, so every screen below can branch on device class
    // without re-detecting it. There is deliberately no separate TV screen tree
    // — see ui/tv/TvFocus.kt.
    CompositionLocalProvider(LocalIsTv provides rememberIsTvDevice()) {
    RenzoTheme {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            var crashText by androidx.compose.runtime.remember {
                androidx.compose.runtime.mutableStateOf(
                    if (crashFile.exists()) runCatching { crashFile.readText() }.getOrNull() else null,
                )
            }
            if (crashText != null) {
                CrashReportScreen(
                    trace = crashText!!,
                    onDismiss = { crashFile.delete(); crashText = null },
                )
                return@Surface
            }
            val state by authViewModel.state.collectAsState()
            when (val step = state.step) {
                is AuthStep.Restoring -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                is AuthStep.Connect -> ConnectScreen(
                    loading = state.loading,
                    error = state.error,
                    onConnect = authViewModel::connect,
                    insecureOffer = state.insecureOffer,
                    onAcceptInsecure = authViewModel::acceptInsecure,
                    onDeclineInsecure = authViewModel::declineInsecure,
                    onBackToPicker = onBackToPicker,
                )
                is AuthStep.Login -> LoginScreen(
                    step = step,
                    loading = state.loading,
                    error = state.error,
                    onLogin = authViewModel::login,
                    onSelectUser = authViewModel::selectUser,
                    onBackToPicker = onBackToPicker,
                    onChangeServer = authViewModel::changeServer,
                )
                is AuthStep.SignedIn -> SignedInNavHost(
                    user = step.user,
                    onLogout = authViewModel::logout,
                    onSwitchServer = authViewModel::switchServer,
                    onSwitchApp = onSwitchApp,
                )
            }
        }
    }
    }
}

/**
 * Shown once after a crash: the saved stack trace, copyable, so crashes can
 * be reported from the device itself. Dismiss deletes the record and boots
 * the app normally.
 */
@Composable
private fun CrashReportScreen(trace: String, onDismiss: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("The app crashed last time", style = MaterialTheme.typography.titleMedium)
        Text(
            trace,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(vertical = 12.dp)
                .verticalScroll(rememberScrollState()),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { clipboard.setText(AnnotatedString(trace)) }) {
                Text("Copy")
            }
            Button(onClick = onDismiss) {
                Text("Continue")
            }
        }
    }
}

@Composable
private fun SignedInNavHost(
    user: app.renzoshiori.client.data.model.UserDto,
    onLogout: () -> Unit,
    onSwitchServer: () -> Unit,
    onSwitchApp: (() -> Unit)?,
) {
    // Hoisted section + search state: the persistent command bar (below) and
    // HomeShell must agree on them across route changes. Above the tour's
    // rebuild (key below), so the tour can hand the user back where they were.
    var section by androidx.compose.runtime.saveable.rememberSaveable {
        androidx.compose.runtime.mutableStateOf(Section.Library.name)
    }
    val tourScope = androidx.compose.runtime.rememberCoroutineScope()
    val finishTour: () -> Unit = {
        app.renzoshiori.client.ui.onboarding.endTour(user, tourScope)
        TourState.returnSection?.let { section = it }
    }
    // Web onboarding-walkthrough.tsx: auto-open ONCE per account, gated on the
    // `onboardedVersion` key in the user's server-side preferences blob
    // (endTour persists it, on finish or skip). TourState.dismissedFor covers
    // this session — [user] is the sign-in snapshot, so its prefs stay stale
    // until the next sign-in/restore re-reads /me. A tour already running (a
    // rotation, a trip to the anime half) simply carries on.
    androidx.compose.runtime.LaunchedEffect(user.id, user.preferences) {
        // A blank id is the offline placeholder (no prefs known) — never tour on it.
        if (!TourState.visible && TourState.dismissedFor != user.id && user.id.isNotBlank() &&
            !app.renzoshiori.client.ui.onboarding.hasSeenOnboarding(user)
        ) {
            beginTour(user, section)
        }
    }

    androidx.compose.foundation.layout.Box(
        modifier = androidx.compose.ui.Modifier
            .fillMaxSize()
            // The tour's keys are taken here, before the focused screen (the
            // reader) sees them.
            .tourKeys(),
    ) {
    // While the tour runs every screen shows placeholder data (DemoMode); a
    // switch either way rebuilds all of it, so no answer from before (cached
    // in a ViewModel or a remembered state) survives onto the other side.
    androidx.compose.runtime.key(DemoMode.epoch) {
    val nav = rememberNavController()

    // A tapped new-chapter notification (HubLinks): its series opens as soon
    // as this half is signed in and showing.
    val link by top.levitatemedia.renzo.hub.core.HubLinks.pending.collectAsState()
    androidx.compose.runtime.LaunchedEffect(link) {
        top.levitatemedia.renzo.hub.core.HubLinks.take(top.levitatemedia.renzo.hub.core.HubTarget.Shiori)
            ?.let { nav.navigate("series/${it.id}") { launchSingleTop = true } }
    }

    // Paint the app in the signed-in user's saved theme (preset + accent from
    // the shared preferences blob) before anything renders.
    androidx.compose.runtime.LaunchedEffect(user.preferences) {
        val preset = presetById(prefString(user.preferences, "preset"))
        val custom = prefString(user.preferences, "accent") == "custom"
        val accentHsl = if (custom) {
            prefString(user.preferences, "accentCustom") ?: DEFAULT_CUSTOM_ACCENT
        } else {
            preset.accent
        }
        RenzoColors.applyTheme(
            background = hslStrToColor(preset.bg),
            card = hslStrToColor(preset.card),
            primary = hslStrToColor(accentHsl),
        )
    }

    var dialog by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf<AccountDialog?>(null)
    }
    // Scoped to this signed-in session, not the Activity: it outlived sign-out
    // and the switch to the anime half, polling every 15 seconds and showing
    // the next account the last one's library (review finding 62).
    val vmOwner = androidx.compose.runtime.remember(user.id) {
        object : androidx.lifecycle.ViewModelStoreOwner {
            override val viewModelStore = androidx.lifecycle.ViewModelStore()
        }
    }
    androidx.compose.runtime.DisposableEffect(vmOwner) { onDispose { vmOwner.viewModelStore.clear() } }
    val libraryVm: app.renzoshiori.client.ui.library.LibraryViewModel =
        androidx.lifecycle.viewmodel.compose.viewModel(
            viewModelStoreOwner = vmOwner,
            key = user.id,
            factory = app.renzoshiori.client.ui.library.LibraryViewModel.factory(),
        )

    // One handler for the account menu wherever it's opened from (the home
    // shell's narrow panel or the persistent bar's dropdown on any route).
    val handleAccountAction: (AccountAction) -> Unit = { action ->
        when (action) {
            AccountAction.Account -> nav.navigate("account") { launchSingleTop = true }
            AccountAction.Appearance -> nav.navigate("appearance") { launchSingleTop = true }
            AccountAction.Users -> nav.navigate("users") { launchSingleTop = true }
            AccountAction.ServerSettings -> nav.navigate("server-settings") { launchSingleTop = true }
            AccountAction.Trackers -> nav.navigate("trackers") { launchSingleTop = true }
            AccountAction.Tour -> beginTour(user, section)
            is AccountAction.ImportSeries -> nav.navigate("import-wizard/${action.titleOnly}") { launchSingleTop = true }
            AccountAction.EditProfile -> dialog = AccountDialog.EditProfile
            AccountAction.ChangePassword -> dialog = AccountDialog.ChangePassword
            AccountAction.ImportBackup -> dialog = AccountDialog.ImportBackup
            AccountAction.SignOut -> onLogout()
            AccountAction.SwitchServer -> onSwitchServer()
            AccountAction.SwitchApp -> onSwitchApp?.invoke()
        }
    }

    val isTv = LocalIsTv.current
    // TV counts as wide (user direction 2026-08-17): the set gets the SAME
    // desktop chrome — top command bar with section pills — not a left rail.
    // (A 1080p set reports ~960dp, so the isTv term matters, not just width.)
    val wide = isTv || app.renzoshiori.client.ui.util.screenWidthDp() >= 1024.dp
    val backStackEntry by nav.currentBackStackEntryAsState()
    val route = backStackEntry?.destination?.route
    // The web keeps its CommandBar on every route EXCEPT the reader, which is
    // deliberately chromeless full-screen.
    val chromeless = route == null ||
        route.startsWith("reader/") ||
        route.startsWith("preview/")
    // No library poll while reading.
    libraryVm.pollPaused = route?.startsWith("reader/") == true

    // Live downloads for the command bar's panel. Held here, above the routes,
    // so the connection survives a trip into the chromeless reader.
    val liveDownloads = app.renzoshiori.client.ui.components.rememberLiveDownloads()

    // Offline reading sync + the reconnect clean-up prompt (web OfflineWatcher).
    app.renzoshiori.client.ui.downloads.OfflineWatcher()

    androidx.compose.foundation.layout.Column(
        // The wide bar sits at the very top, so on a tablet it must clear the
        // status bar itself (the narrow shell pads its own bar).
        modifier = androidx.compose.ui.Modifier.fillMaxSize().then(
            if (wide && !chromeless) androidx.compose.ui.Modifier.statusBarsPadding() else androidx.compose.ui.Modifier,
        ),
    ) {
        if (wide && !chromeless) {
            ShioriCommandBar(
                user = user,
                // Web pill highlighting: home shows its section; a series page
                // keeps Library lit (its pathname starts with /library);
                // settings-type routes light nothing.
                activeSection = when {
                    route == "home" -> Section.valueOf(section)
                    route.startsWith("series/") || route.startsWith("offline-series/") -> Section.Library
                    else -> null
                },
                onSelectSection = { s ->
                    section = s.name
                    if (route != "home") nav.popBackStack("home", inclusive = false)
                },
                libraryVm = libraryVm,
                onAccountAction = handleAccountAction,
                showSearch = route == "home",
                liveDownloads = liveDownloads?.value?.values,
                onOpenSeries = { id -> nav.navigate("series/$id") { launchSingleTop = true } },
            )
        }
        androidx.compose.foundation.layout.Box(
            modifier = androidx.compose.ui.Modifier.weight(1f),
        ) {
    NavHost(navController = nav, startDestination = "home") {
        composable("home") {
            HomeShell(
                user = user,
                onOpenSeries = { id -> nav.navigate("series/$id") { launchSingleTop = true } },
                onOpenOfflineSeries = { id -> nav.navigate("offline-series/$id") { launchSingleTop = true } },
                section = section,
                onSectionChange = { section = it },
                libraryVm = libraryVm,
                // Browse "Read": preview live from the source, nothing stored.
                // The args ride the route; mihonIds and titles can contain
                // anything (slashes, %, spaces), and nav does its own URI
                // decoding — base64url (the encodeFilename trick) is the one
                // encoding that survives both untouched.
                onPreviewRead = { mihonId, title ->
                    nav.navigate(
                        "preview/${encodeFilename(mihonId)}/${encodeFilename(title.ifBlank { "Preview" })}",
                    ) { launchSingleTop = true }
                },
                onAccountAction = handleAccountAction,
            )
        }
        composable("appearance") { e ->
            ConfigRoute("Appearance", "/appearance") { AppearanceScreen(onBack = { nav.backFrom(e) }) }
        }
        composable("users") { e ->
            ConfigRoute("Users", "/settings") { UsersScreen(onBack = { nav.backFrom(e) }) }
        }
        composable("server-settings") { e ->
            ConfigRoute("Settings & sources", "/settings") {
                ServerSettingsScreen(onBack = { nav.backFrom(e) })
            }
        }
        composable("trackers") { e ->
            ConfigRoute("Trackers", "/settings") { TrackersScreen(onBack = { nav.backFrom(e) }) }
        }
        composable(
            "import-wizard/{titleOnly}",
            arguments = listOf(navArgument("titleOnly") { type = NavType.BoolType }),
        ) { entry ->
            ConfigRoute("Import series", "/library") {
                ImportWizardScreen(
                    titleOnly = entry.arguments!!.read { getBoolean("titleOnly") },
                    onClose = { nav.backFrom(entry) },
                )
            }
        }
        composable(
            "series/{seriesId}",
            arguments = listOf(navArgument("seriesId") { type = NavType.StringType }),
        ) { entry ->
            val seriesId = entry.arguments!!.read { getString("seriesId") }
            SeriesDetailScreen(
                seriesId = seriesId,
                onBack = { nav.backFrom(entry) },
                onReadChapter = { sid, ch -> nav.navigate("reader/$sid/$ch") { launchSingleTop = true } },
            )
        }
        composable(
            "offline-series/{seriesId}",
            arguments = listOf(navArgument("seriesId") { type = NavType.StringType }),
        ) { entry ->
            val seriesId = entry.arguments!!.read { getString("seriesId") }
            OfflineSeriesScreen(
                seriesId = seriesId,
                onBack = { nav.backFrom(entry) },
                onReadChapter = { sid, ch -> nav.navigate("reader/$sid/$ch") { launchSingleTop = true } },
            )
        }
        composable(
            "preview/{mihonId}/{title}",
            arguments = listOf(
                navArgument("mihonId") { type = NavType.StringType },
                navArgument("title") { type = NavType.StringType },
            ),
        ) { entry ->
            val decode = { s: String ->
                String(java.util.Base64.getUrlDecoder().decode(s), Charsets.UTF_8)
            }
            val mihonId = decode(entry.arguments!!.read { getString("mihonId") })
            val title = decode(entry.arguments!!.read { getString("title") })
            ReaderScreen(
                seriesId = "",
                // -1 = "the first chapter" — the browse dialog can't know the
                // source's chapter list; the reader resolves it after fetching.
                chapterNumber = -1.0,
                previewMihonId = mihonId,
                previewTitle = title,
                onExit = { nav.backFrom(entry) },
            )
        }
        composable(
            "reader/{seriesId}/{chapter}",
            arguments = listOf(
                navArgument("seriesId") { type = NavType.StringType },
                navArgument("chapter") { type = NavType.StringType },
            ),
        ) { entry ->
            val seriesId = entry.arguments!!.read { getString("seriesId") }
            // Chapter numbers are decimals server-side (Chapter.Number is a C#
            // decimal), so 22.2 must stay 22.2. NavType.FloatType round-tripped
            // them through a 32-bit float, turning 22.2 into 22.200000762939453
            // and making every `number ==` lookup miss for .1/.2/.3/.4/.6/.7/
            // .8/.9 chapters ("Chapter not found."), as well as killing offline
            // reads and corrupting reported progress. Navigation has no
            // DoubleType, so the number rides as its exact decimal text
            // (Double.toString/toDouble round-trips bit-for-bit). The -1.0
            // fallback is deliberate: a malformed route lands on an honest
            // "Chapter not found." rather than silently opening chapter 0,
            // which can be a real prologue.
            val chapter = entry.arguments!!.read { getStringOrNull("chapter") }
                ?.toDoubleOrNull() ?: -1.0
            ReaderScreen(
                seriesId = seriesId,
                chapterNumber = chapter,
                onExit = { nav.backFrom(entry) },
            )
        }
        composable("account") { e ->
            AccountScreen(
                username = user.username,
                onBack = { nav.backFrom(e) },
                onLogout = onLogout,
            )
        }
    }
        }
    }

    // Account dialogs are window-level overlays: the persistent bar can open
    // them from ANY route, so they host outside the NavHost.
    AccountDialogHost(dialog = dialog, onDismiss = { dialog = null })

    // The tour opens each step's screen. Re-run after a rebuild, so the fresh
    // nav host lands on the step it is at.
    val tourRoute = TourState.route
    androidx.compose.runtime.LaunchedEffect(tourRoute) {
        val r = tourRoute ?: return@LaunchedEffect
        if (r.startsWith("section:")) {
            section = r.removePrefix("section:")
            if (nav.currentDestination?.route != "home") nav.popBackStack("home", inclusive = false)
        } else {
            nav.navigate(r) { popUpTo("home") }
        }
    }
    }

    // The walkthrough spotlights real screens, so it lives over all of them
    // (the reader included) rather than on a route of its own.
    if (TourState.visible) {
        WalkthroughOverlay(user = user, onClose = finishTour)
    }
    }
}

/**
 * Configuration screens are phone/desktop work: long typing, extension-repo
 * URLs, password fields. On a TV they are replaced by the instance's own web
 * address rather than left reachable and unusable — any household computer or
 * tablet does the job, which unlike "do it on your phone" doesn't assume the
 * user owns one.
 *
 * The shell hides the matching nav and account entries too; this is the
 * backstop for anything that still navigates here.
 */
@Composable
private fun ConfigRoute(title: String, path: String, content: @Composable () -> Unit) {
    if (!LocalIsTv.current) {
        content()
        return
    }
    val store = ShioriRuntime.app.tokenStore
    TvUseAComputerScreen(title = title, serverUrl = store.serverUrl, path = path)
}

/**
 * Back from the screen [from]. A second tap that lands while the first is
 * still leaving is dropped: popping again took the home screen off too and
 * left an empty, black nav host.
 */
internal fun androidx.navigation.NavController.backFrom(from: androidx.navigation.NavBackStackEntry) {
    if (currentBackStackEntry?.id == from.id && previousBackStackEntry != null) popBackStack()
}
