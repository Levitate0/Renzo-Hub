package app.renzoshiori.client.ui.onboarding

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.ImportContacts
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Power
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.VisibilityOff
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
import app.renzoshiori.client.data.demo.DemoData
import app.renzoshiori.client.data.model.UserDto
import app.renzoshiori.client.data.model.UserLevel
import app.renzoshiori.client.resources.Res
import app.renzoshiori.client.resources.renzo_login_banner
import app.renzoshiori.client.ui.theme.RenzoColors
import app.renzoshiori.client.ui.tv.LocalIsTv
import app.renzoshiori.client.ui.util.HubBackHandler
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import org.jetbrains.compose.resources.painterResource
import top.levitatemedia.renzo.hub.core.HubPlatform
import top.levitatemedia.renzo.hub.core.notify.ReleaseAlerts
import top.levitatemedia.renzo.hub.core.tour.TourAnchors
import top.levitatemedia.renzo.hub.core.tour.TourColors
import top.levitatemedia.renzo.hub.core.tour.TourStep
import top.levitatemedia.renzo.hub.core.tour.TourWindow


/**
 * Bump to re-show the tour to everyone after a material change (e.g. a big new
 * feature worth re-introducing) — RenzoFrontend src/lib/utils/onboarding.ts.
 */
const val ONBOARDING_VERSION = 3

internal val prefsJson = Json { ignoreUnknownKeys = true }

/** parseThemePrefs() — a tolerant parse of the per-user preferences blob. */
internal fun parsePrefs(raw: String?): JsonObject {
    if (raw.isNullOrEmpty()) return JsonObject(emptyMap())
    return runCatching { prefsJson.parseToJsonElement(raw) as? JsonObject }.getOrNull()
        ?: JsonObject(emptyMap())
}

/**
 * hasSeenOnboarding() — whether this account has already completed or skipped
 * the current walkthrough. Signed-out (null) counts as seen: there is nothing
 * to show.
 */
fun hasSeenOnboarding(user: UserDto?): Boolean {
    if (user == null) return true
    val version = (parsePrefs(user.preferences)["onboardedVersion"] as? JsonPrimitive)?.intOrNull ?: 0
    return version >= ONBOARDING_VERSION
}

/**
 * The running tour, held for the process rather than in a composition, so a
 * rotation, a trip to the anime half or a fresh sign-in picks it up where it
 * was (the web keeps it in sessionStorage across a page load).
 */
object TourState {
    var visible by mutableStateOf(false)
        internal set
    var step by mutableIntStateOf(0)
        internal set

    /**
     * The route the current step opens: `section:<Section>` for a home section,
     * otherwise a nav route (`series/…`, `reader/…`, `account`…).
     */
    var route by mutableStateOf<String?>(null)
        internal set

    /** Home section to return to at the end (the web's returnTo). */
    internal var returnSection: String? = null

    /** The account that finished or skipped it this session (prefs on [UserDto] are a snapshot). */
    internal var dismissedFor: String? = null

    /** Places the tour opens, in [route] form. */
    const val LIBRARY = "section:Library"
}

/**
 * Starts the tour: placeholder data on, every screen rebuilt so no real answer
 * stays on screen (DemoMode), then the welcome step.
 */
fun beginTour(user: UserDto, currentSection: String, at: Int = 0) {
    DemoData.viewer = Triple(user.id, user.username, user.level)
    app.renzoshiori.client.data.demo.DemoMode.set(true)
    TourState.returnSection = currentSection
    TourState.step = at
    TourState.visible = true
}

/**
 * Ends the tour (finished or skipped): real data back, every screen rebuilt
 * again, then `onboardedVersion` persisted for this account. Demo mode is off
 * before the write, which it would otherwise drop.
 */
fun endTour(user: UserDto, scope: kotlinx.coroutines.CoroutineScope) {
    TourState.visible = false
    TourState.route = null
    TourAnchors.requested = null
    TourState.dismissedFor = user.id
    app.renzoshiori.client.data.demo.DemoMode.set(false)
    if (user.id.isBlank()) return
    val prefs = parsePrefs(user.preferences)
    if (((prefs["onboardedVersion"] as? JsonPrimitive)?.intOrNull ?: 0) >= ONBOARDING_VERSION) return
    val api = app.renzoshiori.client.ShioriRuntime.app.network
        .currentServiceOf<app.renzoshiori.client.data.network.OnboardingPrefsApi>() ?: return
    scope.launch {
        // Non-fatal: they just might see the tour again on next load.
        runCatching {
            // Merge into the blob as it is NOW (theme/accent/priority keys
            // live here too); the copy read at sign-in may be stale.
            val fresh = runCatching { api.me().preferences }.getOrNull() ?: user.preferences
            val merged = JsonObject(
                parsePrefs(fresh).toMutableMap().apply { put("onboardedVersion", JsonPrimitive(ONBOARDING_VERSION)) },
            )
            api.updateMe(app.renzoshiori.client.data.model.preferencesUpdateBody(prefsJson.encodeToString(JsonObject.serializer(), merged)))
        }
    }
}

