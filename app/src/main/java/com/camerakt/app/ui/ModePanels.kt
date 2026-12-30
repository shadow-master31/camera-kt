package com.camerakt.app.ui

import android.content.res.ColorStateList
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import java.util.Locale

/** Manual settings for Pro mode. null means automatic. */
class ProState {
    var iso: Int? = null
    var exposureNs: Long? = null
    var focus: Float? = null
    var whiteBalance = CameraMetadata.CONTROL_AWB_MODE_AUTO
    var selected = "ISO"

    fun reset() {
        iso = null
        exposureNs = null
        focus = null
        whiteBalance = CameraMetadata.CONTROL_AWB_MODE_AUTO
    }
}

/** Night mode choices. 0 seconds means a handheld burst, otherwise one long exposure. */
class NightState {
    var seconds = 0
    var iso = 400
    var frames = 8
    var look = 1
    val gamma get() = LOOKS[look].second

    companion object {
        // Lower gamma lifts shadows more.
        val LOOKS = listOf("Natural" to 0.95, "Bright" to 0.82, "Extra bright" to 0.68)
    }
}

fun speedName(ns: Long) =
    if (ns >= 1_000_000_000L) "${ns / 1_000_000_000L}s" else "1/${1_000_000_000L / ns}"

private fun whiteBalanceName(mode: Int) = when (mode) {
    CameraMetadata.CONTROL_AWB_MODE_AUTO -> "Auto"
    CameraMetadata.CONTROL_AWB_MODE_INCANDESCENT -> "Incandescent"
    CameraMetadata.CONTROL_AWB_MODE_FLUORESCENT -> "Fluorescent"
    CameraMetadata.CONTROL_AWB_MODE_DAYLIGHT -> "Daylight"
    CameraMetadata.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT -> "Cloudy"
    CameraMetadata.CONTROL_AWB_MODE_SHADE -> "Shade"
    else -> "Preset $mode"
}

/**
 * One row of settings and one large control for the selected one.
 * [locked] blocks changes during a capture, [apply] sends values to the camera.
 */
@androidx.annotation.OptIn(markerClass = [ExperimentalCamera2Interop::class])
fun addProPanel(
    panel: LinearLayout, camera: Camera, state: ProState,
    locked: () -> Boolean, apply: () -> Unit, rebuild: () -> Unit
) {
    val context = panel.context
    val info = Camera2CameraInfo.from(camera.cameraInfo)
    val isoRange = info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
    val timeRange = info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
    val nearest = info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
    val balances = info.getCameraCharacteristic(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES)
    val ev = camera.cameraInfo.exposureState
    val step = ev.exposureCompensationStep.toFloat()

    val keys = mutableListOf<String>()
    if (isoRange != null && timeRange != null) keys += listOf("ISO", "Shutter")
    if (ev.isExposureCompensationSupported) keys += "EV"
    if (nearest > 0f) keys += "Focus"
    if (balances != null && balances.size > 1) keys += "WB"
    if (keys.isEmpty()) return
    if (state.selected !in keys) state.selected = keys.first()

    fun value(key: String) = when (key) {
        "ISO" -> state.iso?.toString() ?: "Auto"
        "Shutter" -> state.exposureNs?.let { speedName(it) } ?: "Auto"
        "EV" -> String.format(Locale.US, "%+.1f", ev.exposureCompensationIndex * step)
        "Focus" -> state.focus?.let {
            if (it == 0f) "∞" else String.format(Locale.US, "%.2f m", 1f / it)
        } ?: "Auto"
        else -> whiteBalanceName(state.whiteBalance)
    }

    // Starting points. Long ones appear only if the lens can expose that long.
    val presets = panel.addScrollRow()
    fun preset(name: String, iso: Int, time: Long, distance: Float?) {
        if (isoRange == null || timeRange == null || time > timeRange.upper) return
        presets.addChip(name, false) {
            if (locked()) return@addChip
            state.iso = iso.coerceIn(isoRange.lower, isoRange.upper)
            state.exposureNs = time.coerceAtLeast(timeRange.lower)
            state.focus = if (nearest > 0f) distance else null
            apply()
            rebuild()
        }
    }
    preset("Stars", 1600, 16_000_000_000L, 0f)
    preset("Light trails", 100, 8_000_000_000L, null)
    preset("Action", 800, 2_000_000L, null)

    val heading = context.label("", 13f)
    heading.gravity = Gravity.CENTER
    panel.addView(heading, LinearLayout.LayoutParams(-1, -2))
    fun showValue() { heading.text = "${state.selected}  ${value(state.selected)}" }

    /** A slider whose far left position is automatic. */
    fun manual(count: Int, position: Int, set: (Int?) -> Unit) {
        panel.addView(context.slider(count, position) {
            if (!locked()) {
                set(if (it == 0) null else it - 1)
                apply()
                showValue()
            }
        }, LinearLayout.LayoutParams(-1, context.dp(48)))
    }

    when (state.selected) {
        "ISO" -> isoRange?.let { r ->
            manual(r.upper - r.lower + 1, state.iso?.let { it - r.lower + 1 } ?: 0) { i ->
                state.iso = i?.let { r.lower + it }
            }
        }
        "Shutter" -> timeRange?.let { r ->
            val speeds = listOf(4000, 2000, 1000, 500, 250, 125, 60, 30, 15, 8, 4, 2)
                .map { 1_000_000_000L / it }
                .plus(listOf(1L, 2L, 4L, 8L, 16L, 30L).map { it * 1_000_000_000L })
                .filter { it in r.lower..r.upper }
            manual(speeds.size, speeds.indexOf(state.exposureNs) + 1) { i ->
                state.exposureNs = i?.let { speeds[it] }
            }
        }
        "Focus" -> manual(101, state.focus?.let { (it / nearest * 100).toInt() + 1 } ?: 0) { i ->
            state.focus = i?.let { nearest * it / 100f }
        }
        "EV" -> panel.addView(exposureControl(context, ev) {
            if (!locked()) {
                camera.cameraControl.setExposureCompensationIndex(it)
                heading.text = String.format(Locale.US, "EV  %+.1f", it * step)
            }
        })
        "WB" -> {
            val row = panel.addScrollRow()
            balances?.forEach { mode ->
                row.addChip(whiteBalanceName(mode), state.whiteBalance == mode) {
                    if (!locked()) {
                        state.whiteBalance = mode
                        apply()
                        rebuild()
                    }
                }
            }
        }
    }
    showValue()

    val row = panel.addScrollRow()
    keys.forEach { key -> row.addChip(key, state.selected == key) { state.selected = key; rebuild() } }
    row.addChip("Reset", false) {
        if (locked()) return@addChip
        state.reset()
        camera.cameraControl.setExposureCompensationIndex(0)
        apply()
        rebuild()
    }
}

