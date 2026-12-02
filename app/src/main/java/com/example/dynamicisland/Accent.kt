package com.example.dynamicisland

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable

/** يستخرج لون مميّز من الغلاف/الأيقونة عشان يتلوّن بيه التوهج والموازن */
object Accent {

    fun from(d: Drawable?, fallback: Int): Int {
        if (d == null) return fallback
        return try {
            val bmp = if (d is BitmapDrawable && d.bitmap != null) {
                Bitmap.createScaledBitmap(d.bitmap, 24, 24, true)
            } else {
                val old = Rect(d.bounds)
                val b = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888)
                d.setBounds(0, 0, 24, 24)
                d.draw(Canvas(b))
                d.bounds = old
                b
            }
            pick(bmp, fallback)
        } catch (e: Exception) {
            fallback
        }
    }

    private fun pick(b: Bitmap, fallback: Int): Int {
        var r = 0f; var g = 0f; var bl = 0f; var wsum = 0f
        val hsv = FloatArray(3)
        for (x in 0 until b.width) for (y in 0 until b.height) {
            val p = b.getPixel(x, y)
            if (Color.alpha(p) < 128) continue
            Color.colorToHSV(p, hsv)
            val w = 0.05f + hsv[1] * hsv[2]          // الألوان الزاهية ليها وزن أعلى
            r += Color.red(p) * w; g += Color.green(p) * w; bl += Color.blue(p) * w
            wsum += w
        }
        if (wsum <= 0f) return fallback
        val avg = Color.rgb((r / wsum).toInt(), (g / wsum).toInt(), (bl / wsum).toInt())
        Color.colorToHSV(avg, hsv)
        if (hsv[1] < 0.12f) return fallback            // رمادي/أبيض: استخدم اللون الافتراضي
        hsv[1] = hsv[1].coerceIn(0.5f, 1f)
        hsv[2] = hsv[2].coerceIn(0.85f, 1f)
        return Color.HSVToColor(hsv)
    }
}
