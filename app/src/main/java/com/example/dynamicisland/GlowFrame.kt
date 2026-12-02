package com.example.dynamicisland

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SweepGradient
import android.util.AttributeSet
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout

/** توهّج ناعم بلون الغلاف/التطبيق حوالين الكبسولة، بإضاءة دوّارة خفيفة */
class GlowFrame @JvmOverloads constructor(
    ctx: Context, attrs: AttributeSet? = null
) : FrameLayout(ctx, attrs) {

    var glowAlpha = 0f
        set(v) { field = v; invalidate() }
    var glowEnabled = true
    var cornerPx = 0f

    var accent: Int = 0xFF7C5CFF.toInt()
        set(v) { field = v; rebuild() }

    private var angle = 0f
    private val d = resources.displayMetrics.density
    private val matrix = Matrix()
    private val rect = RectF()
    private var sweep = SweepGradient(0f, 0f, intArrayOf(accent, accent), null)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    private val widths = floatArrayOf(1.6f, 4f, 7f, 10f, 13f)
    private val alphas = floatArrayOf(1f, 0.5f, 0.3f, 0.17f, 0.08f)

    private val spinner = ValueAnimator.ofFloat(0f, 360f).apply {
        duration = 3200
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            angle = it.animatedValue as Float
            if (glowEnabled && glowAlpha > 0.01f) invalidate()
        }
    }

    init {
        setWillNotDraw(false)
        clipChildren = false
        clipToPadding = false
        rebuild()
    }

    private fun rebuild() {
        val hi = lighten(accent, 0.55f)
        val lo = darken(accent, 0.55f)
        sweep = SweepGradient(0f, 0f, intArrayOf(accent, hi, accent, lo, accent), floatArrayOf(0f, 0.25f, 0.5f, 0.75f, 1f))
        paint.shader = sweep
        invalidate()
    }

    private fun lighten(c: Int, f: Float) = Color.rgb(
        (Color.red(c) + (255 - Color.red(c)) * f).toInt(),
        (Color.green(c) + (255 - Color.green(c)) * f).toInt(),
        (Color.blue(c) + (255 - Color.blue(c)) * f).toInt()
    )

    private fun darken(c: Int, f: Float) = Color.rgb(
        (Color.red(c) * (1 - f)).toInt(), (Color.green(c) * (1 - f)).toInt(), (Color.blue(c) * (1 - f)).toInt()
    )

    override fun onAttachedToWindow() { super.onAttachedToWindow(); spinner.start() }
    override fun onDetachedFromWindow() { spinner.cancel(); super.onDetachedFromWindow() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val c = getChildAt(0) ?: return
        if (!glowEnabled || glowAlpha < 0.01f || c.visibility != VISIBLE) return

        val cx = (c.left + c.right) / 2f
        val cy = (c.top + c.bottom) / 2f
        matrix.setRotate(angle)
        matrix.postTranslate(cx, cy)
        sweep.setLocalMatrix(matrix)

        val r = minOf(cornerPx, c.width / 2f, c.height / 2f)
        rect.set(c.left.toFloat(), c.top.toFloat(), c.right.toFloat(), c.bottom.toFloat())
        for (i in widths.indices) {
            paint.strokeWidth = widths[i] * d
            paint.alpha = (255 * glowAlpha * alphas[i]).toInt().coerceIn(0, 255)
            canvas.drawRoundRect(rect, r, r, paint)
        }
    }
}
