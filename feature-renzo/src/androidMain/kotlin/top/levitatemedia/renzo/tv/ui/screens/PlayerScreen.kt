@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package top.levitatemedia.renzo.tv.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.focusable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.media3.common.TrackSelectionOverride
import coil3.compose.AsyncImage
import top.levitatemedia.renzo.hub.core.offline.AssetRole as OfflineAssetRole
import top.levitatemedia.renzo.hub.core.offline.uriOf
import top.levitatemedia.renzo.tv.offline.episodeKey
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.levitatemedia.renzo.tv.AppServices
import top.levitatemedia.renzo.tv.api.ApiError
import top.levitatemedia.renzo.tv.api.ResolvedStream
import top.levitatemedia.renzo.tv.ui.components.PillButton
import top.levitatemedia.renzo.tv.ui.components.focusRing
import top.levitatemedia.renzo.tv.ui.components.tvClickable
import top.levitatemedia.renzo.tv.ui.theme.RenzoColors
import top.levitatemedia.renzo.hub.core.isServerOrigin

/**
 * Seek to a restored position, clamped against THIS file's duration.
 *
 * A point past the end silently fires `ended`, which marks the episode watched
 * and auto-advances — so a stale or mismatched position would skip an episode
 * the user never saw.
 */
private fun seekToResume(p: androidx.media3.exoplayer.ExoPlayer, ms: Long) {
    if (ms <= 0L) return
    val dur = p.duration.takeIf { it != androidx.media3.common.C.TIME_UNSET } ?: 0L
    if (dur > 0L && ms > dur - RESUME_TAIL_MS) return
    p.seekTo(ms)
}

/** Ignore a resume this far into the episode — it is just noise. */
private const val RESUME_MIN_MS = 15_000L

/** ...and this close to the end, start over instead of landing on the credits. */
private const val RESUME_TAIL_MS = 60_000L

/**
 * The playback screen. Safety-critical parts, per the server catalog:
 *
 *  - /play blocks up to ~45s server-side (debrid resolve) → full-screen
 *    "Resolving stream…" state; ApiClient's 75s read timeout covers it.
 *  - The fsa_session cookie is attached ONLY to requests whose host matches
 *    the user's server (local /files + caption tracks). Debrid CDN hosts
 *    NEVER see it (session-token leak).
 *  - STATE_ENDED → markWatched once (server scrobbles trackers) → 8s
 *    auto-next countdown when upNext != null, else exit. Account › Playback
 *    can turn Autoplay off (stay on the ended episode) or skip the countdown.
 *  - ep+1 is prefetched fire-and-forget once playback starts to warm the
 *    server's cache so auto-next is instant.
 *  - Fatal player errors (expired debrid links) re-resolve a fresh link and
 *    rebuild the player, resuming near the last position.
 *
 * onSwitchEpisode replaces this screen with the same composable + a new ep;
 * key(titleId, ep) guarantees a full state reset (fresh resolve, fresh player).
 */
@Composable
fun PlayerScreen(
    app: AppServices,
    titleId: Int,
    ep: Int,
    titleName: String,
    onExit: () -> Unit,
    onSwitchEpisode: (Int) -> Unit,
    @Suppress("UNUSED_PARAMETER") onSwitchTitle: (Int, Int, String) -> Unit, // reserved for franchise auto-advance
) {
    // Speed carries over from one episode to the next, as on the desktop
    // player (BuiltInPlayerScreen hoists it above its own per-episode key).
    var rate by remember { mutableStateOf(1f) }
    // Fully qualified to avoid clashing with the KeyEvent.key extension import.
    // key() guarantees a FULL state reset when the episode (or title) changes:
    // fresh resolve, fresh ExoPlayer, fresh overlay state.
    androidx.compose.runtime.key(titleId, ep) {
        PlayerContent(app, titleId, ep, titleName, onExit, onSwitchEpisode, rate, setRate = { rate = it })
    }
}

