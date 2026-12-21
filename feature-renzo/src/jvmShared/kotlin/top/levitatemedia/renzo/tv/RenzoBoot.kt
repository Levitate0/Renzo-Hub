package top.levitatemedia.renzo.tv

import kotlinx.coroutines.launch
import androidx.compose.runtime.key
import top.levitatemedia.renzo.hub.core.tour.tourKeys
import top.levitatemedia.renzo.tv.tour.RenzoTour
import top.levitatemedia.renzo.tv.tour.RenzoWalkthrough
import top.levitatemedia.renzo.tv.tour.TourDemo
import top.levitatemedia.renzo.tv.tour.hasSeenTour
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import top.levitatemedia.renzo.hub.core.HubSession
import top.levitatemedia.renzo.hub.core.HubTarget
import top.levitatemedia.renzo.tv.api.ApiError
import top.levitatemedia.renzo.tv.api.CardItem
import top.levitatemedia.renzo.tv.api.PublicUser
import top.levitatemedia.renzo.tv.ui.components.AccountMenu
import top.levitatemedia.renzo.tv.ui.components.LoadingBox
import top.levitatemedia.renzo.tv.ui.components.NavDrawer
import top.levitatemedia.renzo.tv.ui.components.TopBar
import top.levitatemedia.renzo.tv.ui.screens.AccountScreen
import top.levitatemedia.renzo.tv.ui.screens.AppearanceScreen
import top.levitatemedia.renzo.tv.ui.screens.ServerSettingsScreen
import top.levitatemedia.renzo.tv.ui.screens.UsersScreen
import top.levitatemedia.renzo.tv.ui.screens.ConnectScreen
import top.levitatemedia.renzo.tv.ui.screens.DownloadsScreen
import top.levitatemedia.renzo.tv.ui.screens.HistoryScreen
import top.levitatemedia.renzo.tv.ui.screens.HomeScreen
import top.levitatemedia.renzo.tv.ui.screens.LibraryScreen
import top.levitatemedia.renzo.tv.ui.screens.LoginScreen
import top.levitatemedia.renzo.tv.ui.screens.SearchScreen
import top.levitatemedia.renzo.tv.ui.screens.TitleScreen
import top.levitatemedia.renzo.tv.ui.screens.UpdatesScreen
import top.levitatemedia.renzo.tv.ui.theme.RenzoColors

/** Boot phases: probe saved server -> session check -> gate or app. */
private enum class Boot { Checking, NeedServer, NeedLogin, Ready }

/**
 * Renzo's boot gate: probe the saved server, check the session, then show the
 * Connect screen, the Login screen or the app.
 *
 * The MainActivity that used to wrap this is gone — the Hub hosts both halves
 * in one activity (see RenzoEntry.kt). Window setup and the demo hooks moved to
 * [RenzoHost]; the theme and TV density scaling moved to [RenzoRoot].
 */
@Composable
internal fun RenzoBoot(app: AppServices, onSwitchApp: (() -> Unit)?, onBackToPicker: (() -> Unit)? = null) {
    var boot by remember { mutableStateOf(Boot.Checking) }

    // Fires on first composition, and again whenever Connect drops back to
    // Checking after saving a new server.
    LaunchedEffect(boot) {
        if (boot == Boot.Checking) boot = probeSession(app)
    }

    // Any rejected request anywhere in this half lands here — see ApiClient.
    // The user goes back to Login instead of staring at screens that quietly
    // render nothing.
    LaunchedEffect(Unit) {
        HubSession.unauthorized.collect { target ->
            if (target != HubTarget.Renzo) return@collect
            app.user.value = null
            app.nav.stack.clear()
            app.nav.stack.add(Screen.Tabs)
            boot = Boot.NeedLogin
        }
    }

    when (boot) {
        Boot.Checking -> LoadingBox(label = "Connecting to your Renzo server…")
        Boot.NeedServer -> ConnectScreen(app, onBackToPicker = onBackToPicker) { boot = Boot.Checking; /* re-probe */
            // Re-run the boot check against the newly saved server.
            app.user.value = null
        }
        Boot.NeedLogin -> LoginScreen(
            app,
            onBackToPicker = onBackToPicker,
            // The escape from a wrong server's login: back to the Connect
            // screen by choice. Nothing is cleared until a new address saves.
            onChangeServer = { boot = Boot.NeedServer },
        ) { u ->
            app.user.value = u
            app.prefs.ccLang = u.ccLang
            app.prefs.lastUsername = u.username
            boot = Boot.Ready
        }
        Boot.Ready -> AppRoot(app, onSwitchApp) {
            // Session died (401 mid-use) or user logged out.
            app.prefs.clearSession()
            app.user.value = null
            boot = Boot.NeedLogin
        }
    }
}

