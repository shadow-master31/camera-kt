package com.camerakt.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import kotlin.math.max
import kotlin.math.min

/** Optional rule-of-thirds grid and centre crosshair, kept inside the picture area. */
class GuidesOverlay(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    private val paint = Paint().apply { color = 0x88FFFFFF.toInt(); strokeWidth = 2f }

    var grid = false
        set(value) { field = value; invalidate() }
    var crosshair = false
        set(value) { field = value; invalidate() }
    /** Width divided by height of the picture. */
    var aspect = 3f / 4f
        set(value) { field = value; invalidate() }

    /** True when the picture is scaled to cover the screen, with its edges off screen. */
    var filled = true
        set(value) { field = value; invalidate() }

    override fun onDraw(canvas: Canvas) {
        val w = if (filled) max(width.toFloat(), height * aspect) else min(width.toFloat(), height * aspect)
        val h = w / aspect
        val left = (width - w) / 2
        val top = (height - h) / 2
        if (grid) {
            for (i in 1..2) {
                val x = left + w * i / 3
                val y = top + h * i / 3
                canvas.drawLine(x, top, x, top + h, paint)
                canvas.drawLine(left, y, left + w, y, paint)
            }
        }
        if (crosshair) {
            val x = width / 2f
            val y = height / 2f
            val arm = context.dp(12).toFloat()
            canvas.drawLine(x - arm, y, x + arm, y, paint)
            canvas.drawLine(x, y - arm, x, y + arm, paint)
        }
    }
}
