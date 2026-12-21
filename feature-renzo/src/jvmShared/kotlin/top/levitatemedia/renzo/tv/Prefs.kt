package top.levitatemedia.renzo.tv

import top.levitatemedia.renzo.hub.core.KeyValuePrefs
import top.levitatemedia.renzo.hub.core.SecretValue
import top.levitatemedia.renzo.hub.core.keyValuePrefs
import top.levitatemedia.renzo.hub.core.secretPrefs

/**
 * App-local persistence. Renzo TV is a client for a server the USER hosts, so
 * nothing is baked in: the server address, the session cookie, and the
 * device-local viewing preferences all live here.
 *
 * Backed by the Hub's KeyValuePrefs seam under the SAME store name the
 * Android SharedPreferences file always used ("renzo_tv"), so existing
 * installs keep every value; the desktop reads/writes a .properties twin.
 * The session alone lives in the secret store (see [session]).
 */
class Prefs {
    private val p: KeyValuePrefs = keyValuePrefs("renzo_tv")

    /**
     * The session cookie, in the encrypted store ("renzo_tv_secure", excluded
     * from backup and device transfer). It used to sit in plain "renzo_tv",
     * which Auto Backup copies off the device; [SecretValue] lifts a value
     * found there on first read, so an upgrade does not sign anyone out.
     * "renzo_tv_secure_fallback" holds a session written while the encrypted
     * store cannot open, and is excluded from backup for the same reason.
     */
    private val session = SecretValue(
        secretPrefs("renzo_tv_secure"),
        p,
        "session",
        pending = keyValuePrefs("renzo_tv_secure_fallback"),
    )

    /** Normalized base URL ("https://host[:port]", no trailing slash) or null on first run. */
    var serverUrl: String?
        get() = p.getString("serverUrl", null)?.takeIf { it.isNotBlank() }
        // Durable: an async write lost to a process kill is precisely what
        // makes the app come back asking for the server address again.
        set(v) = p.putStringDurable("serverUrl", v?.trim()?.trimEnd('/'))

    /** fsa_session cookie VALUE (opaque token). Replayed on every API/media request. */
    var sessionCookie: String?
        get() = session.get()
        // Durable (every SecretValue write is) for the same reason as
        // serverUrl — and so a 401-driven clearSession() is not silently
        // undone by a restart either.
        set(v) = session.set(v)

    /**
     * The 18+ switch, device-local like the web client's localStorage
     * (`renzo:contentLevel`): "none" = Hidden, "hentai" = Shown. A saved step
     * from the old ladder (ecchi/erotica) means the user opted in, so it reads
     * as Shown.
     *
     * Defaults to "none" — a fresh install shows nothing adult until the user
     * opts in. Matches the web UI and the Shiori half.
     */
    var contentLevel: String
        get() = (p.getString("contentLevel", "none") ?: "none").let { if (it == "none") it else "hentai" }
        set(v) = p.putString("contentLevel", v)

    /**
     * Last signed-in username. Only used to label the UI when the server can't
     * be reached at boot and there is no /me response to name the user with.
     */
    /** Users who dismissed Discover's "no tracker linked" note (web: renzo:tracker-note-dismissed:<id>). */
    fun trackerNoteDismissed(userId: String): Boolean = p.getString("trackerNoteDismissed:$userId", null) == "1"
    fun dismissTrackerNote(userId: String) = p.putString("trackerNoteDismissed:$userId", "1")

    var lastUsername: String?
        get() = p.getString("lastUsername", null)?.takeIf { it.isNotBlank() }
        set(v) = p.putString("lastUsername", v)

    /**
     * The server answered /me with sign-in disabled (AUTH_DISABLED, LAN only).
     * There is no session cookie then, so this is what says "signed in" to the
     * code that would otherwise wait for one.
     */
    var authDisabled: Boolean
        get() = p.getBoolean("authDisabled", false)
        set(v) = p.putBoolean("authDisabled", v)

