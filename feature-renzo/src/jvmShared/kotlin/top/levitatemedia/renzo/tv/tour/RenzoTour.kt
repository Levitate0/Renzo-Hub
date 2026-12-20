package top.levitatemedia.renzo.tv.tour

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Mail
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import top.levitatemedia.renzo.hub.core.HubPlatform
import top.levitatemedia.renzo.hub.core.notify.ReleaseAlerts
import top.levitatemedia.renzo.hub.core.tour.TourAnchors
import top.levitatemedia.renzo.hub.core.tour.TourColors
import top.levitatemedia.renzo.hub.core.tour.TourStep
import top.levitatemedia.renzo.hub.core.tour.TourWindow
import top.levitatemedia.renzo.tv.AppServices
import top.levitatemedia.renzo.tv.RenzoBackHandler
import top.levitatemedia.renzo.tv.Screen
import top.levitatemedia.renzo.tv.Tab
import top.levitatemedia.renzo.tv.api.PublicUser
import top.levitatemedia.renzo.tv.resources.Res
import top.levitatemedia.renzo.tv.resources.renzo_wordmark
import top.levitatemedia.renzo.tv.ui.theme.RenzoColors

/**
 * Walkthrough gating, as the web's lib/tour.ts: whether an account has seen the
 * tour is stored on the server (`tourVersion`, POST /api/account/tour), so it
 * shows once per account and follows it across devices. Bump to show it to
 * everyone again — together with the web's TOUR_VERSION.
 */
const val TOUR_VERSION = 1

fun hasSeenTour(user: PublicUser?): Boolean = user == null || user.tourVersion >= TOUR_VERSION

/**
 * The running tour, held for the process rather than in a composition, so a
 * rotation or a trip to the manga half picks it up where it was (the web keeps
 * it in sessionStorage across a page load).
 */
object RenzoTour {
    var visible by mutableStateOf(false)
        private set
    var step by mutableIntStateOf(0)
        internal set

    /** The page the current step opens (see [open]). */
    var route by mutableStateOf<String?>(null)
        internal set

    /** Where the user was, to return to at the end (the web's returnTo). */
    private var returnTab: Tab = Tab.Discover
    private var returnStack: List<Screen> = listOf(Screen.Tabs)

    /** The account that finished or skipped it this session. */
    internal var dismissedFor: String? = null

    /** Starts the tour: placeholder data on, every screen rebuilt, then the welcome step. */
    fun begin(app: AppServices) {
        if (visible) return
        val u = app.user.value
        TourDemo.viewer = u?.let { Triple(it.id, it.username, it.role) }
        returnTab = app.nav.tab.value
        returnStack = app.nav.stack.toList()
        // Process-lived page state would otherwise open a folder or category
        // the example library doesn't have.
        top.levitatemedia.renzo.tv.ui.screens.LibraryState.folder.value = ""
        top.levitatemedia.renzo.tv.ui.screens.LibraryState.list.value = ""
        top.levitatemedia.renzo.tv.ui.screens.BrowseState.category.value = null
        TourDemo.set(true)
        step = 0
        visible = true
    }

    /**
     * Ends the tour (finished or skipped): real data back, the placeholder
     * titles dropped wherever they are still held, the user returned to where
     * they were, and the tour marked seen for this account. Demo mode is off
     * before the write, which it would otherwise drop.
     */
    fun end(app: AppServices, scope: CoroutineScope) {
        visible = false
        route = null
        TourAnchors.requested = null
        TourDemo.set(false)
        // Placeholder titles exist nowhere else: asking the server for one
        // would send it to AniList, so they are dropped instead of refetched.
        app.jobs.value = emptyList()
        app.activeJobs.value = 0
        val search = top.levitatemedia.renzo.tv.ui.screens.SearchState
        if (search.results.value.any { TourDemo.isDemoId(it.id) }) {
            search.results.value = emptyList()
            search.searchedFor.value = null
        }
        // Back where they were; the player is never resumed (web: /watch → /).
        val back = returnStack.filter { s ->
            when (s) {
                is Screen.Title -> !TourDemo.isDemoId(s.id)
                is Screen.Player -> false
                else -> true
            }
        }.ifEmpty { listOf(Screen.Tabs) }
        app.nav.stack.clear()
        app.nav.stack.addAll(back)
        app.nav.tab.value = returnTab
        scope.launch {
            runCatching { app.repo.updates().size }.onSuccess { app.updatesCount.value = it }
        }

        val u = app.user.value ?: return
        dismissedFor = u.id
        if (u.id.isBlank() || hasSeenTour(u)) return
        app.user.value = u.copy(tourVersion = TOUR_VERSION)
        scope.launch {
            // Non-fatal: they just might see the tour again next time.
            runCatching { app.repo.markToured(TOUR_VERSION) }.onSuccess { app.user.value = it }
        }
    }

