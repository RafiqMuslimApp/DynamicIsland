package com.example.dynamicisland

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View

/** شريط تقدّم رفيع قابل للسحب (للتقديم/التأخير في الأغنية) */
class ProgressView @JvmOverloads constructor(
    ctx: Context, attrs: AttributeSet? = null
) : View(ctx, attrs) {

    var progress = 0f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }

    var onSeek: ((Float) -> Unit)? = null
    var onDragging: ((Float) -> Unit)? = null
    var dragging = false
        private set

    private val d = resources.displayMetrics.density
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(60, 255, 255, 255) }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        val h = (if (dragging) 6f else 4f) * d
        val cy = height / 2f
        rect.set(0f, cy - h / 2, width.toFloat(), cy + h / 2)
        canvas.drawRoundRect(rect, h / 2, h / 2, track)
        rect.set(0f, cy - h / 2, width * progress, cy + h / 2)
        canvas.drawRoundRect(rect, h / 2, h / 2, fill)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val f = (e.x / width).coerceIn(0f, 1f)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                dragging = true
                progress = f
                onDragging?.invoke(f)
            }
            MotionEvent.ACTION_UP -> {
                dragging = false
                progress = f
                onSeek?.invoke(f)
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> { dragging = false; invalidate() }
        }
        return true
    }
}
