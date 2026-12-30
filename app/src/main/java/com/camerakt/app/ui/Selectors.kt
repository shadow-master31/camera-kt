package com.camerakt.app.ui

import android.graphics.Typeface
import android.view.Gravity
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import java.util.Locale
import kotlin.math.abs

/** Camera modes. The active one is highlighted and scrolled to the middle. */
class ModeSelector(private val scroll: HorizontalScrollView, private val row: LinearLayout) {
    fun show(names: List<String>, selected: Int, onPick: (Int) -> Unit) {
        val context = row.context
        row.removeAllViews()
        names.forEachIndexed { i, name ->
            val item = context.label(name, 14f, if (i == selected) Palette.ACCENT else Palette.TEXT_DIM)
            item.gravity = Gravity.CENTER
            item.minWidth = context.dp(64)
            item.setPadding(context.dp(14), 0, context.dp(14), 0)
            item.isSelected = i == selected
            item.isFocusable = true
            if (i == selected) {
                item.typeface = Typeface.DEFAULT_BOLD
                item.background = context.rounded(Palette.SURFACE, 16)
                item.alpha = 0.4f
                item.animate().alpha(1f).setDuration(180).start()
            }
            item.setOnClickListener { onPick(i) }
            row.addView(item, LinearLayout.LayoutParams(-2, context.dp(48)))
        }
        scroll.post {
            row.getChildAt(selected)?.let {
                scroll.smoothScrollTo(row.left + it.left - (scroll.width - it.width) / 2, 0)
            }
        }
    }
}

/** Zoom steps for the lens in use. Choosing a different sensor happens in settings. */
class ZoomSelector(private val row: LinearLayout) {
    private var levels = emptyList<Float>()

    fun show(available: List<Float>, onPick: (Float) -> Unit) {
        val context = row.context
        levels = available
        row.removeAllViews()
        levels.forEach { z ->
            val item = context.label(name(z), 13f)
            item.gravity = Gravity.CENTER
            item.isFocusable = true
            item.contentDescription = "Zoom ${name(z)}"
            item.setOnClickListener { onPick(z) }
            val params = LinearLayout.LayoutParams(context.dp(48), context.dp(48))
            params.setMargins(context.dp(4), 0, context.dp(4), 0)
            row.addView(item, params)
        }
    }

    /** Marks the step nearest the camera's real zoom, so pinching updates it too. */
    fun highlight(ratio: Float) {
        val context = row.context
        val nearest = levels.indices.minByOrNull { abs(levels[it] - ratio) } ?: return
        levels.indices.forEach { i ->
            val item = row.getChildAt(i) as? android.widget.TextView ?: return@forEach
            val on = i == nearest
            item.text = if (on) name(ratio) else name(levels[i])
            item.setTextColor(if (on) Palette.ACCENT else Palette.TEXT)
            item.isSelected = on
            item.background = context.rounded(Palette.FLOATING, 24, if (on) Palette.ACCENT else null)
        }
    }

    private fun name(z: Float) = String.format(Locale.US, "%.1f", z).removeSuffix(".0") + "×"
}
