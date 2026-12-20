package top.levitatemedia.renzo.tv.tour

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import top.levitatemedia.renzo.hub.core.tour.placeholderHue
import top.levitatemedia.renzo.hub.core.tour.placeholderPng
import java.time.Instant

/**
 * Tour demo mode for the anime half. While the walkthrough runs, every Renzo
 * API call is answered from made-up example titles, users and downloads, and
 * writes are dropped, so the tour opens each page without showing anyone's
 * real library and nothing a tap does reaches the server. Every poster and
 * thumbnail is a generated placeholder.
 *
 * It answers at the half's two chokepoints: [interceptor] on ApiClient's
 * OkHttp client and [answer] through the Renzo signer, which the Hub's shared
 * image loader asks first (HubSession).
 *
 * Web twin: renzo/frontend/src/lib/demo.ts.
 */
object TourDemo {
    /** Snapshot state: screens that read it recompose when the tour starts or ends. */
    var active by mutableStateOf(false)
        private set

    /** Bumped on every switch, so the signed-in screens are rebuilt (web: queryClient.resetQueries()). */
    var epoch by mutableIntStateOf(0)
        private set

    fun set(on: Boolean) {
        if (active == on) return
        active = on
        epoch++
    }

    /** Ids far above AniList's, so nothing here can match a real title. */
    const val ID0 = 990_000_000

    /** The example show the tour opens. */
    const val DEMO_TITLE = ID0 + 1

    /** True for an id that only exists in the tour's placeholder data (web isDemoId). */
    fun isDemoId(id: Int?): Boolean = id != null && id >= ID0 && id < ID0 + 1000

    /** Who the tour runs as, so the Users page lists the viewer first. */
    @Volatile
    var viewer: Triple<String, String, String>? = null

    // Sign-in and session calls stay real: the tour runs as the signed-in user.
    private val PASS_THROUGH = setOf("/api/auth/me", "/api/auth/login", "/api/auth/logout", "/version")
    private val JSON = "application/json".toMediaType()

    /** The placeholder answer for [request], or null to let it reach the server. */
    fun answer(request: Request): Response? {
        if (!active) return null
        val url = request.url
        val path = url.encodedPath.trimEnd('/').ifEmpty { "/" }
        if (path in PASS_THROUGH && request.method == "GET") return null
        if (path == "/api/auth/login" || path == "/api/auth/logout") return null
        // The background new-episode check would otherwise record placeholder
        // titles as seen: "unreachable" makes it try again after the tour.
        if (path == "/api/library/release-heads") return respond(request, 503, "{}".toResponseBody(JSON))
        if (!path.startsWith("/api/")) {
            return respond(request, 200, png(path).toResponseBody("image/png".toMediaType()))
        }
        if (request.method != "GET") return respond(request, 200, "null".toResponseBody(JSON))
        val body = get(path.removePrefix("/api"), url) ?: return respond(request, 404, "{}".toResponseBody(JSON))
        return respond(request, 200, body.toString().toResponseBody(JSON))
    }

    private fun respond(request: Request, code: Int, body: ResponseBody) = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message(if (code == 200) "OK" else "Unavailable")
        .body(body)
        .build()

    /** First in the REST client's chain, so nothing after it runs for an answered call. */
    val interceptor = Interceptor { chain -> answer(chain.request()) ?: chain.proceed(chain.request()) }

    // --- placeholder images -------------------------------------------------