/**
 * Decide where boot lands, mirroring the Shiori half's rule exactly.
 *
 * The point is that only a DEFINITE rejection costs the user their saved setup.
 * A 401 means the session really is gone, so Login. Anything else — offline,
 * server restarting, DNS not up yet — means "can't tell", and must NOT dump the
 * user on the Connect screen to retype a server address that was never wrong.
 * In that case boot proceeds with the cached identity; the screens will show
 * their own errors, and Account → Change server is still there if the address
 * genuinely did change.
 *
 * The offline path requires a stored session, so a first run against an
 * unreachable address still lands on Connect where it can be corrected.
 */
private suspend fun probeSession(app: AppServices): Boot {
    app.prefs.serverUrl ?: return Boot.NeedServer

    fun offline(): Boot {
        // No prior session: nothing to fall back to, let them fix the address.
        if (app.prefs.sessionCookie == null && !app.prefs.authDisabled) return Boot.NeedServer
        app.user.value = PublicUser(
            id = "",
            username = app.prefs.lastUsername ?: "you",
            ccLang = app.prefs.ccLang,
        )
        return Boot.Ready
    }

    return try {
        val me = app.repo.me()
        app.prefs.authDisabled = me.authDisabled == true
        if (me.user != null) {
            app.user.value = me.user
            app.prefs.ccLang = me.user.ccLang
            app.prefs.lastUsername = me.user.username
            Boot.Ready
        } else {
            // Covers setupRequired too — LoginScreen shows the message.
            Boot.NeedLogin
        }
    } catch (e: ApiError) {
        if (e.status == 401) {
            app.prefs.clearSession()
            app.prefs.authDisabled = false
            Boot.NeedLogin
        } else {
            offline()
        }
    } catch (_: Exception) {
        offline()
    }
}