    /** Opens the page a step belongs to. */
    fun open(app: AppServices, route: String) {
        val nav = app.nav
        fun stack(vararg s: Screen) {
            if (nav.stack.toList() == s.toList()) return
            nav.stack.clear()
            nav.stack.addAll(s)
        }
        when {
            route.startsWith("tab:") -> {
                stack(Screen.Tabs)
                nav.tab.value = Tab.valueOf(route.removePrefix("tab:"))
            }
            route == "title" -> stack(Screen.Tabs, Screen.Title(TourDemo.DEMO_TITLE))
            route == "account" -> stack(Screen.Tabs, Screen.Account())
            route == "appearance" -> stack(Screen.Tabs, Screen.Appearance)
            route == "users" -> stack(Screen.Tabs, Screen.Users)
            route == "settings" -> stack(Screen.Tabs, Screen.ServerSettings)
        }
    }
}

/**
 * The walkthrough — the native transliteration of renzo/frontend
 * components/shell/walkthrough.tsx, drawn by the Hub's shared tour window
 * (core tour/TourWindow.kt, the Shiori half's too): a guided tour that opens
 * every page the account can use and spotlights its controls, while the app
 * shows placeholder titles, users and downloads ([TourDemo]) and nothing is
 * saved. Shows once per account; re-openable from the account menu.
 */