    private val images = object : LinkedHashMap<String, ByteArray>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>?) = size > 48
    }

    /** /demo/<w>x<h>/<label>/<sub>: the web's demoImage(label, sub, w, h). */
    private fun png(path: String): ByteArray = synchronized(images) {
        images.getOrPut(path) {
            val parts = path.removePrefix("/").split('/').map { java.net.URLDecoder.decode(it, "UTF-8") }
            val size = parts.getOrNull(1)?.split('x')?.mapNotNull { it.toIntOrNull() }
            val (w, h) = if (size?.size == 2) size[0] to size[1] else 300 to 450
            val label = parts.getOrNull(2) ?: "Example"
            placeholderPng(w, h, label, parts.getOrNull(3) ?: "Placeholder", placeholderHue(label))
        }
    }

    private fun image(base: String, label: String, sub: String = "Placeholder", w: Int = 300, h: Int = 450): String {
        fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
        return "$base/demo/${w}x$h/${enc(label)}/${enc(sub)}"
    }

    // --- placeholder data ---------------------------------------------------

    private class Show(
        val n: Int,
        val letter: String,
        val episodes: Int,
        val watched: Int,
        val downloaded: Int,
        val airing: Boolean,
        val genres: List<String>,
        val year: Int,
        val movie: Boolean = false,
    )

    private val SHOWS = listOf(
        Show(1, "A", 12, 4, 8, true, listOf("Action", "Fantasy"), 2026),
        Show(2, "B", 24, 24, 24, false, listOf("Romance", "Drama"), 2025),
        Show(3, "C", 13, 9, 13, true, listOf("Comedy", "Slice of Life"), 2026),
        Show(4, "D", 1, 0, 1, false, listOf("Adventure"), 2024, movie = true),
        Show(5, "E", 25, 2, 6, false, listOf("Sci-Fi", "Mystery"), 2023),
        Show(6, "F", 11, 11, 0, false, listOf("Sports"), 2022),
        Show(7, "G", 10, 0, 0, true, listOf("Fantasy", "Comedy"), 2026),
        Show(8, "H", 26, 13, 13, false, listOf("Drama", "Music"), 2021),
    )

    private fun at(i: Int) = SHOWS[((i % SHOWS.size) + SHOWS.size) % SHOWS.size]
    private fun titleOf(s: Show) = if (s.movie) "Example Movie ${s.letter}" else "Example Show ${s.letter}"
    private fun poster(base: String, s: Show) = image(base, if (s.movie) "Movie ${s.letter}" else "Show ${s.letter}")
    private fun showById(id: Int) = SHOWS.firstOrNull { ID0 + it.n == id } ?: at(0)
    private fun ago(days: Double): String = Instant.now().minusMillis((days * 86_400_000).toLong()).toString()
    private fun strings(list: List<String>) = JsonArray(list.map { JsonPrimitive(it) })

    private fun card(base: String, s: Show): JsonObject = buildJsonObject {
        put("id", ID0 + s.n)
        put("type", if (s.movie) "movie" else "series")
        put("title", titleOf(s))
        put("year", s.year)
        put("poster", poster(base, s))
        put("genres", strings(s.genres))
        put("content", JsonArray(emptyList()))
        put("inLibrary", true)
        put("lists", strings(if (s.n % 3 == 0) listOf("watchlist", "favorites") else listOf("watchlist")))
        put("folder", if (s.n % 4 == 0) "Weekend" else "Anime")
        put("downloaded", s.downloaded)
        put("upNext", if (s.watched < s.episodes) JsonPrimitive(s.watched + 1) else JsonNull)
        put("seasonCount", if (s.n == 1) 2 else 1)
    }

    private fun JsonObject.with(vararg pairs: Pair<String, JsonElement>) = JsonObject(this + pairs)

    private fun discover(base: String, offset: Int) = JsonArray(
        (0 until 12).map { i ->
            val s = at(i + offset)
            val k = i + offset * 12
            if (i < 4) {
                card(base, s).with("inLibrary" to JsonPrimitive(i % 2 == 0))
            } else {
                val letter = ('A' + (k % 26)).toString()
                buildJsonObject {
                    put("id", ID0 + 100 + k)
                    put("type", "series")
                    put("title", "Example Discovery $letter$k")
                    put("year", 2026)
                    put("poster", image(base, "Discovery $letter"))
                    put("genres", strings(s.genres))
                    put("content", JsonArray(emptyList()))
                    put("inLibrary", false)
                }
            }
        },
    )

    private fun seasons(base: String, s: Show) = JsonArray(
        if (s.n != 1) {
            emptyList()
        } else {
            listOf(1, 2).map { num ->
                buildJsonObject {
                    put("id", ID0 + if (num == 1) 1 else 50)
                    put("title", if (num == 1) titleOf(s) else "${titleOf(s)} Season 2")
                    put("year", s.year + num - 1)
                    put("format", "TV")
                    put("episodes", 12)
                    put("poster", if (num == 1) poster(base, s) else image(base, "Show A · S2"))
                    put("relation", if (num == 1) "SOURCE" else "SEQUEL")
                    put("status", if (num == 1) "RELEASING" else "NOT_YET_RELEASED")
                    put("num", num)
                    put("kind", "season")
                }
            }
        },
    )

    private fun episodes(base: String, title: String, count: Int, airing: Boolean, downloaded: Int) = JsonArray(
        (1..count).map { n ->
            val aired = if (airing) count - 2 else count
            val has = n <= downloaded
            buildJsonObject {
                put("number", n)
                put("status", if (has) "downloaded" else if (n == downloaded + 1 && n <= aired) "downloading" else "wanted")
                put("hasFile", has)
                put("progress", if (n == downloaded + 1) 0.4 else if (has) 1.0 else 0.0)
                put("aired", n <= aired)
                put("thumbnail", image(base, "Episode $n", title, 320, 180))
                put("epTitle", "Episode $n")
                put("airDate", ago(((count - n) * 7 - if (airing) 14 else -30).toDouble()).take(10))
            }
        },
    )

    private fun detail(base: String, id: Int): JsonObject {
        val b = showById(id)
        val s2 = id == ID0 + 50
        val name = titleOf(b) + if (s2) " Season 2" else ""
        val watched = if (s2) 0 else b.watched
        return buildJsonObject {
            put("id", id)
            put("type", if (b.movie) "movie" else "series")
            put("format", if (b.movie) "MOVIE" else "TV")
            put("romaji", name)
            put("english", name)
            put("year", b.year)
            put("episodeCount", b.episodes)
            put("description", "A placeholder description for ${titleOf(b)}. Your own titles show their real synopsis, genres and episodes here.")
            put("genres", strings(b.genres))
            put("content", JsonArray(emptyList()))
            put("isAdult", false)
            put("poster", poster(base, b))
            put("banner", image(base, titleOf(b), "Placeholder banner", 1200, 300))
            put("airingStatus", if (b.airing) "RELEASING" else "FINISHED")
            if (b.airing) put("nextAiringEpisode", b.episodes - 1)
            put("autoDownload", b.airing)
            put("availableEpisodes", if (b.airing) b.episodes - 2 else b.episodes)
            put("episodeList", episodes(base, titleOf(b), b.episodes, b.airing, if (s2) 0 else b.downloaded))
            if (watched < b.episodes) {
                putJsonObject("resumePoint") {
                    put("episode", watched + 1)
                    put("positionMs", 512_000)
                    put("durationMs", 1_420_000)
                    put("updatedAt", ago(1.0))
                }
            }
            put("seasons", seasons(base, b))
            put("seasonNum", if (s2) 2 else 1)
            put("seasonKind", "season")
            put("duration", 24)
            put("watchedThrough", watched)
            put("lists", strings(listOf("watchlist")))
            put("inLibrary", true)
            put("folder", "Anime")
            put("folders", strings(listOf("Anime", "Weekend")))
            put("provider", "Example Group")
        }
    }

    private fun user(id: String, username: String, role: String, rd: Boolean) = buildJsonObject {
        put("id", id)
        put("username", username)
        put("role", role)
        put("realDebridConnected", rd)
        put("allDebridConnected", false)
        if (rd) put("debrid", "realdebrid")
        put("jimakuConnected", false)
        put("anilistConnected", rd)
        put("malConnected", false)
        put("downloadsDenied", false)
        put("autoStatus", true)
        put("ccLang", "en")
    }

    private fun get(path: String, url: HttpUrl): JsonElement? {
        val base = "${url.scheme}://${url.host}:${url.port}"
        when (path) {
            "/discover/trending" -> return discover(base, 0)
            "/discover/recommended" -> return discover(base, 3)
            "/discover/new-season" -> return discover(base, 5)
            "/discover/search" -> return JsonArray(
                discover(base, 1).mapIndexed { i, c ->
                    (c as JsonObject).with("title" to JsonPrimitive("Example result ${i + 1} for “${url.queryParameter("q") ?: ""}”"))
                },
            )
            "/library" -> {
                val list = url.queryParameter("list")
                val folder = url.queryParameter("folder")
                return JsonArray(
                    SHOWS.map { card(base, it) }.filter { c ->
                        (list.isNullOrEmpty() || (c["lists"] as JsonArray).any { (it as JsonPrimitive).content == list }) &&
                            (folder.isNullOrEmpty() || (c["folder"] as JsonPrimitive).content == folder)
                    },
                )
            }
            "/lists" -> return buildJsonObject { put("watchlist", 8); put("favorites", 2) }
            "/folders" -> return buildJsonArray {
                add(buildJsonObject { put("name", "Anime"); put("count", 6); put("default", true) })
                add(buildJsonObject { put("name", "Weekend"); put("count", 2); put("default", false) })
            }
            "/updates" -> return JsonArray(
                SHOWS.filter { !it.movie }.mapIndexed { i, s ->
                    buildJsonObject {
                        put("kind", if (i == 6) "season" else "episode")
                        put("id", ID0 + s.n)
                        put("type", "series")
                        put("title", titleOf(s))
                        put("poster", poster(base, s))
                        put("ep", if (s.downloaded > 0) s.downloaded else 1)
                        put("latest", s.episodes)
                        put("releasing", s.airing)
                        put("upcoming", i == 2)
                        put("year", s.year)
                        put("season", 1)
                    }
                },
            )
            "/history" -> return JsonArray(
                SHOWS.filter { it.watched > 0 }.mapIndexed { i, s ->
                    card(base, s).with("ep" to JsonPrimitive(s.watched), "at" to JsonPrimitive(ago(i * 1.3)))
                },
            )
            "/jobs" -> return JsonArray(
                SHOWS.take(5).flatMapIndexed { i, s ->
                    listOf(0, 1).map { k ->
                        buildJsonObject {
                            put("id", "demo-job-$i-$k")
                            put("titleId", ID0 + s.n)
                            put("episode", s.downloaded + k + 1)
                            put(
                                "status",
                                when {
                                    i == 0 && k == 0 -> "downloading"
                                    i == 1 -> "queued"
                                    i == 2 -> "searching"
                                    i == 4 -> "failed"
                                    else -> "downloaded"
                                },
                            )
                            put("progress", if (i == 0 && k == 0) 0.62 else if (i == 3) 1.0 else 0.0)
                            if (i == 4) put("message", "No release found yet")
                            put("title", titleOf(s))
                            put("mine", true)
                        }
                    }
                },
            )
            "/health" -> return buildJsonObject {
                put("ok", true)
                put("realdebrid", "premium")
                put("alldebrid", "not-connected")
                put("debrid", "realdebrid")
                putJsonObject("trackers") { put("anilist", true); put("mal", false); put("kitsu", false) }
            }
            "/autodl/status" -> return buildJsonObject {
                put("enabled", true)
                put("intervalMin", 30)
                put("maxPerTick", 10)
                put("running", false)
                put("lastRun", ago(0.02))
                put("lastQueued", 2)
                put("trackedTitles", 3)
                put("scope", "you")
                put("canRun", true)
                putJsonArray("checks") {}
            }
            "/users" -> return buildJsonArray {
                val v = viewer
                add(if (v != null) user(v.first, v.second, v.third, true) else user("demo-me", "you", "owner", true))
                add(user("demo-2", "example-manager", "manager", true))
                add(user("demo-3", "example-viewer", "user", false))
            }
            "/invites" -> return buildJsonArray {
                add(
                    buildJsonObject {
                        put("token", "demo-invite")
                        put("role", "user")
                        put("username", "invited-friend")
                        put("expiresAt", ago(-6.0))
                        put("url", "https://anime.example.com/?invite=example")
                    },
                )
            }
            "/smtp" -> return buildJsonObject {
                put("host", "smtp.example.com")
                put("port", 587)
                put("secure", false)
                put("user", "renzo@example.com")
                put("from", "Renzo <renzo@example.com>")
                put("hasPassword", true)
            }
        }
        Regex("^/titles/(\\d+)(?:/(\\w+))?").find(path)?.let { m ->
            val id = m.groupValues[1].toInt()
            return when (m.groupValues[2]) {
                "" -> detail(base, id)
                "providers" -> buildJsonArray {
                    add(buildJsonObject { put("group", "Example Group"); put("count", 12); put("resolutions", JsonArray(listOf(JsonPrimitive(1080), JsonPrimitive(720)))) })
                    add(buildJsonObject { put("group", "Sample Subs"); put("count", 8); put("resolutions", JsonArray(listOf(JsonPrimitive(1080)))) })
                }
                "tracking" -> buildJsonObject {
                    putJsonObject("anilist") {
                        put("status", "watching")
                        put("progress", showById(id).watched)
                        put("score", 8)
                        put("total", showById(id).episodes)
                    }
                    put("anilistConnected", true)
                }
                "resume" -> JsonObject(emptyMap())
                else -> null
            }
        }
        if (path.startsWith("/library/")) return card(base, at(0))
        return null
    }
}
