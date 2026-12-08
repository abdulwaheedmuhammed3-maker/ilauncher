package com.ilauncher.android.wallpaper

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.PI

/**
 * Converts Android's rotation-vector sensor into a bounded, low-pass-filtered
 * tilt value for the wallpaper shader. It does not integrate angular velocity,
 * so it avoids the long-term drift common to a raw gyroscope integrator.
 */
class GyroscopeTiltSensor(context: Context) : SensorEventListener {
    data class Tilt(val x: Float = 0f, val y: Float = 0f)

    private val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val sensor = manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    @Volatile var currentTilt: Tilt = Tilt()
        private set
    val isAvailable: Boolean get() = sensor != null
    @Volatile var onTilt: ((Tilt) -> Unit)? = null

    private val rotationMatrix = FloatArray(9)
    private val orientation = FloatArray(3)
    private var smoothedX = 0f
    private var smoothedY = 0f
    @Volatile private var isRunning = false

    @Synchronized
    fun start() {
        if (isRunning) return
        sensor?.let { isRunning = manager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
    }

    @Synchronized
    fun stop() {
        if (!isRunning) return
        manager.unregisterListener(this)
        isRunning = false
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ROTATION_VECTOR) return
        SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
        SensorManager.getOrientation(rotationMatrix, orientation)

        val maxTilt = (12.0 * PI / 180.0).toFloat()
        val targetX = (orientation[2] / maxTilt).coerceIn(-1f, 1f)
        val targetY = (orientation[1] / maxTilt).coerceIn(-1f, 1f)
        val alpha = 0.16f
        smoothedX += (targetX - smoothedX) * alpha
        smoothedY += (targetY - smoothedY) * alpha
        val tilt = Tilt(smoothedX, smoothedY)
        currentTilt = tilt
        onTilt?.invoke(tilt)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