@Composable
private fun PlayerContent(
    app: AppServices,
    titleId: Int,
    ep: Int,
    titleName: String,
    onExit: () -> Unit,
    onSwitchEpisode: (Int) -> Unit,
    rate: Float,
    setRate: (Float) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Phones/tablets: lock to landscape and hide the system bars while the
    // player is up (web parity: fullscreen-landscape when watching). On TV
    // both are no-ops — always landscape, no bars.
    DisposableEffect(Unit) {
        val act = context as? android.app.Activity
        val prevOrientation = act?.requestedOrientation
        act?.requestedOrientation =
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        val controller = act?.window?.let {
            androidx.core.view.WindowCompat.getInsetsController(it, it.decorView)
        }
        controller?.systemBarsBehavior =
            androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        onDispose {
            act?.requestedOrientation = prevOrientation
                ?: android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            controller?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        }
    }

    // --- state ------------------------------------------------------------
    var attempt by remember { mutableStateOf(0) }                 // bump = re-resolve + rebuild
    var stream by remember { mutableStateOf<ResolvedStream?>(null) }
    var fatalError by remember { mutableStateOf<String?>(null) }  // resolve or mid-play fatal

    var player by remember { mutableStateOf<ExoPlayer?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var positionMs by remember { mutableStateOf(0L) }
    var durationMs by remember { mutableStateOf(0L) }
    // Carries position across an in-session error rebuild, AND seeds from the
    // position persisted the last time this episode was open.
    val resumeKey = remember(titleId, ep) { episodeKey(titleId, ep) }
    var resumeMs by remember { mutableStateOf(0L) }

    /**
     * Saves are suppressed until a resume READ has completed.
     *
     * Otherwise a failed GET starts playback at 0, the 10s tick posts a
     * from-zero position, and the server's under-15s rule deletes the real
     * saved point — losing exactly what we were trying to restore.
     */
    var resumeLoaded by remember { mutableStateOf(false) }

    /** Set at the first STATE_READY, where the restore seek happens. */
    var readyOnce by remember { mutableStateOf(false) }

    // Server-owned so the position follows you between phone, TV and the web
    // player. The local copy is the offline fallback, not the source of truth.
    //
    // The player is built without waiting for this read, so the two race: a
    // download or a quick stream reached READY first, found no position, and
    // started from 0:00 — the server's point arrived afterwards and was never
    // applied. Seed the local copy at once, and if READY has already been and
    // gone, apply the server's point late, unless the viewer has moved on.
    LaunchedEffect(titleId, ep) {
        val local = app.prefs.resumePositionMs(resumeKey)
        if (!readyOnce) resumeMs = local
        // "The server has no point" and "the read failed" are different: the
        // first means it was cleared or finished elsewhere and wins over this
        // device's copy; only a failed read falls back to the local one
        // (CR-5, as the desktop player's resumeReadOk already does).
        val points = runCatching { app.repo.resumePoints(titleId) }.getOrNull()
        val target = if (points != null) points[ep.toString()]?.positionMs ?: 0L else local
        val p = player
        if (readyOnce && p != null) {
            val started = if (local > 0L) local else 0L
            if (target > 0L && target != started &&
                kotlin.math.abs(p.currentPosition - started) < RESUME_MIN_MS
            ) {
                seekToResume(p, target)
            }
        } else {
            resumeMs = target
        }
        resumeLoaded = true
    }
    val endedHandled = remember { mutableStateOf(false) }
    val prefetched = remember { mutableStateOf(false) }

    // Available text tracks (embedded MKV + sideloaded server subs). Selection
    // is by EXACT track group (TrackSelectionOverride) — language-string
    // matching broke on en/eng mismatches and label fallbacks (reported CC bug).
    var textGroups by remember { mutableStateOf(listOf<Tracks.Group>()) }
    var ccIndex by remember { mutableStateOf(-1) }   // -1 = off; else index into textGroups
    val ccInitialized = remember { mutableStateOf(false) }

    // Audio tracks (dual-audio releases carry a Japanese and an English one),
    // picked by exact group like the CC tracks above. -1 = nothing selected yet.
    var audioGroups by remember { mutableStateOf(listOf<Tracks.Group>()) }
    var audioIndex by remember { mutableStateOf(-1) }

    // The open picker menu (desktop PlayerStage's StageMenu): null = closed.
    var menu by remember { mutableStateOf<PlayerMenu?>(null) }

    // Seek-bar scrubbing: non-null while the user is choosing a position.
    var scrubMs by remember { mutableStateOf<Long?>(null) }

    var controlsVisible by remember { mutableStateOf(true) }
    // Last double-tap seek: direction + a counter so repeats restart the badge.
    var tapSeek by remember { mutableStateOf<Pair<Boolean, Int>?>(null) }
    var pokeCount by remember { mutableStateOf(0) }               // resets the 4s auto-hide timer

    var upNextEp by remember { mutableStateOf<Int?>(null) }
    var countdown by remember { mutableStateOf(8) }

    val server = remember { app.prefs.serverUrl }

    val rootFocus = remember { FocusRequester() }
    val playFocus = remember { FocusRequester() }
    val cancelFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }

    // --- helpers (declared before any lambda captures them) ---------------
    fun poke() {
        pokeCount++
        controlsVisible = true
    }

    fun applyTextSelection(p: Player, group: Tracks.Group?) {
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().apply {
            clearOverridesOfType(C.TRACK_TYPE_TEXT)
            if (group == null) {
                setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            } else {
                setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                addOverride(TrackSelectionOverride(group.mediaTrackGroup, 0))
            }
        }.build()
    }

    fun selectAudio(index: Int) {
        val p = player ?: return
        val g = audioGroups.getOrNull(index) ?: return
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .addOverride(TrackSelectionOverride(g.mediaTrackGroup, (0 until g.length).toList()))
            .build()
        audioIndex = index
    }

    fun ccLabel(): String {
        val f = textGroups.getOrNull(ccIndex)?.getTrackFormat(0) ?: return "Off"
        return f.label ?: f.language?.uppercase() ?: "CC"
    }

    fun togglePlay() {
        val p = player ?: return
        if (p.playbackState == Player.STATE_ENDED) {
            // Replay after a cancelled auto-next: restart, let ended flow re-run.
            endedHandled.value = false
            p.seekTo(0)
            p.play()
        } else if (p.isPlaying) p.pause() else p.play()
    }

    fun seekBy(deltaMs: Long) {
        val p = player ?: return
        val dur = p.duration.takeIf { it != C.TIME_UNSET } ?: Long.MAX_VALUE
        p.seekTo((p.currentPosition + deltaMs).coerceIn(0L, dur))
    }

    fun cycleSubtitles() {
        val p = player ?: return
        if (textGroups.isEmpty()) return
        // Each available track → Off, wrapping.
        val next = if (ccIndex + 1 >= textGroups.size) -1 else ccIndex + 1
        ccIndex = next
        val g = textGroups.getOrNull(next)
        app.prefs.ccLang = g?.getTrackFormat(0)?.language?.let(::normLang) ?: "off"
        applyTextSelection(p, g)
    }

    // Downloaded on this device? Then there is nothing to resolve: skip the
    // play endpoint entirely, which also means playback works with no network
    // and without burning a debrid link.
    val offlineItem = remember(titleId, ep) {
        app.offline.item(episodeKey(titleId, ep))?.takeIf { it.complete }
    }

    // --- resolve the stream (blocks server-side up to ~45s) ----------------
    LaunchedEffect(attempt) {
        fatalError = null
        stream = null
        if (offlineItem != null) return@LaunchedEffect
        try {
            stream = app.repo.play(titleId, ep)
        } catch (e: ApiError) {
            fatalError = when (e.status) {
                402 -> "Connect a debrid service in the web app first"
                401 -> "Session expired — sign in again from the home screen"
                0 -> "Can't reach your Renzo server"
                else -> e.message ?: "Playback failed"
            }
        } catch (e: Exception) {
            fatalError = e.message ?: "Playback failed"
        }
    }

    // --- build / release the player per resolved stream --------------------
    DisposableEffect(stream, offlineItem) {
        val s = stream
        var built: ExoPlayer? = null

        /**
         * Track preferences + the listener that drives everything outside the
         * surface: play/pause state, the CC picker, marking watched, auto-next.
         *
         * Shared by both branches deliberately — when the offline branch built
         * its own bare player it had none of this, so a downloaded episode
         * never marked itself watched, never auto-advanced, and left the
         * transport controls inert.
         *
         * [offline] suppresses the two things that only make sense with a
         * server in reach: prefetching the next episode, and blaming a failure
         * on an expired debrid link.
         */
        fun configure(p: ExoPlayer, offline: Boolean) {
            // Initial preference by language; onTracksChanged then syncs the UI
            // to what actually got selected (or forces the closest track).
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().apply {
                val pref = app.prefs.ccLang
                if (pref == "off") setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                else setPreferredTextLanguage(pref)
            }.build()

            p.addListener(object : Player.Listener {
                override fun onIsPlayingChanged(playing: Boolean) {
                    isPlaying = playing
                }

                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_READY) {
                        // Restore here, not at prepare(): duration is unknown
                        // until the media is ready, so an earlier seek cannot be
                        // clamped and may land past the end.
                        if (resumeMs > 0L) {
                            seekToResume(p, resumeMs)
                            resumeMs = 0L
                        }
                        readyOnce = true
                        if (!offline && !prefetched.value) {
                            // Warm the server's cache so auto-next is instant.
                            prefetched.value = true
                            scope.launch {
                                try { app.repo.play(titleId, ep + 1) } catch (_: Exception) {}
                            }
                        }
                    }
                    if (state == Player.STATE_ENDED && !endedHandled.value) {
                        // markWatched below clears the server-side point too.
                        app.prefs.clearResumePosition(resumeKey)
                        endedHandled.value = true
                        scope.launch {
                            val next = try {
                                app.repo.markWatched(titleId, ep).upNext
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                // Leaving the player mid-request: rethrown, or
                                // the null below navigated away a second time
                                // (review finding 119).
                                throw e
                            } catch (e: Exception) {
                                // Couldn't reach the server: kept for later
                                // instead of lost (finding 59).
                                if (e is java.io.IOException) app.prefs.queueWatched(titleId, ep)
                                null
                            }
                            when {
                                next == null -> onExit()
                                // The web's Autoplay off: stay on the ended episode.
                                !app.prefs.autoplayNext -> controlsVisible = true
                                // Only after /watched has answered: this screen's
                                // scope ends with the episode and would cancel it.
                                app.prefs.playNextImmediately -> onSwitchEpisode(next)
                                else -> {
                                    controlsVisible = false
                                    countdown = 8
                                    upNextEp = next
                                }
                            }
                        }
                    }
                }

                override fun onTracksChanged(tracks: Tracks) {
                    val audio = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO && it.length > 0 }
                    audioGroups = audio
                    audioIndex = audio.indexOfFirst { it.isSelected }
                    val groups = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT && it.length > 0 }
                    textGroups = groups
                    if (ccInitialized.value || groups.isEmpty()) {
                        // Keep the UI honest if groups shuffle: re-find our pick.
                        if (ccIndex >= groups.size) ccIndex = groups.indexOfFirst { it.isSelected }
                        return
                    }
                    ccInitialized.value = true
                    if (app.prefs.ccLang == "off") { ccIndex = -1; return }
                    val selected = groups.indexOfFirst { it.isSelected }
                    if (selected >= 0) { ccIndex = selected; return }
                    // Preferred-language matching found nothing (en vs eng vs
                    // label-only tracks) — force the closest track: exact
                    // normalized language, else the FIRST track. Subs on beats
                    // silently missing (the reported "CC isn't working").
                    val want = normLang(app.prefs.ccLang)
                    val idx = groups.indexOfFirst { normLang(it.getTrackFormat(0).language) == want }
                        .let { if (it >= 0) it else 0 }
                    ccIndex = idx
                    applyTextSelection(p, groups[idx])
                }

                override fun onPlayerError(error: PlaybackException) {
                    built?.let { resumeMs = it.currentPosition }
                    fatalError = if (offline) {
                        "This download can't be played — it may be incomplete."
                    } else {
                        // Debrid links expire — Try again re-resolves a fresh
                        // link and rebuilds from here.
                        "Playback failed — the stream link may have expired"
                    }
                }
            })
        }

        if (offlineItem != null) {
            val videoUri = app.offline
                .assetsOf(offlineItem.itemKey, OfflineAssetRole.VIDEO)
                .firstOrNull()
                ?.let { app.offline.uriOf(it) }
            if (videoUri == null) {
                fatalError = "This download is missing its video file."
            } else {
                val subs = app.offline
                    .assetsOf(offlineItem.itemKey, OfflineAssetRole.SUBTITLE)
                    .mapNotNull { asset ->
                        app.offline.uriOf(asset)?.let { uri ->
                            MediaItem.SubtitleConfiguration.Builder(uri)
                                .setMimeType(MimeTypes.TEXT_VTT)
                                .setLanguage(asset.label ?: "und")
                                .setLabel(asset.label ?: "Subtitles")
                                .build()
                        }
                    }
                // No cookie-scoped data source and no OkHttp: these are local
                // file/content URIs, so ExoPlayer's default sources apply.
                val p = ExoPlayer.Builder(context).build()
                configure(p, offline = true)
                p.setMediaItem(
                    MediaItem.Builder().setUri(videoUri).setSubtitleConfigurations(subs).build(),
                )
                p.playWhenReady = true
                p.prepare()
                built = p
                player = p
            }
        } else if (s != null) {
            // Cookie-scoped data source: fsa_session ONLY when the request is
            // to the user's server, by origin (local files + caption tracks).
            // Debrid CDN hosts must never receive it, and the client's
            // credentialGuard keeps redirects from carrying it on.
            val upstream = OkHttpDataSource.Factory(app.client.http)
            val cookieAware = ResolvingDataSource.Factory(upstream) { spec ->
                val cookie = app.client.cookieHeader()
                if (cookie != null && isServerOrigin(spec.uri.toString(), server)) {
                    spec.withAdditionalHeaders(mapOf("Cookie" to cookie))
                } else spec
            }

            val subtitleConfigs = s.subtitles.map { sub ->
                MediaItem.SubtitleConfiguration.Builder(Uri.parse(app.repo.captionUrl(sub.id)))
                    .setMimeType(MimeTypes.TEXT_VTT)
                    .setLanguage(sub.lang)
                    .setLabel(sub.label.ifBlank { sub.lang })
                    .build()
            }
            val mediaItem = MediaItem.Builder()
                .setUri(Uri.parse(app.client.absolute(s.url)))
                .setSubtitleConfigurations(subtitleConfigs)
                .build()

            val p = ExoPlayer.Builder(context)
                .setMediaSourceFactory(DefaultMediaSourceFactory(cookieAware))
                .build()
            configure(p, offline = false)

            p.setMediaItem(mediaItem)
            p.playWhenReady = true
            p.prepare()
            built = p
            player = p
        }
        onDispose {
            built?.let { pl ->
                val pos = pl.currentPosition
                val dur = pl.duration.takeIf { it != C.TIME_UNSET } ?: 0L
                // Only worth resuming from somewhere in the middle: a few
                // seconds in is noise, and near the end the next launch should
                // start the episode over rather than land on the credits.
                if (resumeLoaded && pos > RESUME_MIN_MS && (dur <= 0L || dur - pos > RESUME_TAIL_MS)) {
                    app.prefs.setResumePosition(resumeKey, pos)
                    scope.launch { runCatching { app.repo.saveResume(titleId, ep, pos, dur) } }
                } else if (resumeLoaded) {
                    app.prefs.clearResumePosition(resumeKey)
                }
                pl.release()
            }
            if (player === built) player = null
        }
    }

    // Nothing to resolve for a saved episode: stream stays null by design, so
    // "still resolving" must not be read off stream alone — that kept the
    // opaque Resolving pane over the playing download and ate every key.
    val resolving = stream == null && offlineItem == null

    // Playback speed (carried across episodes by PlayerScreen).
    LaunchedEffect(player, rate) { player?.setPlaybackSpeed(rate) }

    // A menu belongs to the visible overlay; hiding the overlay closes it.
    LaunchedEffect(controlsVisible) { if (!controlsVisible) menu = null }

    // --- position polling (500ms) while the overlay is visible -------------
    LaunchedEffect(player, controlsVisible) {
        val p = player ?: return@LaunchedEffect
        while (controlsVisible) {
            positionMs = p.currentPosition
            durationMs = p.duration.takeIf { it != C.TIME_UNSET } ?: 0L
            delay(500)
        }
    }

    // --- persist the resume point while playing -----------------------------
    // onDispose covers backing out and switching episodes; this covers the
    // process being killed mid-episode, which is the common case on a phone.
    LaunchedEffect(player, isPlaying, resumeLoaded) {
        val p = player ?: return@LaunchedEffect
        if (!resumeLoaded) return@LaunchedEffect
        while (isPlaying) {
            delay(10_000)
            val pos = p.currentPosition
            val dur = p.duration.takeIf { it != C.TIME_UNSET } ?: 0L
            if (pos > RESUME_MIN_MS && (dur <= 0L || dur - pos > RESUME_TAIL_MS)) {
                app.prefs.setResumePosition(resumeKey, pos)
                // The server enforces the same thresholds and is authoritative;
                // posting freely is safe. Failure is fine — the local copy still
                // resumes this device, which is what offline playback needs.
                runCatching { app.repo.saveResume(titleId, ep, pos, dur) }
            }
        }
    }

    // --- auto-hide 4s after the last interaction, only while playing -------
    LaunchedEffect(controlsVisible, pokeCount, isPlaying, menu) {
        if (controlsVisible && isPlaying && menu == null) {
            delay(4000)
            controlsVisible = false
        }
    }

    // --- auto-next countdown ------------------------------------------------
    LaunchedEffect(upNextEp) {
        val next = upNextEp ?: return@LaunchedEffect
        for (i in 8 downTo 1) {
            countdown = i
            delay(1000)
        }
        onSwitchEpisode(next)
    }

    // --- focus routing -------------------------------------------------------
    LaunchedEffect(controlsVisible, player, upNextEp, fatalError, menu) {
        runCatching {
            when {
                upNextEp != null -> cancelFocus.requestFocus()
                fatalError != null -> retryFocus.requestFocus()
                menu != null -> Unit // the open menu focuses its own selected row
                player != null && controlsVisible -> playFocus.requestFocus()
                else -> rootFocus.requestFocus()
            }
        }
    }

    // Back: visible overlay → hide it; otherwise leave the player. Declared
    // here (innermost) so it wins over MainActivity's stack-popping handler.
    BackHandler(enabled = true) {
        when {
            scrubMs != null -> scrubMs = null // abandon the scrub, keep playing
            menu != null -> menu = null
            upNextEp != null -> { upNextEp = null; onExit() }
            player != null && controlsVisible -> controlsVisible = false
            else -> onExit()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocus)
            .onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val k = ev.key
                when {
                    // Let BackHandler own Back; don't wake the overlay for it.
                    k == Key.Back || k == Key.Escape -> false
                    // Panes/countdown have their own focused buttons.
                    fatalError != null || resolving || upNextEp != null -> false
                    k == Key.MediaPlayPause || k == Key.MediaPlay || k == Key.MediaPause -> {
                        togglePlay(); poke(); true
                    }
                    !controlsVisible &&
                        (k == Key.DirectionCenter || k == Key.Enter || k == Key.NumPadEnter) -> {
                        // Hidden overlay: center = play/pause, web-player style.
                        togglePlay(); poke(); true
                    }
                    !controlsVisible -> { poke(); false }
                    else -> { poke(); false }
                }
            }
            // Touch. Until this existed only a key press could bring the overlay
            // back, so on a phone it auto-hid 4s after playback started and was
            // gone for good. Any touch wakes it and restarts the hide timer (web
            // #watchStage onTouchStart={showControls}); a tap on bare video while
            // it is up hides it again, or closes an open menu. Buttons, the seek
            // bar and menu rows consume their own taps and drags, so those never
            // reach the hide branch. Seen first in the Initial pass so a child
            // can't hide the wake-up. PlayerView is not in the way: useController
            // = false makes it non-clickable, so it never claims the touch.
            // Double tap on bare video seeks 10s: left half back, right half
            // forward (phones; YouTube-style). A first tap on a hidden overlay
            // therefore waits out the double-tap timeout before showing it, so
            // the second tap can't land on a button the first one revealed.
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val wasVisible = controlsVisible
                    if (wasVisible) poke()
                    val up = waitForUpOrCancellation()
                    if (up == null || (up.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                        if (!wasVisible) poke() // a drag or a button press still wakes it
                        return@awaitEachGesture
                    }
                    val down2 = withTimeoutOrNull(viewConfiguration.doubleTapTimeoutMillis) {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    }
                    if (down2 == null) {
                        when {
                            !wasVisible -> poke()
                            menu != null -> menu = null
                            else -> controlsVisible = false
                        }
                        return@awaitEachGesture
                    }
                    val up2 = waitForUpOrCancellation() ?: return@awaitEachGesture
                    if (player == null || fatalError != null || resolving || upNextEp != null) return@awaitEachGesture
                    val forward = up2.position.x > size.width / 2
                    seekBy(if (forward) 10_000 else -10_000)
                    tapSeek = forward to (tapSeek?.second ?: 0) + 1
                }
            }
            .focusable(),
    ) {
        if (player != null) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        keepScreenOn = true
                        setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
                        setBackgroundColor(android.graphics.Color.BLACK)
                    }
                },
                update = { view -> view.player = player },
                modifier = Modifier.fillMaxSize(),
            )
            // Demo (store-listing) build only: a decoded video frame is
            // copyrighted content too, so the surface is covered while the
            // real playback keeps running underneath. null in debug/release.
            top.levitatemedia.renzo.tv.demo.DemoMode.videoCoverAsset?.let { cover ->
                AsyncImage(
                    model = cover,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        when {
            fatalError != null -> ErrorPane(
                titleName = titleName,
                ep = ep,
                message = fatalError ?: "",
                retryFocus = retryFocus,
                onRetry = { attempt++ },
                onBack = onExit,
            )
            resolving -> ResolvingPane(titleName = titleName, ep = ep)
            else -> {
                tapSeek?.let { (forward, n) ->
                    LaunchedEffect(n) { delay(700); tapSeek = null }
                    Text(
                        if (forward) "+10s ››" else "‹‹ −10s",
                        color = RenzoColors.Foreground,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .align(if (forward) Alignment.CenterEnd else Alignment.CenterStart)
                            .padding(horizontal = 56.dp)
                            .background(RenzoColors.OverlayBlack, RoundedCornerShape(999.dp))
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
                if (controlsVisible) {
                    // Top: title context over a soft scrim.
                    Column(
                        Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)),
                            )
                            .padding(horizontal = 40.dp, vertical = 26.dp),
                    ) {
                        // Phones have no remote Back key in reach mid-video.
                        if (!app.isTv) {
                            ControlButton(
                                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDesc = "Back",
                                onClick = onExit,
                                diameter = 40.dp,
                                modifier = Modifier.padding(bottom = 10.dp),
                            )
                        }
                        Text(
                            "$titleName · E$ep",
                            color = RenzoColors.Foreground,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        stream?.filename?.let {
                            Text(
                                it,
                                color = RenzoColors.MutedForeground,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }

                    // Bottom: progress + transport controls.
                    Column(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000))),
                            )
                            .padding(horizontal = 40.dp, vertical = 26.dp),
                    ) {
                        ScrubBar(
                            positionMs = positionMs,
                            durationMs = durationMs,
                            scrubMs = scrubMs,
                            onScrub = { target -> poke(); scrubMs = target },
                            onCommit = {
                                scrubMs?.let { t -> player?.seekTo(t) }
                                scrubMs = null
                                poke()
                            },
                            onCancel = { scrubMs = null },
                            previewUrl = { ms ->
                                val bucket = (ms / 1000 / 10) * 10
                                app.client.absolute("/api/titles/$titleId/preview/$ep?at=$bucket")
                            },
                            cookie = app.client.cookieHeader(),
                        )
                        Spacer(Modifier.height(18.dp))
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ControlButton(
                                icon = Icons.Rounded.Replay10,
                                contentDesc = "Back 10 seconds",
                                onClick = { seekBy(-10_000) },
                            )
                            ControlButton(
                                icon = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDesc = if (isPlaying) "Pause" else "Play",
                                onClick = { togglePlay() },
                                modifier = Modifier.focusRequester(playFocus),
                                diameter = 56.dp,
                            )
                            ControlButton(
                                icon = Icons.Rounded.Forward10,
                                contentDesc = "Forward 10 seconds",
                                onClick = { seekBy(10_000) },
                            )
                            ControlButton(
                                icon = Icons.Rounded.ClosedCaption,
                                contentDesc = "Cycle subtitles",
                                onClick = { cycleSubtitles() },
                                label = ccLabel(),
                            )
                            ControlButton(
                                icon = Icons.Rounded.Speed,
                                contentDesc = "Playback speed",
                                onClick = { menu = if (menu == PlayerMenu.Speed) null else PlayerMenu.Speed },
                                label = rateLabel(rate),
                            )
                            // Desktop: Settings › Audio, listed only with more than one track.
                            if (audioGroups.size > 1) {
                                ControlButton(
                                    icon = Icons.Rounded.Audiotrack,
                                    contentDesc = "Audio",
                                    onClick = { menu = if (menu == PlayerMenu.Audio) null else PlayerMenu.Audio },
                                    label = "Audio",
                                )
                            }
                            ControlButton(
                                icon = Icons.Rounded.SkipNext,
                                contentDesc = "Next episode",
                                onClick = { onSwitchEpisode(ep + 1) },
                                label = "Next",
                            )
                        }
                    }
                }

                if (controlsVisible) {
                    when (menu) {
                        PlayerMenu.Speed -> PlayerMenuCard(
                            title = "Playback speed",
                            labels = RATES.map { r -> if (r == 1f) "Normal" else rateLabel(r) },
                            selected = RATES.indexOf(rate),
                            onPick = { i -> setRate(RATES[i]); menu = null; poke() },
                        )
                        PlayerMenu.Audio -> PlayerMenuCard(
                            title = "Audio",
                            labels = audioGroups.mapIndexed { i, g -> audioTrackName(g, i) },
                            selected = audioIndex,
                            onPick = { i -> selectAudio(i); menu = null; poke() },
                        )
                        null -> Unit
                    }
                }

                upNextEp?.let { next ->
                    UpNextOverlay(
                        next = next,
                        countdown = countdown,
                        cancelFocus = cancelFocus,
                        onPlayNow = { onSwitchEpisode(next) },
                        onCancel = {
                            upNextEp = null
                            controlsVisible = true
                        },
                    )
                }
            }
        }
    }
}

