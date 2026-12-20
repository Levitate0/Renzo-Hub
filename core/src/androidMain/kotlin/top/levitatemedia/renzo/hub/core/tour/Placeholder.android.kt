package top.levitatemedia.renzo.hub.core.tour

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface

actual fun placeholderPng(width: Int, height: Int, label: String, sub: String, hue: Int): ByteArray {
    val w = width.toFloat()
    val h = height.toFloat()
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.shader = LinearGradient(0f, 0f, w, h, hslArgb(hue, 0.45f, 0.32f), hslArgb(hue + 50, 0.5f, 0.14f), Shader.TileMode.CLAMP)
    canvas.drawRect(0f, 0f, w, h, paint)
    paint.shader = null
    paint.textAlign = Paint.Align.CENTER
    paint.color = 0xE6FFFFFF.toInt()
    paint.typeface = Typeface.DEFAULT_BOLD
    paint.textSize = Math.round(minOf(w, h) / 9).toFloat()
    canvas.drawText(label, w / 2, h * 0.48f, paint)
    paint.color = 0x8CFFFFFF.toInt()
    paint.typeface = Typeface.DEFAULT
    paint.textSize = Math.round(minOf(w, h) / 16).toFloat()
    canvas.drawText(sub, w / 2, h * 0.58f, paint)
    return java.io.ByteArrayOutputStream().also {
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        bitmap.recycle()
    }.toByteArray()
}