/**
 * The walkthrough — the native transliteration of RenzoFrontend
 * comp/onboarding/onboarding-walkthrough.tsx: a guided tour that opens every
 * screen the account can use and spotlights its controls in anchored windows,
 * while the app shows placeholder series, sources and users (DemoMode) and
 * nothing is saved. Shows once per account; re-openable from the account menu.
 *
 * Hosted by ShioriRoot above the nav host, which follows [TourState.route].
 * Closing persists `onboardedVersion` into the user's preferences blob, merged
 * into the existing JSON (theme, accent and source-priority keys live there).
 */
@Composable
fun WalkthroughOverlay(user: UserDto, onClose: () -> Unit) {
    val isTv = LocalIsTv.current
    val desktop = HubPlatform.isDesktop

    val level = user.level
    val canManage = level >= UserLevel.MANAGER
    val canAdmin = level >= UserLevel.ADMIN
    val canOwner = level >= UserLevel.OWNER
    val notify = ReleaseAlerts.supported && !isTv

    val steps = remember(canManage, canAdmin, canOwner, isTv, desktop, notify) {
        val tap = when {
            desktop -> "Click"
            isTv -> "Select"
            else -> "Tap"
        }
        val series = "series/${DemoData.DEMO_SERIES}"
        val reader = "reader/${DemoData.DEMO_SERIES}/7.0"
        buildList {
            add(
                TourStep(
                    Icons.Filled.Explore, "Move around",
                    route = TourState.LIBRARY, target = TourAnchors.NAV,
                    body = if (isTv) {
                        "Every page lives behind the ☰ menu. The tour now opens each one in turn."
                    } else {
                        "Every page lives here: on a wide screen as tabs, on a phone behind the ☰ menu. The tour now opens each one in turn."
                    },
                ),
            )
            add(
                TourStep(
                    Icons.Filled.Search, "Find anything",
                    route = TourState.LIBRARY, target = TourAnchors.SEARCH,
                    body = "Search filters the page you're on. On Browse it searches every source you've switched on." +
                        when {
                            desktop -> " ⌘/Ctrl+K jumps here from anywhere."
                            isTv -> " The microphone lets you say a title instead of typing it."
                            else -> ""
                        },
                ),
            )
            add(
                TourStep(
                    Icons.AutoMirrored.Filled.LibraryBooks, "Library",
                    route = TourState.LIBRARY, target = "series-card",
                    body = "Everything you follow, as covers. These are example series; yours appear here. $tap a cover to open the series.",
                ),
            )
            add(
                TourStep(
                    Icons.Filled.FilterList, "Filter the library",
                    route = TourState.LIBRARY, target = "library-filters",
                    body = "Narrow the grid down. Next to this box sit the other filters:",
                    points = listOf(
                        "Status: All, Active, Paused, Unassigned or Completed, each with its count",
                        "Collections, genres and sources",
                    ),
                ),
            )
            add(
                TourStep(
                    Icons.Filled.VisibilityOff, "18+ titles",
                    route = TourState.LIBRARY, target = "adult-toggle",
                    body = "Hides or shows adult titles. The same switch is on Browse, and it remembers your choice.",
                ),
            )
            add(
                TourStep(
                    Icons.Filled.GridView, "Arrange the grid",
                    route = TourState.LIBRARY, target = "library-view",
                    body = "How the library is laid out:",
                    points = listOfNotNull(
                        if (canOwner) "My library / All libraries: see every account's series" else null,
                        "Sort alphabetically or by last change",
                        "Card size",
                        "Track all: link every series to your tracker at once",
                    ),
                ),
            )
            add(
                TourStep(
                    Icons.Filled.Add, "Add a series",
                    route = TourState.LIBRARY, target = "add-series",
                    body = "Search your sources by title, pick the sources to follow, and new chapters download on their own.",
                ),
            )
            add(
                TourStep(
                    Icons.Filled.TouchApp, "A series page",
                    route = series, target = "series-actions",
                    body = "Everything about one series. The buttons:",
                    points = listOfNotNull(
                        "Read: picks up where you left off",
                        "Collect: add it to your own collections",
                        if (notify) "Notify: an alert on this device when a new chapter arrives" else null,
                        "Track: sync progress to AniList, MyAnimeList and others",
                    ) + if (canManage) {
                        listOf(
                            "Pause downloads",
                            "Hide decimals: hide .5 chapters",
                            "Prioritize free: take a free copy from another source first",
                            "Auto-buy: buy paid chapters when you reach them",
                            "More: refresh, scan, verify files, mark 18+, delete",
                        )
                    } else {
                        emptyList()
                    },
                ),
            )
            add(
                TourStep(
                    Icons.Filled.FormatListNumbered, "Chapters",
                    route = series, target = "series-chapters",
                    body = "Every chapter from every source in one list. $tap one to read it. You can also mark chapters " +
                        "read or unread, see which are downloaded or still missing, and save chapters to this device to read offline.",
                ),
            )
            add(
                TourStep(
                    Icons.Filled.Power, "Sources for this series",
                    route = series, target = "series-sources",
                    body = if (canManage) {
                        "Where chapters come from. Drag to set which source is tried first, switch sources off, add more, and see recent downloads below."
                    } else {
                        "Where chapters come from, in the order they're tried, and the latest downloads."
                    },
                ),
            )
            add(
                TourStep(
                    Icons.AutoMirrored.Filled.MenuBook, "The reader",
                    route = reader, target = "reader-top",
                    body = if (isTv) "Back hides or shows these bars." else "$tap the page to show or hide these bars.",
                    points = listOf(
                        "Back to the series",
                        "Bookmark this chapter",
                        "Switch source, when a chapter streams from a source that's having trouble",
                        "Chapter list",
                        "Reader settings: paged or long strip, fit, direction, " + if (isTv) "and the remote's buttons" else "tap zones, keys",
                    ),
                ),
            )
            add(
                TourStep(
                    Icons.Filled.ImportContacts, "Turn pages",
                    route = reader, target = "reader-bottom",
                    body = "Previous and next chapter, and a slider to jump to any page. Progress saves as you read and syncs to your trackers.",
                ),
            )
            add(
                TourStep(
                    Icons.Filled.Notifications, "Updates",
                    route = "section:Updates", target = "updates-header",
                    body = if (canManage) {
                        "New chapters and newly added series, newest first. Update now checks every source straight away."
                    } else {
                        "New chapters and newly added series, newest first."
                    },
                ),
            )
            add(
                TourStep(
                    Icons.Filled.Notifications, "Grouped by day",
                    route = "section:Updates", target = "feed-group",
                    body = "$tap a row to read that chapter. Rows from one series fold together, and you can open them up.",
                ),
            )
            add(
                TourStep(
                    Icons.Filled.History, "History",
                    route = "section:History", target = "feed-group",
                    body = "What you've read, by day. $tap a row to go back to that chapter.",
                ),
            )
            add(
                TourStep(
                    Icons.Filled.AutoAwesome, "Browse",
                    route = "section:Browse", target = "browse-filters",
                    body = "The latest series from your sources.",
                    points = listOf("Pick one source or all of them", "Show or hide 18+", "Status and tag filters", "Card size"),
                ),
            )
            add(
                TourStep(
                    Icons.Filled.AutoAwesome, "Open a series",
                    route = "section:Browse", target = "browse-card",
                    body = "$tap a cover for its details. From there you can read a preview straight from the source, or add it to your library.",
                ),
            )
            add(
                TourStep(
                    Icons.AutoMirrored.Filled.List, "Queue",
                    route = "section:Queue", target = "queue-filters",
                    body = "Your downloads from the last 7 days, newest first. The pills show all of them, or only completed, failed or queued ones.",
                ),
            )
            add(
                TourStep(
                    Icons.AutoMirrored.Filled.List, "Queue actions",
                    route = "section:Queue", target = "queue-actions",
                    body = "Clear completed downloads, retry or clear failed ones, and open Jobs to see the server's background work.",
                ),
            )
            add(
                TourStep(
                    Icons.Filled.MonitorHeart, "Status",
                    route = "section:Status", target = "status-tiles",
                    body = "Series that have gone quiet for too long and sources that keep failing. The tabs below list each one with the reason.",
                ),
            )
            // Sources, Users, Appearance and server settings are not on the
            // remote (TvUseAComputerScreen), so the TV tour leaves them out.
            if (!isTv) {
                add(
                    TourStep(
                        Icons.Filled.Power, "Sources",
                        route = "section:Sources", target = "sources-tabs",
                        body = "The sites your chapters come from.",
                        points = listOf(
                            "Sources: install them and switch them on for you",
                            "Default priority order: which source is tried first for new series",
                        ) + if (canManage) listOf("Health: how each source is doing", "Migrate: move series off a source that died") else emptyList(),
                    ),
                )
                add(
                    TourStep(
                        Icons.Filled.Power, "Switch sources on",
                        route = "section:Sources", target = "sources-list",
                        body = "Turn a source on to use it in Search and Browse. Each source has its own settings, such as language or image quality.",
                    ),
                )
                if (canAdmin) {
                    add(
                        TourStep(
                            Icons.Filled.People, "Users",
                            route = "users", target = "users-add",
                            body = "Add someone and send them an invite link. Everyone gets their own library, progress and theme.",
                        ),
                    )
                    add(
                        TourStep(
                            Icons.Filled.People, "Manage people",
                            route = "users", target = "users-list",
                            body = "Change someone's role (User, Manager, Admin), pause their account, resend an invite, or remove them.",
                        ),
                    )
                }
            }
            add(
                TourStep(
                    Icons.Filled.Person, "Your account",
                    route = "account", target = "section-nav",
                    body = "Settings for you alone:",
                    points = listOfNotNull(
                        "Account: picture, email, password",
                        "Content preferences: languages, 18+",
                        "Devices: where you're signed in, and TV pairing",
                        if (canOwner) "Site logins: accounts on sources with paid chapters" else null,
                        "Scrobbler: connect AniList, MyAnimeList and others",
                        if (notify) "Notifications: new-chapter alerts on this device" else null,
                    ),
                ),
            )
            if (!isTv) {
                add(
                    TourStep(
                        Icons.Filled.Palette, "Appearance",
                        route = "appearance", target = "appearance-themes",
                        body = "Pick a theme or your own accent colour. It saves to your account, so every device you use gets it.",
                    ),
                )
                if (canOwner) {
                    add(
                        TourStep(
                            Icons.Filled.Settings, "Server settings",
                            route = "server-settings", target = "section-nav",
                            body = "Only the owner sees this. It holds sign-in and email, extension repositories, downloads, schedules, storage folders, FlareSolverr and proxies.",
                        ),
                    )
                }
            }
            add(
                TourStep(
                    Icons.Filled.CloudDownload, "Read offline",
                    route = "section:Downloads",
                    body = "Save a chapter, or a whole series, from its series page and read it here without a connection. " +
                        "Progress syncs when you're back online, and read chapters can be cleaned up then. " +
                        "Your saved chapters are hidden during the tour.",
                ),
            )
            add(
                TourStep(
                    Icons.Filled.AccountCircle, "Account menu",
                    route = TourState.LIBRARY, target = TourAnchors.ACCOUNT,
                    body = when {
                        isTv -> "Your account, where to change settings, and sign out are all here, and Take a tour brings this tour back."
                        canAdmin -> "Users, your account, " + (if (canOwner) "settings, " else "") +
                            "appearance, trackers and sign out are all here, and Take a tour brings this tour back."
                        else -> "Your account, appearance, trackers and sign out are all here, and Take a tour brings this tour back."
                    },
                ),
            )
            if (canAdmin) {
                add(
                    TourStep(
                        Icons.Filled.VerifiedUser, "That's the tour",
                        route = TourState.LIBRARY,
                        body = "Get started brings your own library back. Invite people from Users; each gets their own library, progress and theme.",
                    ),
                )
            }
        }
    }


    // Open the screen the step belongs to (ShioriRoot follows this).
    val content = if (TourState.step == 0) null else steps.getOrNull(TourState.step - 1)
    LaunchedEffect(content) { content?.route?.let { TourState.route = it } }

    // Back closes the tour rather than the app.
    HubBackHandler { onClose() }

    TourWindow(
        steps = steps,
        step = TourState.step,
        onStep = { TourState.step = it },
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
                painter = painterResource(Res.drawable.renzo_login_banner),
                contentDescription = "Renzo Shiori",
                modifier = Modifier.height(44.dp),
            )
            Text(
                "Welcome${user.username.takeIf { it.isNotBlank() }?.let { ", $it" } ?: ""}!",
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = RenzoColors.Foreground,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 20.dp),
            )
            Text(
                "Your self-hosted library for manga, manhwa & manhua. This tour opens every page " +
                    "and shows what each button does, using example series. Your own library is hidden " +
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
