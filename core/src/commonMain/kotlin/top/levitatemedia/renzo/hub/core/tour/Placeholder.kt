package top.levitatemedia.renzo.hub.core.tour

/**
 * A PNG of a diagonal gradient (hsl(hue,45%,32%) to hsl(hue+50,50%,14%)) with
 * [label] large and [sub] small, centred: the tour's stand-in for every cover,
 * poster and page. Both halves' demo modes draw with it (the web's demoImage()
 * in Shiori lib/demo/demo-mode.ts and Renzo lib/demo.ts).
 */
expect fun placeholderPng(width: Int, height: Int, label: String, sub: String, hue: Int): ByteArray

/** The web's hue(): a stable 0..359 per label. */
fun placeholderHue(text: String): Int = text.fold(0) { h, c -> (h * 31 + c.code) % 360 }

/** HSL (h in degrees, s and l 0..1) to opaque ARGB. */
fun hslArgb(h: Int, s: Float, l: Float): Int {
    val c = (1 - kotlin.math.abs(2 * l - 1)) * s
    val hp = ((h % 360 + 360) % 360) / 60f
    val x = c * (1 - kotlin.math.abs(hp % 2 - 1))
    val (r, g, b) = when (hp.toInt()) {
        0 -> Triple(c, x, 0f)
        1 -> Triple(x, c, 0f)
        2 -> Triple(0f, c, x)
        3 -> Triple(0f, x, c)
        4 -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    val m = l - c / 2
    fun ch(v: Float) = ((v + m) * 255).toInt().coerceIn(0, 255)
    return (0xFF shl 24) or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
}