// --- panes & pieces ---------------------------------------------------------

/** The player's picker menus — desktop PlayerStage's StageMenu (Speed; Audio lives under its Settings). */
private enum class PlayerMenu { Speed, Audio }

/** Web player-controls.tsx / desktop PlayerStage RATES, verbatim. */
private val RATES = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

/** Desktop rateLabel: "1x", "1.25x", "0.5x". */
private fun rateLabel(r: Float): String =
    (if (r == r.toInt().toFloat()) r.toInt().toString() else r.toString().trimEnd('0')) + "x"

/** A human name for an audio track: its label, else its language, else "Track n". */
private fun audioTrackName(group: Tracks.Group, index: Int): String {
    val f = group.getTrackFormat(0)
    f.label?.takeIf { it.isNotBlank() }?.let { return it }
    val lang = f.language?.takeIf { it.isNotBlank() && it != "und" }
        ?.let { java.util.Locale.forLanguageTag(it).displayLanguage.takeIf { n -> n.isNotBlank() } ?: it }
    return lang ?: "Track ${index + 1}"
}

/**
 * Desktop PlayerStage MenuCard + MenuRow: a small card above the controls'
 * right end, an uppercase heading, the checked row in the accent with a tick.
 * D-pad: the checked row takes focus on open; Back closes (PlayerContent).
 */