@Composable
fun RenzoWalkthrough(app: AppServices, onClose: () -> Unit) {
    val user = app.user.value
    val isTv = app.isTv
    val desktop = HubPlatform.isDesktop
    val canManage = user?.role == "owner" || user?.role == "manager"
    val canOwner = user?.role == "owner"
    val notify = ReleaseAlerts.supported && !isTv

    val steps = remember(canManage, canOwner, isTv, desktop, notify) {
        val tap = when {
            desktop -> "Click"
            isTv -> "Select"
            else -> "Tap"
        }
        val discover = "tab:Discover"
        buildList {
            add(
                TourStep(
                    Icons.Filled.Explore, "Move around", route = discover, target = TourAnchors.NAV,
                    body = if (isTv) {
                        "Every page lives behind the ☰ menu. The tour now opens each one in turn."
                    } else {
                        "Every page lives here: on a wide screen as tabs, on a phone behind the ☰ menu. The tour now opens each one in turn."
                    },
                ),
            )
            add(
                TourStep(
                    Icons.Filled.Search, "Find anything", route = discover, target = TourAnchors.SEARCH,
                    body = "Search every anime and film on AniList by name." +
                        if (desktop) " ⌘/Ctrl+K jumps here from anywhere." else "",
                ),
            )
            add(
                TourStep(
                    Icons.Filled.AutoAwesome, "Discover", route = discover, target = "discover-spotlight",
                    body = "This season's trending titles. These are examples; yours come from AniList. View title opens one.",
                ),
            )
            add(
                TourStep(
                    Icons.Filled.GridView, "Browse rows", route = discover, target = "browse-row",
                    body = "Trending, recommended for you, and new this season. More opens the whole list. $tap a cover for its page.",
                ),
            )
            add(
                TourStep(
                    Icons.Filled.VisibilityOff, "18+ titles", route = discover, target = "adult-toggle",
                    body = "Hides or shows adult titles. The same choice is in the account menu, and it remembers it.",
                ),
            )
            add(
                TourStep(
                    Icons.Filled.VideoLibrary, "Library", route = "tab:Library", target = "series-card",
                    body = "Everything you've added, as covers, with how many episodes are on the server. $tap a cover to open it.",
                ),
            )
            add(
                TourStep(
                    Icons.Filled.FilterList, "Filter the library", route = "tab:Library", target = "library-filters",
                    body = "Show one folder, or one list, such as your watchlist or favourites.",
                ),
            )
            add(
                TourStep(
                    Icons.Filled.CreateNewFolder, "Arrange and import", route = "tab:Library", target = "library-view",
                    body = "How the library is laid out:",
                    points = listOf("Sort and card size", "New folder: group titles your way", "Import AniList / MAL: bring in your lists"),
                ),
            )
            add(
                TourStep(
                    Icons.Filled.TouchApp, "A title's page", route = "title", target = "series-actions",
                    body = "Everything about one show. The buttons:",
                    points = listOfNotNull(
                        "Play: picks up where you stopped",
                        "Watchlist and Favourite",
                        "Add to library",
                        if (notify) "Notify: an alert on this device when a new episode arrives" else null,
                        "Track: sync progress to AniList, MyAnimeList or Kitsu",
                        "Auto-download: fetch new episodes as they air",
                    ),
                ),
            )
            add(
                TourStep(
                    Icons.Filled.Layers, "Seasons", route = "title", target = "title-seasons",
                    body = "Every season and extra of the show, in order. $tap one to jump to it.",
                ),
            )
            add(
                TourStep(
                    Icons.AutoMirrored.Filled.List, "Episodes", route = "title", target = "title-episodes",
                    body = "$tap an episode to play it. Each one shows whether it's on the server, downloading or not out yet, " +
                        "and you can download a single episode or the whole season, or save it to this device to watch offline.",
                ),
            )
            add(
                TourStep(
                    Icons.Filled.PlayCircle, "The player",
                    body = when {
                        isTv -> "The built-in player has subtitles, skips with the remote's arrows, counts down to the next episode, and remembers your place on every device."
                        desktop -> "The built-in player has subtitles, keyboard controls, a countdown to the next episode, and remembers your place on every device."
                        else -> "The built-in player has subtitles, double-tap to skip, a countdown to the next episode, and remembers your place on every device."
                    },
                ),
            )
            add(
                TourStep(
                    Icons.Filled.Notifications, "Updates", route = "tab:Updates", target = "feed-group",
                    body = "New episodes and seasons of what you follow, newest first. $tap one to watch it.",
                ),
            )
            add(
                TourStep(
                    Icons.Filled.History, "History", route = "tab:History", target = "feed-group",
                    body = "What you've watched, by day. $tap a row to carry on.",
                ),
            )
            add(
                TourStep(
                    Icons.Filled.CloudDownload, "Downloads", route = "tab:Downloads", target = "queue-filters",
                    body = "Episodes being fetched to the server. Filter them by status, and retry the failed ones.",
                ),
            )
            add(
                TourStep(
                    Icons.Filled.CloudDownload, "Auto-download", route = "tab:Downloads", target = "autodl",
                    body = "When the auto-downloader last ran, how many titles it watches, and anything that stops it. " +
                        "Run now, beside the Downloads heading, starts it straight away.",
                ),
            )
            add(
                TourStep(
                    Icons.Filled.Wifi, "Online", route = "tab:Downloads", target = "mode-pill",
                    // The Hub's pill only shows the state; saved episodes play
                    // from their title page rather than an offline list.
                    body = "Shows that the server is reachable. Episodes you save to this device from a title page play from there, without a connection.",
                ),
            )
            add(
                TourStep(
                    Icons.Filled.Person, "Your account", route = "account", target = "section-nav",
                    body = "Settings for you alone:",
                    points = listOfNotNull(
                        "Account: picture, email, password",
                        "Required credentials: your debrid service, subtitles and trackers",
                        "Library: where new titles go and how they're tracked",
                        if (notify) "Notifications: new-episode alerts on this device" else null,
                    ),
                ),
            )
            add(
                TourStep(
                    Icons.Filled.Palette, "Appearance", route = "appearance", target = "appearance-themes",
                    body = "Pick a theme or your own accent colour. It saves to your account, so every device you use gets it.",
                ),
            )
            if (canManage) {
                add(
                    TourStep(
                        Icons.Filled.People, "Users", route = "users", target = "users-list",
                        body = "Invite people with a link, change their role, and stop someone downloading. Everyone gets their own library and progress.",
                    ),
                )
            }
            if (canOwner) {
                add(
                    TourStep(
                        Icons.Filled.Mail, "Server settings", route = "settings", target = "smtp",
                        body = "Only the owner sees this: the email server that sends password resets and invites.",
                    ),
                )
            }
            add(
                TourStep(
                    Icons.Filled.AccountCircle, "Account menu", route = discover, target = TourAnchors.ACCOUNT,
                    body = if (canManage) {
                        "Users, your account, settings, appearance, 18+ and sign out are all here, and Take a tour brings this tour back."
                    } else {
                        "Your account, appearance, 18+ and sign out are all here, and Take a tour brings this tour back."
                    },
                ),
            )
            if (canManage) {
                add(
                    TourStep(
                        Icons.Filled.VerifiedUser, "That's the tour", route = discover,
                        body = "Get started brings your own library back. Invite people from Users; each gets their own library and progress.",
                    ),
                )
            }
        }
    }

    // Open the page the step belongs to (AppRoot follows RenzoTour.route).
    val content = if (RenzoTour.step == 0) null else steps.getOrNull(RenzoTour.step - 1)
    LaunchedEffect(content) { content?.route?.let { RenzoTour.route = it } }

    // Back closes the tour rather than leaving the page.
    RenzoBackHandler(enabled = true) { onClose() }

    TourWindow(
        steps = steps,
        step = RenzoTour.step,
        onStep = { RenzoTour.step = it },
        onClose = onClose,
        isTv = isTv,
        colors = TourColors(
            primary = RenzoColors.Primary,
            primaryForeground = RenzoColors.PrimaryForeground,
            card = RenzoColors.Card,
            border = RenzoColors.Border,
            foreground = RenzoColors.Foreground,
            mutedForeground = RenzoColors.MutedForeground,
        ),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            Image(
                painter = painterResource(Res.drawable.renzo_wordmark),
                contentDescription = "Renzo",
                modifier = Modifier.height(48.dp),
            )
            Text(
                "Welcome${user?.username?.takeIf { it.isNotBlank() }?.let { ", $it" } ?: ""}!",
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = RenzoColors.Foreground,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 20.dp),
            )
            Text(
                "Your own anime server: discover, watch, track and download. This tour opens every page " +
                    "and shows what each button does, using example titles. Your own library is hidden " +
                    "until the tour ends, and nothing you ${if (desktop) "click" else "tap"} is saved.",
                fontSize = 14.sp,
                lineHeight = 22.sp,
                color = RenzoColors.MutedForeground,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}
