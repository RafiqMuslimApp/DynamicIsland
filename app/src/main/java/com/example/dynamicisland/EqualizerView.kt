package com.example.dynamicisland

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.sin

/** موازن صوت متحرك (4 أعمدة). بيقف لما التشغيل يتوقف. */
class EqualizerView @JvmOverloads constructor(
    ctx: Context, attrs: AttributeSet? = null
) : View(ctx, attrs) {

    var barColor: Int = Color.WHITE
        set(v) { field = v; paint.color = v; invalidate() }

    var playing: Boolean = true
        set(v) { field = v; update(); invalidate() }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val rect = RectF()
    private var t = 0f
    private val phases = floatArrayOf(0f, 0.35f, 0.7f, 0.15f)
    private val speeds = floatArrayOf(1f, 1.6f, 1.2f, 2f)

    private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1400
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { t = it.animatedValue as Float; invalidate() }
    }

    private fun update() {
        if (isAttachedToWindow && playing && isShown) {
            if (!anim.isStarted) anim.start()
        } else {
            anim.cancel()
        }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); update() }
    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }
    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility); update()
    }

    override fun onDraw(canvas: Canvas) {
        val n = 4
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val gap = w / (n * 2f - 1f) * 0.8f
        val bw = (w - gap * (n - 1)) / n
        val minH = h * 0.22f
        for (i in 0 until n) {
            val k = if (playing) 0.5f + 0.5f * sin(2.0 * PI * (t * speeds[i] + phases[i])).toFloat() else 0f
            val bh = minH + (h - minH) * k
            val left = i * (bw + gap)
            rect.set(left, (h - bh) / 2f, left + bw, (h + bh) / 2f)
            canvas.drawRoundRect(rect, bw / 2f, bw / 2f, paint)
        }
    }
}
