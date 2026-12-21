package top.levitatemedia.renzo.hub

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import app.renzoshiori.client.ShioriRoot
import top.levitatemedia.renzo.hub.core.HubForeground
import top.levitatemedia.renzo.hub.core.HubLinks
import top.levitatemedia.renzo.hub.core.HubSession
import top.levitatemedia.renzo.hub.core.HubTarget
import top.levitatemedia.renzo.hub.notify.AndroidReleasePlatform
import top.levitatemedia.renzo.hub.core.notify.ReleaseAlerts
import top.levitatemedia.renzo.hub.notify.ReleaseNotifications
import top.levitatemedia.renzo.tv.RenzoHost
import top.levitatemedia.renzo.tv.RenzoRoot

/**
 * The Hub's single entry point, for phones and TV both.
 *
 * One activity hosts both halves, so "Switch to <app>" is a recomposition
 * rather than a task-stack change, and the TV leanback entry can bypass the
 * picker entirely.
 */
/**
 * How long the Hub must be in the background before returning to it counts as
 * a fresh start rather than a glance away. Uses elapsedRealtime, so it keeps
 * counting while the device is asleep.
 */
private const val SLEEP_THRESHOLD_MS = 5 * 60 * 1000L

/** Back presses closer than this are one double/triple tap, not a new intent. */
private const val QUICK_BACK_MS = 600L

class HubActivity : ComponentActivity() {
    private var renzoHost: RenzoHost? = null

    /**
     * Android 13+ notification permission, asked when a release toggle is
     * switched on. Granted, the background checks are next: without them the
     * notifications only come while the app is open.
     */
    private val notifyPermission =
        registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) ReleaseAlerts.askBackgroundOnce()
        }

    private val askNotify: () -> Unit = {
        if (android.os.Build.VERSION.SDK_INT >= 33) notifyPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun renzoHost(): RenzoHost =
        renzoHost ?: RenzoHost(this).also { renzoHost = it }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Draw behind the transparent system bars; each half pads its own
        // content by the insets. Keeps the clock/notification bar visible with
        // the app's background showing through.
        WindowCompat.setDecorFitsSystemWindows(window, false)
        AndroidReleasePlatform.permissionAsker = askNotify
        openFromIntent(intent)
        // Lowest-priority Back (registered before any screen's BackHandler):
        // reached only when no screen took it, i.e. at a half's home or the
        // picker. A fast second press that lands here after the first popped a
        // screen is swallowed instead of leaving the app.
        // shortcut: timed off KEYCODE_BACK (remotes, 3-button nav); gesture Back sends no key, upgrade if double swipes exit.
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (quickBack) return
                isEnabled = false
                onBackPressedDispatcher.onBackPressed()
                isEnabled = true
            }
        })
        // Downloads left queued (the app or its service was killed mid-batch)
        // start again with the app; nothing else restarted them (review
        // finding 15). From the Activity: a foreground service may not be
        // started from a background process start on Android 12+.
        // First, off the main thread: a restored install lists downloads whose
        // files never came back; forget those so they can be saved again
        // (finding 65). Before the queue starts, as the manifest has no lock.
        Thread {
            runCatching { top.levitatemedia.renzo.hub.core.offline.OfflineStore(applicationContext).pruneLost() }
            if (!top.levitatemedia.renzo.hub.core.offline.DownloadQueue().isEmpty())
                runCatching { top.levitatemedia.renzo.hub.core.offline.HubDownloads.start() }
        }.start()

        setContent {
            // The picker is shown every time the app comes to the foreground,
            // not just on a cold start. Deliberately `remember` rather than
            // `rememberSaveable`: the choice must not be restored from saved
            // instance state either, or a system-killed process would come back
            // straight into a half instead of the picker.
            var target by remember { mutableStateOf<HubTarget?>(null) }

            val choose: (HubTarget) -> Unit = { picked -> target = picked }

            // A tapped release notification opens its half straight away; the
            // half itself opens the series once it is signed in (HubLinks).
            LaunchedEffect(Unit) {
                HubLinks.pending.collect { link -> if (link != null) target = link.target }
            }

            // The picker comes back when the app has been AWAY for a while —
            // not every time it is brought forward. Glancing at another app and
            // returning should land you where you were; coming back to it the
            // next day should not silently resume a stale session.
            //
            // Driven off ON_STOP/ON_START, because being brought forward has no
            // event of its own that distinguishes it from a first launch. A
            // killed process shows the picker regardless, since `target` is
            // plain `remember`.
            val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
            DisposableEffect(owner) {
                var stoppedAt = 0L
                val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                    when (event) {
                        androidx.lifecycle.Lifecycle.Event.ON_STOP -> {
                            // A rotation, or a launched SAF picker / OAuth page /
                            // speech recogniser, is not the user leaving.
                            stoppedAt = when {
                                isChangingConfigurations -> 0L
                                HubForeground.consumeSuppression() -> 0L
                                else -> android.os.SystemClock.elapsedRealtime()
                            }
                        }
                        androidx.lifecycle.Lifecycle.Event.ON_START -> {
                            if (stoppedAt == 0L) return@LifecycleEventObserver
                            val away = android.os.SystemClock.elapsedRealtime() - stoppedAt
                            stoppedAt = 0L
                            // Not when a notification brought the app back:
                            // that already says where to go.
                            if (away >= SLEEP_THRESHOLD_MS && HubLinks.pending.value == null) target = null
                        }
                        else -> Unit
                    }
                }
                owner.lifecycle.addObserver(observer)
                onDispose { owner.lifecycle.removeObserver(observer) }
            }

            LaunchedEffect(target) { target?.let { HubSession.setActive(it) } }

            TvResolutionNormalized {
                when (target) {
                    null -> HubPicker(onPick = choose)

                    HubTarget.Renzo -> RenzoRoot(
                        host = renzoHost(),
                        onSwitchApp = { choose(HubTarget.Shiori) },
                        // The URL and login gates keep an escape hatch: a wrong
                        // address or a one-service household must never be stuck
                        // in the other half's sign-in.
                        onBackToPicker = { target = null },
                    )

                    HubTarget.Shiori -> ShioriRoot(
                        onSwitchApp = { choose(HubTarget.Renzo) },
                        onBackToPicker = { target = null },
                    )
                }
                top.levitatemedia.renzo.hub.core.update.HubUpdatePrompt(
                    remember { AndroidUpdater.forApp(applicationContext) },
                )
            }
        }
    }

    /** singleTask: a second `am start` reuses this instance. */
    private var lastBackUp = 0L
    private var quickBack = false

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.keyCode == android.view.KeyEvent.KEYCODE_BACK && event.action == android.view.KeyEvent.ACTION_UP) {
            val now = android.os.SystemClock.uptimeMillis()
            quickBack = now - lastBackUp < QUICK_BACK_MS
            lastBackUp = now
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        renzoHost?.onNewIntent(this, intent)
        openFromIntent(intent)
    }

    override fun onDestroy() {
        if (AndroidReleasePlatform.permissionAsker === askNotify) AndroidReleasePlatform.permissionAsker = null
        super.onDestroy()
    }

    /** A release notification's tap: queue its series for the half that owns it. */
    private fun openFromIntent(intent: Intent?) {
        if (intent?.action != ReleaseNotifications.ACTION_OPEN) return
        val target = intent.getStringExtra(ReleaseNotifications.EXTRA_TARGET)
            ?.let { name -> HubTarget.entries.firstOrNull { it.name == name } } ?: return
        val id = intent.getStringExtra(ReleaseNotifications.EXTRA_ID) ?: return
        HubLinks.open(HubLinks.Open(target, id))
        // Acted on once: the same Intent object is handed back by getIntent().
        intent.action = Intent.ACTION_MAIN
    }
}

