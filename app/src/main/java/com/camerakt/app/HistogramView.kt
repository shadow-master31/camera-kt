package com.camerakt.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

/** Brightness spread of the preview: shadows on the left, highlights on the right. */
class HistogramView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    private val paint = Paint().apply { color = 0xDDFFFFFF.toInt() }
    private var bins = IntArray(48)

    fun show(frame: Bitmap) {
        val small = Bitmap.createScaledBitmap(frame, 72, 96, false)
        val pixels = IntArray(small.width * small.height)
        small.getPixels(pixels, 0, small.width, 0, 0, small.width, small.height)
        val next = IntArray(48)
        for (p in pixels) {
            val light = (Color.red(p) * 3 + Color.green(p) * 6 + Color.blue(p)) / 10
            next[light * next.size / 256]++
        }
        bins = next
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(0x66000000)
        val top = bins.maxOrNull()?.coerceAtLeast(1) ?: return
        val step = width / bins.size.toFloat()
        bins.forEachIndexed { i, count ->
            canvas.drawRect(i * step, height - height * count / top.toFloat(), (i + 1) * step, height.toFloat(), paint)
        }
    }
}
