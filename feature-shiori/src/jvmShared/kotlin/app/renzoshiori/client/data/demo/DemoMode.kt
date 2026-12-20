package app.renzoshiori.client.data.demo

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.renzoshiori.client.data.network.ActiveDownload
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import top.levitatemedia.renzo.hub.core.tour.placeholderHue
import top.levitatemedia.renzo.hub.core.tour.placeholderPng

/**
 * Tour demo mode. While the walkthrough runs, every Shiori API call is answered
 * from placeholder data ([DemoData]) instead of the server, and every image is
 * a generated placeholder, so the tour can open each screen with example
 * series, sources and users without showing anyone's real library. Writes are
 * dropped, so nothing a tap does during the tour reaches the server.
 *
 * It answers at the half's two chokepoints: [interceptor] on the REST client
 * (NetworkModule) and [answer] through the Shiori signer, which the Hub's
 * shared image loader asks first (HubSession). Offline data is hidden by the
 * readers of the offline store (OfflineRepository, OfflineSync).
 *
 * Web twin: lib/demo/demo-mode.ts.
 */
object DemoMode {
    /** Snapshot state: screens that read it recompose when the tour starts or ends. */
    var active by mutableStateOf(false)
        private set

    /**
     * Bumped on every switch, so the signed-in screens (and every ViewModel
     * holding the last answers) are rebuilt: the web's queryClient.resetQueries().
     */
    var epoch by mutableIntStateOf(0)
        private set

    fun set(on: Boolean) {
        if (active == on) return
        active = on
        epoch++
    }

    // Sign-in and session calls stay real: the tour runs as the signed-in user.
    // The Hub also signs in and out without a page load, so those pass too.
    private val PASS_THROUGH = setOf(
        "/api/auth/me", "/api/auth/status", "/api/auth/refresh", "/api/auth/image-token", "/api/system/version",
        "/api/auth/login", "/api/auth/logout", "/api/auth/select-user", "/api/system/info/public",
    )

    private val IMAGE_PATHS = setOf("/api/reader/page", "/api/reader/stream/page", "/api/reader/preview/page")
    private val JSON = "application/json".toMediaType()

    /** The placeholder answer for [request], or null to let it reach the server. */
    fun answer(request: Request): Response? {
        if (!active) return null
        val url = request.url
        val path = url.encodedPath.trimEnd('/').ifEmpty { "/" }
        // Reading who you are stays real; changing it (a theme picked on the
        // Appearance step) is a write like any other, and is dropped.
        if (path in PASS_THROUGH && !(path == "/api/auth/me" && request.method != "GET")) return null
        if (!path.startsWith("/api/") || path in IMAGE_PATHS || path.startsWith("/api/image/")) {
            return respond(request, 200, DemoImages.png(url.toString()).toResponseBody("image/png".toMediaType()))
        }
        if (request.method != "GET") return respond(request, 200, "{}".toResponseBody(JSON))
        val body = DemoData.get(path) { url.queryParameter(it) }
            ?: return respond(request, 404, "{}".toResponseBody(JSON))
        return respond(request, 200, body.toString().toResponseBody(JSON))
    }

    private fun respond(request: Request, code: Int, body: okhttp3.ResponseBody) = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message(if (code == 200) "OK" else "Not Found")
        .body(body)
        .build()

    /** First in the REST client's chain, so nothing after it (auth, renewal) runs for an answered call. */
    val interceptor = Interceptor { chain -> answer(chain.request()) ?: chain.proceed(chain.request()) }

    /** The tour shows one placeholder live download; the real list is back when it ends. */
    val liveDownloads: Map<String, ActiveDownload> = mapOf(
        "demo-download" to ActiveDownload(
            id = "demo-download",
            title = "Example Series A",
            chapterName = "Chapter 24",
            thumbnailUrl = "/demo/cover/Series%20A",
            percentage = 62,
            provider = "Example Source",
            seriesId = DemoData.DEMO_SERIES,
        ),
    )
}

/** Generated placeholder images: a gradient with a label. */
internal object DemoImages {
    private val cache = object : LinkedHashMap<String, ByteArray>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>?) = size > 48
    }

    private fun hue(text: String) = placeholderHue(text)

    /** demoImage(): "Page N" for reader pages, the series letter for covers, initials for source icons. */
    fun png(url: String): ByteArray = synchronized(cache) {
        cache.getOrPut(url) {
            val page = Regex("[?&]page=(\\d+)").find(url)
            val cover = Regex("/demo/cover/([^/?]+)").find(url)
            val icon = Regex("/demo/icon/([^/?]+)").find(url)
            fun dec(s: String) = java.net.URLDecoder.decode(s, "UTF-8")
            when {
                page != null -> placeholderPng(
                    800, 1200, "Page ${page.groupValues[1].toInt() + 1}", "Example chapter",
                    hue(url.replace(Regex("[?&]page=\\d+"), "")),
                )
                cover != null -> placeholderPng(300, 450, dec(cover.groupValues[1]), "Placeholder cover", hue(cover.groupValues[1]))
                icon != null -> placeholderPng(128, 128, dec(icon.groupValues[1]).take(2).uppercase(), "", hue(icon.groupValues[1]))
                else -> placeholderPng(300, 450, "Example", "Placeholder image", hue(url))
            }
        }
    }
}