@Composable
private fun HubPicker(onPick: (HubTarget) -> Unit) {
    PickerScreen(onPick = onPick)
}

/**
 * One TV layout for every panel resolution (user direction 2026-08-21).
 *
 * The whole TV app was designed against the ~540dp of height a 1080p set
 * reports at xhdpi. Panels and boxes disagree on density: a 4K set that
 * reports a LOWER density hands the same layout 1080dp and everything renders
 * half-size and dense. Scaling by `panelHeightDp / TV_DESIGN_HEIGHT_DP` makes
 * a 2K or 4K panel draw the identical apparent UI a 1080p set gets. It scales
 * BOTH ways: the design height (620) is above a 1080p set's ~540dp, so a
 * standard set is SHRUNK to ≈0.87× (see TV_DESIGN_HEIGHT_DP), within TvScale's
 * 0.6–4× clamp. Phones never get here — the scaling is TV-only.
 */
@Composable
private fun TvResolutionNormalized(content: @Composable () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val isTv = remember(context) { top.levitatemedia.renzo.hub.core.isTvDevice(context) }
    if (isTv) {
        top.levitatemedia.renzo.hub.core.TvScale(
            designHeightDp = TV_DESIGN_HEIGHT_DP,
        ) {
            TvDpadContained(content)
        }
    } else {
        content()
    }
}

/**
 * Keep D-pad focus ON the screen (user report 2026-08-21: "focus goes off
 * screen and it's hard to get back").
 *
 * When Compose finds no focus candidate in the pressed direction, the
 * UNHANDLED key event falls through to Android's View-level focus search —
 * which scans the whole hierarchy, including composed-but-offscreen
 * content, and teleports focus somewhere invisible. This root handler runs
 * AFTER children (onKeyEvent, not preview — text fields keep their arrow
 * keys), performs the Compose focus move itself, and consumes the event
 * either way: a direction with nothing on screen simply does nothing.
 */
@Composable
private fun TvDpadContained(content: @Composable () -> Unit) {
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    androidx.compose.foundation.layout.Box(
        androidx.compose.ui.Modifier.onKeyEvent { event ->
            if (event.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onKeyEvent false
            val direction = when (event.key) {
                androidx.compose.ui.input.key.Key.DirectionUp -> androidx.compose.ui.focus.FocusDirection.Up
                androidx.compose.ui.input.key.Key.DirectionDown -> androidx.compose.ui.focus.FocusDirection.Down
                androidx.compose.ui.input.key.Key.DirectionLeft -> androidx.compose.ui.focus.FocusDirection.Left
                androidx.compose.ui.input.key.Key.DirectionRight -> androidx.compose.ui.focus.FocusDirection.Right
                else -> return@onKeyEvent false
            }
            focusManager.moveFocus(direction)
            true
        },
    ) {
        content()
    }
}

/**
 * The dp height the TV UI is designed against. A standard 1080p set reports
 * ~540dp, so values ABOVE 540 shrink the whole TV UI (scale = 540/design),
 * handing every row more room: 620 ≈ 0.87× — per user feedback (2026-08-21)
 * that the 1:1 layout rendered too LARGE and crowded the panel. Higher-dp
 * 2K/4K panels still normalize onto the same apparent size.
 */
private const val TV_DESIGN_HEIGHT_DP = 620
