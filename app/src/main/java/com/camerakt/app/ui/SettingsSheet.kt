package com.camerakt.app.ui

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch

/** A bottom sheet built on a plain Dialog. Tapping outside or pressing Back closes it. */
class SettingsSheet(private val context: Context, private val build: SettingsSheet.() -> Unit) {
    private val content = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(context.dp(20), context.dp(12), context.dp(20), context.dp(24))
    }

    private val dialog = Dialog(context).apply {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(ScrollView(context).apply {
            background = context.rounded(Palette.SURFACE, 20)
            addView(content)
        })
        window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.BOTTOM)
            setWindowAnimations(android.R.style.Animation_InputMethod)
        }
    }

    fun show() {
        refresh()
        dialog.show()
        val height = (context.resources.displayMetrics.heightPixels * 0.7f).toInt()
        dialog.window?.setLayout(-1, height)
    }

    fun dismiss() = dialog.dismiss()

    /** Rebuilds the rows so they show the current values and what the camera now supports. */
    fun refresh() {
        content.removeAllViews()
        build()
    }

    fun group(title: String) {
        val view = context.label(title, 12f, Palette.TEXT_DIM)
        view.setPadding(0, context.dp(20), 0, context.dp(4))
        content.addView(view)
    }

    private fun heading(parent: LinearLayout, title: String, description: String) {
        parent.addView(context.label(title, 16f))
        parent.addView(context.label(description, 13f, Palette.TEXT_DIM))
    }

    fun options(title: String, description: String, names: List<String>, selected: Int, onPick: (Int) -> Unit) {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, context.dp(10), 0, context.dp(4))
        }
        heading(box, title, description)
        val row = box.addScrollRow()
        names.forEachIndexed { i, name -> row.addChip(name, i == selected) { onPick(i); refresh() } }
        content.addView(box)
    }

    fun toggle(title: String, description: String, checked: Boolean, onChange: (Boolean) -> Unit) {
        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = context.dp(64)
        }
        val words = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        heading(words, title, description)
        val control = Switch(context).apply {
            isChecked = checked
            contentDescription = title
            minHeight = context.dp(48)
            setOnCheckedChangeListener { _, value -> onChange(value) }
        }
        row.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(control)
        row.setOnClickListener { control.toggle() }
        content.addView(row)
    }

    fun action(title: String, description: String, onClick: () -> Unit) {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = context.dp(64)
            isFocusable = true
            setOnClickListener { onClick() }
        }
        heading(box, title, description)
        content.addView(box)
    }
}
