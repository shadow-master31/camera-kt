package com.camerakt.app.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView

/** The dark theme used by every control. Yellow marks only selected states. */
object Palette {
    const val BACKGROUND = 0xFF101114.toInt()
    const val SURFACE = 0xFF202227.toInt()
    const val ACCENT = 0xFFF5CE38.toInt()
    const val TEXT = 0xFFFFFFFF.toInt()
    const val TEXT_DIM = 0xFFA6A6AA.toInt()
    const val BORDER = 0xFF34363D.toInt()
    const val FLOATING = 0xD925272C.toInt()
    const val PANEL = 0xE6202227.toInt()
}

fun Context.dp(value: Int) = (value * resources.displayMetrics.density).toInt()

fun Context.rounded(fill: Int, radius: Int = 14, stroke: Int? = null) = GradientDrawable().apply {
    setColor(fill)
    cornerRadius = dp(radius).toFloat()
    if (stroke != null) setStroke(dp(1), stroke)
}

/** Theme ripple for a borderless control. */
fun Context.ripple(): Int {
    val value = TypedValue()
    theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, value, true)
    return value.resourceId
}

fun Context.label(value: String, size: Float = 14f, color: Int = Palette.TEXT) = TextView(this).also {
    it.text = value
    it.textSize = size
    it.setTextColor(color)
}

fun Context.choiceChip(value: String, selected: Boolean, onClick: () -> Unit) =
    label(value, 13f, if (selected) Palette.ACCENT else Palette.TEXT).also {
        it.gravity = Gravity.CENTER
        it.minWidth = dp(48)
        it.minHeight = dp(48)
        it.setPadding(dp(14), 0, dp(14), 0)
        it.background = rounded(Palette.FLOATING, 12, if (selected) Palette.ACCENT else Palette.BORDER)
        it.isSelected = selected
        it.isClickable = true
        it.isFocusable = true
        it.setOnClickListener { onClick() }
    }

fun LinearLayout.addChip(value: String, selected: Boolean, onClick: () -> Unit) {
    val params = LinearLayout.LayoutParams(-2, -2)
    params.setMargins(context.dp(3), context.dp(3), context.dp(3), context.dp(3))
    addView(context.choiceChip(value, selected, onClick), params)
}

/** Adds a horizontally scrolling row to a vertical container and returns the row. */
fun LinearLayout.addScrollRow(): LinearLayout {
    val row = LinearLayout(context)
    val scroll = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        addView(row)
    }
    addView(scroll, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL })
    return row
}

fun Context.slider(max: Int, start: Int, onChange: (Int) -> Unit) = SeekBar(this).apply {
    this.max = max
    progress = start
    minimumHeight = dp(48)
    progressTintList = ColorStateList.valueOf(Palette.ACCENT)
    thumbTintList = ColorStateList.valueOf(Palette.ACCENT)
    setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(s: SeekBar, value: Int, fromUser: Boolean) {
            if (fromUser) onChange(value)
        }
        override fun onStartTrackingTouch(s: SeekBar) {}
        override fun onStopTrackingTouch(s: SeekBar) {}
    })
}
