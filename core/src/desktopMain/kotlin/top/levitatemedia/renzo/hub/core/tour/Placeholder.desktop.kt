package top.levitatemedia.renzo.hub.core.tour

import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Point
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Shader
import org.jetbrains.skia.Surface
import org.jetbrains.skia.TextLine

actual fun placeholderPng(width: Int, height: Int, label: String, sub: String, hue: Int): ByteArray {
    val w = width.toFloat()
    val h = height.toFloat()
    val surface = Surface.makeRasterN32Premul(width, height)
    val canvas = surface.canvas
    canvas.drawRect(
        Rect.makeWH(w, h),
        Paint().apply {
            shader = Shader.makeLinearGradient(
                Point(0f, 0f), Point(w, h),
                intArrayOf(hslArgb(hue, 0.45f, 0.32f), hslArgb(hue + 50, 0.5f, 0.14f)),
            )
        },
    )
    fun centred(text: String, size: Float, style: FontStyle, color: Int, baseline: Float) {
        if (text.isEmpty()) return
        val line = TextLine.make(text, Font(FontMgr.default.matchFamilyStyle(null, style), size))
        canvas.drawTextLine(line, (w - line.width) / 2, baseline, Paint().apply { this.color = color })
    }
    centred(label, Math.round(minOf(w, h) / 9).toFloat(), FontStyle.BOLD, 0xE6FFFFFF.toInt(), h * 0.48f)
    centred(sub, Math.round(minOf(w, h) / 16).toFloat(), FontStyle.NORMAL, 0x8CFFFFFF.toInt(), h * 0.58f)
    return surface.makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)!!.bytes
}