@Composable
private fun PlayerMenuCard(title: String, labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(title) { runCatching { first.requestFocus() } }
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 40.dp, bottom = 150.dp)
                .width(240.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(RenzoColors.Popover.copy(alpha = 0.96f))
                .border(1.dp, RenzoColors.Border, RoundedCornerShape(10.dp))
                .padding(6.dp),
        ) {
            Text(
                title.uppercase(),
                color = RenzoColors.MutedForeground,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.8.sp,
                modifier = Modifier.padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
            )
            val focusIndex = if (selected in labels.indices) selected else 0
            labels.forEachIndexed { i, label ->
                val checked = i == selected
                var focused by remember { mutableStateOf(false) }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .then(if (i == focusIndex) Modifier.focusRequester(first) else Modifier)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (focused) RenzoColors.Accent else Color.Transparent)
                        .tvClickable(onFocused = { focused = it }, onClick = { onPick(i) })
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        label,
                        color = if (checked) RenzoColors.Primary else RenzoColors.Foreground,
                        fontSize = 14.sp,
                        fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (checked) {
                        Image(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            colorFilter = ColorFilter.tint(RenzoColors.Primary),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

/** Full-screen blocking state while the server resolves the stream (up to ~45s). */
@Composable
private fun ResolvingPane(titleName: String, ep: Int) {
    Box(
        Modifier.fillMaxSize().background(RenzoColors.Background),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.widthIn(max = 520.dp).padding(24.dp),
        ) {
            Text(
                titleName,
                color = RenzoColors.Foreground,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text("Episode $ep", color = RenzoColors.MutedForeground, fontSize = 12.sp)
            Spacer(Modifier.height(10.dp))
            Text(
                "Resolving stream…",
                color = RenzoColors.Primary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "Searching sources and preparing playback — this can take up to a minute.",
                color = RenzoColors.MutedForeground,
                fontSize = 11.sp,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun ErrorPane(
    titleName: String,
    ep: Int,
    message: String,
    retryFocus: FocusRequester,
    onRetry: () -> Unit,
    onBack: () -> Unit,
) {
    Box(
        Modifier.fillMaxSize().background(Color(0xE6000000)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.widthIn(max = 560.dp).padding(24.dp),
        ) {
            Text(
                "$titleName · E$ep",
                color = RenzoColors.MutedForeground,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "Playback problem",
                color = RenzoColors.Foreground,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                message,
                color = RenzoColors.MutedForeground,
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton(
                    label = "Try again",
                    onClick = onRetry,
                    modifier = Modifier.focusRequester(retryFocus),
                )
                PillButton(label = "Go back", onClick = onBack, filled = false)
            }
        }
    }
}

/** 8-second auto-next card, bottom-right like the web player. */
@Composable
private fun UpNextOverlay(
    next: Int,
    countdown: Int,
    cancelFocus: FocusRequester,
    onPlayNow: () -> Unit,
    onCancel: () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .align(Alignment.BottomEnd)
                .padding(36.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(RenzoColors.Card, RoundedCornerShape(14.dp))
                .border(1.dp, RenzoColors.Border, RoundedCornerShape(14.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "Up next · E$next",
                color = RenzoColors.Foreground,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text("Playing in ${countdown}s", color = RenzoColors.MutedForeground, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton(label = "Play now", onClick = onPlayNow)
                PillButton(
                    label = "Cancel",
                    onClick = onCancel,
                    filled = false,
                    modifier = Modifier.focusRequester(cancelFocus),
                )
            }
        }
    }
}

/** Round/pill transport button: rose focus ring + subtle scale, web-player look. */
@Composable
private fun ControlButton(
    icon: ImageVector,
    contentDesc: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    diameter: Dp = 46.dp,
    label: String? = null,
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier
            .scale(if (focused) 1.08f else 1f)
            .clip(RoundedCornerShape(999.dp))
            .focusRing(focused, 999.dp)
            .background(
                if (focused) RenzoColors.Secondary else RenzoColors.OverlayBlack,
                RoundedCornerShape(999.dp),
            )
            .tvClickable(onFocused = { focused = it }, onClick = onClick)
            .height(diameter)
            .then(if (label == null) Modifier.width(diameter) else Modifier.padding(horizontal = 16.dp)),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            imageVector = icon,
            contentDescription = contentDesc,
            colorFilter = ColorFilter.tint(RenzoColors.Foreground),
            modifier = Modifier.size(if (diameter >= 56.dp) 28.dp else 22.dp),
        )
        if (label != null) {
            Spacer(Modifier.width(8.dp))
            Text(
                label,
                color = RenzoColors.Foreground,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

private fun fmtTime(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** Normalize language codes for comparison: eng→en, jpn/jap→ja, region stripped. */
private fun normLang(l: String?): String {
    val s = (l ?: "").lowercase().substringBefore('-').substringBefore('_')
    return when (s) {
        "eng" -> "en"
        "jpn", "jap" -> "ja"
        else -> if (s.length > 2) s.take(2) else s
    }
}

/**
 * The seek bar — scrubbable with the D-pad (focus it, Left/Right move the
 * target in 10s steps, Center commits, Back cancels) and with touch (drag or
 * tap). While scrubbing, a preview frame for the target position floats above
 * the bar — served by the server from a local copy of the episode; episodes
 * that only exist as debrid streams simply show the time bubble without an
 * image (the request 404s and Coil renders nothing).
 */
@Composable
private fun ScrubBar(
    positionMs: Long,
    durationMs: Long,
    scrubMs: Long?,
    onScrub: (Long) -> Unit,
    onCommit: () -> Unit,
    onCancel: () -> Unit,
    previewUrl: (Long) -> String,
    cookie: String?,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    var barWidthPx by remember { mutableStateOf(1) }
    var focused by remember { mutableStateOf(false) }
    val shown = scrubMs ?: positionMs
    val frac = if (durationMs > 0) (shown.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    Column(Modifier.fillMaxWidth()) {
        if (scrubMs != null && durationMs > 0) {
            Box(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                Column(
                    Modifier.align(BiasAlignment(frac * 2f - 1f, 0f)),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(previewUrl(scrubMs))
                            // Coil 3 dropped ImageRequest.setHeader — per-request
                            // HTTP headers now go through the network layer.
                            .apply {
                                if (cookie != null) {
                                    httpHeaders(NetworkHeaders.Builder().set("Cookie", cookie).build())
                                }
                            }
                            .build(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .width(200.dp)
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.Black)
                            .border(1.dp, RenzoColors.Border, RoundedCornerShape(8.dp)),
                    )
                    Text(
                        fmtTime(scrubMs),
                        color = RenzoColors.Foreground,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(fmtTime(shown), color = RenzoColors.Foreground, fontSize = 12.sp)
            Spacer(Modifier.width(12.dp))
            Box(
                Modifier
                    .weight(1f)
                    .height(20.dp) // generous touch target; the visual bar is 4dp
                    .onSizeChanged { barWidthPx = it.width.coerceAtLeast(1) }
                    .onFocusChanged { focused = it.isFocused; if (!it.isFocused) onCancel() }
                    .onKeyEvent { ev ->
                        if (durationMs <= 0 || ev.type != KeyEventType.KeyDown) return@onKeyEvent false
                        val cur = scrubMs ?: positionMs
                        when (ev.key) {
                            Key.DirectionLeft -> { onScrub((cur - 10_000).coerceAtLeast(0)); true }
                            Key.DirectionRight -> { onScrub((cur + 10_000).coerceAtMost(durationMs)); true }
                            Key.DirectionCenter, Key.Enter, Key.NumPadEnter ->
                                if (scrubMs != null) { onCommit(); true } else false
                            else -> false
                        }
                    }
                    .focusable()
                    .pointerInput(durationMs) {
                        detectTapGestures { off ->
                            if (durationMs > 0) {
                                onScrub((off.x / barWidthPx.toFloat() * durationMs).toLong().coerceIn(0, durationMs))
                                onCommit()
                            }
                        }
                    }
                    .pointerInput(durationMs) {
                        detectDragGestures(
                            onDragEnd = { onCommit() },
                            onDragCancel = { onCancel() },
                        ) { change, _ ->
                            change.consume()
                            if (durationMs > 0) {
                                onScrub(
                                    (change.position.x / barWidthPx.toFloat() * durationMs)
                                        .toLong().coerceIn(0, durationMs),
                                )
                            }
                        }
                    },
                contentAlignment = Alignment.CenterStart,
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color(0x4DFFFFFF)),
                )
                Box(
                    Modifier
                        .fillMaxWidth(frac)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(RenzoColors.Primary),
                )
                if (focused || scrubMs != null) {
                    Box(
                        Modifier
                            .offset(x = with(density) { (barWidthPx * frac).toDp() } - 6.dp)
                            .size(12.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(RenzoColors.Primary)
                            .border(2.dp, Color.White, RoundedCornerShape(999.dp)),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Text(
                if (durationMs > 0L) fmtTime(durationMs) else "--:--",
                color = RenzoColors.MutedForeground,
                fontSize = 12.sp,
            )
        }
    }
}