    /** Cached ccLang from /me — the fallback when offline of the per-user pref. */
    var ccLang: String
        get() = p.getString("ccLang", "en") ?: "en"
        set(v) = p.putString("ccLang", v)

    /** Theme preset id (web localStorage `renzo-preset`). */
    var themePreset: String
        get() = p.getString("renzo-preset", "renzo") ?: "renzo"
        set(v) = p.putString("renzo-preset", v)

    /** Custom accent as an ARGB int, or 0 for the preset's own accent
     *  (web `renzo-accent` / `renzo-accent-custom`). */
    var themeAccent: Int
        get() = p.getInt("renzo-accent", 0)
        set(v) = p.putInt("renzo-accent", v)

    // ── playback resume ──────────────────────────────────────────────────
    // Device-local, deliberately: the server tracks whole episodes watched
    // (watchedThrough), not a position inside one, so there is nothing to sync
    // to. Works identically for streamed and downloaded episodes.

    /**
     * Episodes finished while the server couldn't be reached, as titleId ->
     * highest episode, sent through /watched (which only advances) when it is
     * back. The mark used to be dropped (review finding 59); the web keeps the
     * same queue (offline.ts flushWatched).
     */
    fun pendingWatched(): Map<Int, Int> =
        (p.getString("pendingWatched", null) ?: "").split(',').mapNotNull { e ->
            val (id, ep) = e.split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
            (id.toIntOrNull() ?: return@mapNotNull null) to (ep.toIntOrNull() ?: return@mapNotNull null)
        }.toMap()

    fun queueWatched(titleId: Int, ep: Int) {
        val m = pendingWatched().toMutableMap()
        m[titleId] = maxOf(m[titleId] ?: 0, ep)
        p.putString("pendingWatched", m.entries.joinToString(",") { "${it.key}:${it.value}" })
    }

    /** Drops a queued mark once /watched has taken it (a later, higher one stays). */
    fun watchedSent(titleId: Int, ep: Int) {
        val m = pendingWatched().toMutableMap()
        if ((m[titleId] ?: return) <= ep) m.remove(titleId)
        p.putString("pendingWatched", m.entries.joinToString(",") { "${it.key}:${it.value}" })
    }

    /** Saved position for "{titleId}:{ep}", or 0 when there is nothing to resume. */
    fun resumePositionMs(key: String): Long = p.getLong("resume:$key", 0L)

    fun setResumePosition(key: String, ms: Long) {
        p.putLong("resume:$key", ms)
    }

    fun clearResumePosition(key: String) {
        p.remove("resume:$key")
    }

    /** Desktop: explicit external player executable ("" / null = auto-detect). */
    var externalPlayerPath: String?
        get() = p.getString("externalPlayerPath", null)?.takeIf { it.isNotBlank() }
        set(v) = p.putString("externalPlayerPath", v)

    /** Desktop: "builtin" (libvlc inside the app) or "external" (mpv / VLC). */
    var desktopPlayer: String
        get() = p.getString("desktopPlayer", null)?.takeIf { it == "external" } ?: "builtin"
        set(v) = p.putString("desktopPlayer", v)

    /** Count down into the next episode when one ends (both built-in players). */
    var autoplayNext: Boolean
        get() = p.getBoolean("autoplayNext", true)
        set(v) = p.putBoolean("autoplayNext", v)

    /**
     * With [autoplayNext] on, start the next episode the moment one ends, with
     * no "Up next" countdown. Off by default. Web twin: watch-view.tsx
     * SKIP_COUNTDOWN_KEY ("Skip countdown" in the player's settings menu).
     */
    var playNextImmediately: Boolean
        get() = p.getBoolean("playNextImmediately", false)
        set(v) = p.putBoolean("playNextImmediately", v)

    fun clearSession() { sessionCookie = null }
    fun forgetServer() {
        p.remove("serverUrl"); session.set(null); p.remove("lastUsername"); p.remove("authDisabled")
    }
}