@Composable
private fun AppRoot(app: AppServices, onSwitchApp: (() -> Unit)?, onSessionLost: () -> Unit) {
    val nav = app.nav
    val screen = nav.stack.last()

    // A tapped new-episode notification (HubLinks): its title opens as soon as
    // this half is signed in and showing.
    val link by top.levitatemedia.renzo.hub.core.HubLinks.pending.collectAsState()
    LaunchedEffect(link) {
        top.levitatemedia.renzo.hub.core.HubLinks.take(HubTarget.Renzo)
            ?.id?.toIntOrNull()?.let { nav.push(Screen.Title(it)) }
    }
    // Seeded so the demo build can shoot the drawer / account sheet open
    // (`-e page drawer`); both are plain `false` in debug and release.
    var drawerOpen by remember {
        mutableStateOf(app.demoOverlayDrawer)
    }
    var accountMenuOpen by remember {
        mutableStateOf(app.demoOverlayAccount)
    }

    // Tells the server first, so the session is revoked there too: signing out
    // only forgot it on this device and the cookie stayed valid (review
    // finding 61). Bounded, so an unreachable server can't hold up sign-out.
    val logoutScope = rememberCoroutineScope()
    val doLogout: () -> Unit = {
        logoutScope.launch {
            kotlinx.coroutines.withTimeoutOrNull(5_000) { app.repo.logout() }
            nav.stack.clear(); nav.stack.add(Screen.Tabs)
            onSessionLost()
        }
    }
    val doChangeServer = {
        app.prefs.forgetServer()
        nav.stack.clear(); nav.stack.add(Screen.Tabs)
        onSessionLost()
    }

    // Remote Back walks the stack; at the root it leaves the app (system
    // default). The drawer's own BackHandler wins while it is open.
    RenzoBackHandler(enabled = nav.stack.size > 1 && !RenzoTour.visible) { nav.back() }
    // Search results carry a "‹ Back" to Discover; system Back does the same
    // instead of leaving the app from what reads as a pushed page.
    RenzoBackHandler(enabled = nav.stack.size == 1 && nav.tab.value == Tab.Search && !RenzoTour.visible) {
        nav.tab.value = Tab.Discover
    }

    // The walkthrough: opens itself once per account (tourVersion), follows
    // its steps from page to page, and closes the menus it would sit behind.
    val tourScope = rememberCoroutineScope()
    val tourUser = app.user.value
    LaunchedEffect(tourUser?.id, tourUser?.tourVersion) {
        val u = tourUser ?: return@LaunchedEffect
        if (!RenzoTour.visible && u.id.isNotBlank() && !hasSeenTour(u) && RenzoTour.dismissedFor != u.id) {
            RenzoTour.begin(app)
        }
    }
    LaunchedEffect(RenzoTour.route) {
        val r = RenzoTour.route ?: return@LaunchedEffect
        if (RenzoTour.visible) RenzoTour.open(app, r)
    }
    LaunchedEffect(RenzoTour.visible) {
        if (RenzoTour.visible) { drawerOpen = false; accountMenuOpen = false }
    }

    // Tab badges, web-parity cadences: jobs every 4s, updates every 120s.
    // One jobs poll for the whole app (the web shares one ["jobs"] query); the
    // Downloads tab runs its own, with autodl and instant refetch, so this one
    // stands down while that tab is showing.
    LaunchedEffect(Unit) {
        while (true) {
            if (!(nav.stack.last() is Screen.Tabs && nav.tab.value == Tab.Downloads)) {
                try {
                    val j = app.repo.jobs()
                    app.jobs.value = j
                    app.activeJobs.value = j.count { it.active }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {}
            }
            kotlinx.coroutines.delay(4000)
        }
    }
    // Restarted when the tour starts or ends, so the badge follows the data shown.
    LaunchedEffect(TourDemo.epoch) {
        while (true) {
            try { app.updatesCount.value = app.repo.updates().size } catch (_: Exception) {}
            // The signed-in user too: it was read once at boot, so a theme or
            // profile change made elsewhere (or saved and re-read) looked
            // reverted until a restart (review finding 69).
            try { app.repo.me().user?.let { app.user.value = it } } catch (_: Exception) {}
            kotlinx.coroutines.delay(120_000)
        }
    }
    // Watched marks made while offline (Prefs.pendingWatched), sent once the
    // server answers again.
    LaunchedEffect(Unit) {
        while (true) {
            // Not during the tour: its dropped writes would read as sent.
            if (!TourDemo.active) for ((id, ep) in app.prefs.pendingWatched()) {
                try { app.repo.markWatched(id, ep); app.prefs.watchedSent(id, ep) }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: Exception) { break }
            }
            kotlinx.coroutines.delay(30_000)
        }
    }

    val openCard: (CardItem) -> Unit = openCard@{ card ->
        val id = card.id ?: return@openCard
        if (card.updKind == "episode" || card.updKind == "movie") {
            nav.push(Screen.Player(id, card.ep ?: 1, card.title))
        } else {
            nav.push(Screen.Title(id))
        }
    }

    // Every screen EXCEPT the player is padded clear of the status bar, the
    // navigation bar and any display cutout; the player stays edge-to-edge.
    val insetPad: Modifier = when {
        screen is Screen.Player -> Modifier
        // Android TV has NO status/navigation bar, so system-bar padding is
        // just wasted height there — consume the insets (so nested screens
        // don't re-apply them) and pad only for panel overscan, which crops
        // ~5% of every edge (web: body.tv-nav padding 27px 48px).
        app.isTv -> Modifier
            .consumeWindowInsets(WindowInsets.safeDrawing)
            .padding(horizontal = 48.dp, vertical = 27.dp)
        // Phones/tablets: clear of the status bar, navigation bar and cutouts.
        else -> Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
    }

    val contentHPad = if (app.isTv) 48.dp else 16.dp

    // Shiori's chrome rule (ShioriEntry.kt): on a wide window — desktop at the
    // web's lg break, and every TV — the command bar stays above EVERY route
    // except the full-screen one (Shiori's reader, Renzo's player), exactly
    // like the web's CommandBar. Below lg only the tab pages carry it; pushed
    // pages bring their own back affordance.
    val wideChrome = app.isTv || renzoScreenWidthDp() >= 1024
    val chromed = screen is Screen.Tabs || (wideChrome && screen !is Screen.Player)

    // A tab picked from a pushed page leaves that page for the tab, like
    // Shiori's popBackStack("home") — the bar never stacks a tab on a title.
    val goTab: (Tab) -> Unit = { t ->
        if (nav.stack.size > 1) { nav.stack.clear(); nav.stack.add(Screen.Tabs) }
        nav.tab.value = t
    }

    val page: @Composable () -> Unit = {
        when (screen) {
            is Screen.Tabs -> Box(
                Modifier
                    .fillMaxSize()
                    // Page content: insets/overscan live here, not on the
                    // bar, plus a gap so nothing crowds the bar's edge.
                    .then(
                        if (app.isTv) {
                            Modifier.padding(
                                start = contentHPad, end = contentHPad, bottom = 27.dp,
                            )
                        } else {
                            Modifier
                                .windowInsetsPadding(
                                    WindowInsets.safeDrawing.only(
                                        WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom,
                                    ),
                                )
                                .padding(horizontal = contentHPad)
                        },
                    )
                    .padding(top = 12.dp),
            ) {
                when (nav.tab.value) {
                    Tab.Discover -> HomeScreen(app, openCard, onLinkTracker = { nav.push(Screen.Account("credentials")) })
                    Tab.Library -> LibraryScreen(app, openCard)
                    Tab.Updates -> UpdatesScreen(app, openCard)
                    Tab.History -> HistoryScreen(app, openCard)
                    Tab.Downloads -> DownloadsScreen(app, openCard)
                    Tab.Search -> SearchScreen(
                        app,
                        openCard,
                        onExit = { nav.tab.value = Tab.Discover },
                    )
                }
            }
            is Screen.Title -> TitleScreen(
                app = app,
                titleId = screen.id,
                onPlay = { detail, ep -> nav.push(Screen.Player(detail.id, ep, detail.displayTitle)) },
                // Season/franchise hops REPLACE the current title instead of
                // stacking, so one Back leaves the series entirely rather than
                // walking back through every season you looked at.
                onOpenTitle = { nav.replaceTop(Screen.Title(it)) },
                onBack = { nav.back() },
                onSessionLost = onSessionLost,
            )
            is Screen.Player -> RenzoPlayerRoute(
                app = app,
                titleId = screen.titleId,
                ep = screen.ep,
                titleName = screen.titleName,
                onExit = { nav.back() },
                onSwitchEpisode = { newEp: Int -> nav.replaceTop(Screen.Player(screen.titleId, newEp, screen.titleName)) },
                onSwitchTitle = { newId: Int, newEp: Int, name: String -> nav.replaceTop(Screen.Player(newId, newEp, name)) },
                // Web series link: pop back to the series page when it is the entry
                // behind the player, else open it in the player's place.
                onOpenTitle = { id: Int ->
                    val below = nav.stack.getOrNull(nav.stack.size - 2)
                    if (below is Screen.Title && below.id == id) nav.back() else nav.replaceTop(Screen.Title(id))
                },
            )
            is Screen.Appearance -> AppearanceScreen(app, onClose = { nav.back() })
            is Screen.Users -> UsersScreen(app, onClose = { nav.back() })
            is Screen.ServerSettings -> ServerSettingsScreen(app, onClose = { nav.back() })
            is Screen.Account -> AccountScreen(
                app = app,
                onLogout = doLogout,
                onChangeServer = doChangeServer,
                section = screen.section,
            )
        }
    }

    androidx.compose.runtime.CompositionLocalProvider(
        top.levitatemedia.renzo.tv.ui.kit.LocalIsTv provides app.isTv,
    ) {
    // While the tour runs every screen shows placeholder data (TourDemo); a
    // switch either way rebuilds all of it, so no answer from before stays on
    // screen. The tour's keys are taken here, before the page (or player).
    Box(Modifier.fillMaxSize().tourKeys()) {
    key(TourDemo.epoch) {
    if (!chromed) {
        Box(Modifier.fillMaxSize().then(insetPad)) { page() }
    } else {
        Column(
            Modifier
                .fillMaxSize()
                // TV: no system bars to avoid — consume the insets so the
                // bar can truly span the panel. Phones: only the TOP inset
                // here, so the bar clears the status bar but still fills
                // the full width edge to edge.
                .then(
                    if (app.isTv) {
                        Modifier.consumeWindowInsets(WindowInsets.safeDrawing)
                    } else {
                        Modifier.windowInsetsPadding(
                            WindowInsets.safeDrawing.only(WindowInsetsSides.Top),
                        )
                    },
                ),
        ) {
            TopBar(
                app = app,
                // Shiori's bar insets its content 6dp; TV keeps the overscan
                // inset so the brand and avatar stay on the panel.
                horizontalPadding = if (app.isTv) contentHPad else 6.dp,
                // Pushed pages light no pill — the web's /title/ and settings
                // routes match no tab either.
                active = if (screen is Screen.Tabs) nav.tab.value else null,
                onTab = goTab,
                onAccount = { accountMenuOpen = true },
                onMenu = { drawerOpen = true },
                onSearch = { q ->
                    if (q.isBlank()) {
                        // Erasing the box leaves search (web: active=false
                        // returns the browse rows) — but only from Search,
                        // never hijacking whatever other tab is open.
                        app.searchQuery.value = ""
                        if (screen is Screen.Tabs && nav.tab.value == Tab.Search) nav.tab.value = Tab.Discover
                    } else {
                        app.searchQuery.value = q
                        goTab(Tab.Search)
                    }
                },
                user = app.user.value,
                updatesBadge = app.updatesCount.value,
                downloadsBadge = app.activeJobs.value,
            )
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .then(
                        when {
                            screen is Screen.Tabs -> Modifier
                            // Pushed pages pad themselves; on TV they still
                            // need the overscan margin the bar doesn't give.
                            app.isTv -> Modifier.padding(start = contentHPad, end = contentHPad, bottom = 27.dp)
                            else -> Modifier.windowInsetsPadding(
                                WindowInsets.safeDrawing.only(
                                    WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom,
                                ),
                            )
                        },
                    ),
            ) { page() }
        }
    }
    }
    }
    }

    // Hamburger drawer — overlays whatever screen is up (openable from the
    // top bar, wherever it is shown). Rendered last so it sits above everything.
    if (drawerOpen) {
        top.levitatemedia.renzo.tv.ui.components.TvFocusTrap(onDismiss = { drawerOpen = false }) {
            NavDrawer(
                active = nav.tab.value,
                username = app.user.value?.username,
                onTab = goTab,
                onAccount = { nav.push(Screen.Account()) },
                onClose = { drawerOpen = false },
                updatesBadge = app.updatesCount.value,
                downloadsBadge = app.activeJobs.value,
                onSwitchApp = onSwitchApp,
            )
        }
    }

    // Avatar popout (web AccountMenu parity) — above everything, incl. the drawer.
    if (accountMenuOpen) {
        top.levitatemedia.renzo.tv.ui.components.TvFocusTrap(onDismiss = { accountMenuOpen = false }) {
        AccountMenu(
            user = app.user.value,
            contentLevel = app.contentLevel.value,
            onOpenSection = { section ->
                when (section) {
                    "appearance" -> nav.push(Screen.Appearance)
                    "users" -> nav.push(Screen.Users)
                    "settings" -> nav.push(Screen.ServerSettings)
                    "tour" -> RenzoTour.begin(app)
                    else -> nav.push(Screen.Account(section))
                }
            },
            onCycleContentLevel = {
                app.setContentLevel(
                    if (app.contentLevel.value == top.levitatemedia.renzo.tv.api.ContentLevel.HIDDEN) {
                        top.levitatemedia.renzo.tv.api.ContentLevel.SHOWN
                    } else {
                        top.levitatemedia.renzo.tv.api.ContentLevel.HIDDEN
                    },
                )
            },
            onLogout = doLogout,
            onChangeServer = doChangeServer,
            onClose = { accountMenuOpen = false },
            onSwitchApp = onSwitchApp,
        )
        }
    }

    // The walkthrough sits above everything, the menus included.
    if (RenzoTour.visible) {
        RenzoWalkthrough(app, onClose = { RenzoTour.end(app, tourScope) })
    }
}