/** Night choices. Returns the progress bar shown while capturing. */
@androidx.annotation.OptIn(markerClass = [ExperimentalCamera2Interop::class])
fun addNightPanel(
    panel: LinearLayout, camera: Camera, state: NightState,
    locked: () -> Boolean, changed: () -> Unit
): ProgressBar {
    val context = panel.context
    val longest = Camera2CameraInfo.from(camera.cameraInfo)
        .getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)?.upper ?: 0L
    val times = listOf(0, 1, 2, 4, 8, 16, 30).filter { it * 1_000_000_000L <= longest }
    if (state.seconds !in times) state.seconds = 0

    fun choose(change: () -> Unit) {
        if (!locked()) {
            change()
            changed()
        }
    }

    val timeRow = panel.addScrollRow()
    times.forEach { t ->
        timeRow.addChip(if (t == 0) "Handheld" else "${t}s", state.seconds == t) { choose { state.seconds = t } }
    }
    val detail = panel.addScrollRow()
    if (state.seconds == 0) {
        listOf(8, 12, 16).forEach { n ->
            detail.addChip("$n frames", state.frames == n) { choose { state.frames = n } }
        }
    } else {
        listOf(100, 400, 800, 1600).forEach { v ->
            detail.addChip("ISO $v", state.iso == v) { choose { state.iso = v } }
        }
    }
    val looks = panel.addScrollRow()
    NightState.LOOKS.forEachIndexed { i, look ->
        looks.addChip(look.first, state.look == i) { choose { state.look = i } }
    }
    val hint = context.label(
        if (state.seconds == 0) "Hold still. More frames means less noise."
        else "Rest the phone on something. For still scenes.", 12f, Palette.TEXT_DIM
    )
    hint.gravity = Gravity.CENTER
    panel.addView(hint, LinearLayout.LayoutParams(-1, -2))

    return ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).also {
        it.progressTintList = ColorStateList.valueOf(Palette.ACCENT)
        it.visibility = View.INVISIBLE
        panel.addView(it, LinearLayout.LayoutParams(-1, context.dp(6)))
    }
}
