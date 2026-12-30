package com.camerakt.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.util.AttributeSet
import android.view.View
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

/** A horizon line that turns green when the phone is level. */
class LevelOverlay(context: Context, attrs: AttributeSet?) : View(context, attrs), SensorEventListener {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 4f }
    private val sensors = context.getSystemService(SensorManager::class.java)
    private var angle = 0f
    private var flat = true

    fun start() {
        sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let {
            sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
    }

    fun stop() = sensors.unregisterListener(this)

    override fun onSensorChanged(event: SensorEvent) {
        val x = event.values[0]
        val y = event.values[1]
        flat = hypot(x, y) < 4f
        val target = Math.toDegrees(atan2(x, y).toDouble()).toFloat()
        var change = target - angle
        if (change > 180) change -= 360
        if (change < -180) change += 360
        angle += change * 0.3f
        invalidate()
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {}

    override fun onDraw(canvas: Canvas) {
        if (flat) return
        val level = abs(angle - (angle / 90).roundToInt() * 90) < 1f
        paint.color = if (level) 0xFF34C759.toInt() else 0xAAFFFFFF.toInt()
        val x = width / 2f
        val y = height / 2f
        canvas.rotate(angle, x, y)
        canvas.drawLine(x - width / 6f, y, x + width / 6f, y, paint)
    }
}
