package com.camerakt.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorMatrixColorFilter
import android.view.Gravity
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.camera.core.ExposureState
import com.camerakt.app.PhotoFilter
import com.camerakt.app.R
import java.util.Locale

/** Compact exposure slider using the camera's own range and step, with a reset button. */
fun exposureControl(context: Context, state: ExposureState, onChange: (Int) -> Unit): LinearLayout {
    val range = state.exposureCompensationRange
    val step = state.exposureCompensationStep.toFloat()
    fun name(index: Int) = String.format(Locale.US, "EV %+.1f", index * step)

    val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
    val value = context.label(name(state.exposureCompensationIndex), 13f)
    val bar = context.slider(range.upper - range.lower, state.exposureCompensationIndex - range.lower) {
        onChange(it + range.lower)
        value.text = name(it + range.lower)
    }
    val reset = ImageButton(context).apply {
        setImageResource(R.drawable.ic_reset)
        setBackgroundResource(context.ripple())
        contentDescription = "Reset exposure"
        setOnClickListener {
            bar.progress = -range.lower
            value.text = name(0)
            onChange(0)
        }
    }
    row.addView(value, LinearLayout.LayoutParams(context.dp(72), -2))
    row.addView(bar, LinearLayout.LayoutParams(0, context.dp(48), 1f))
    row.addView(reset, LinearLayout.LayoutParams(context.dp(48), context.dp(48)))
    return row
}

/** Filter thumbnails made from the current picture with the same matrix used when saving. */
fun addFilterSelector(panel: LinearLayout, frame: Bitmap?, selected: PhotoFilter, onPick: (PhotoFilter) -> Unit) {
    val context = panel.context
    val row = panel.addScrollRow()
    val sample = frame?.let { Bitmap.createScaledBitmap(it, 96, 128, true) }
    PhotoFilter.values().forEach { filter ->
        val on = filter == selected
        val item = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            isFocusable = true
            contentDescription = "${filter.label} filter"
            isSelected = on
            setOnClickListener { onPick(filter) }
        }
        val image = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setPadding(context.dp(2), context.dp(2), context.dp(2), context.dp(2))
            background = context.rounded(Palette.BORDER, 12, if (on) Palette.ACCENT else null)
            clipToOutline = true
            setImageBitmap(sample)
            colorFilter = filter.matrix?.let { ColorMatrixColorFilter(it) }
        }
        item.addView(image, LinearLayout.LayoutParams(context.dp(56), context.dp(64)))
        item.addView(context.label(filter.label, 12f, if (on) Palette.ACCENT else Palette.TEXT))
        val params = LinearLayout.LayoutParams(-2, -2)
        params.setMargins(context.dp(4), context.dp(4), context.dp(4), context.dp(4))
        row.addView(item, params)
    }
}
