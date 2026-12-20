package com.faceguidecamera.app.camera

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.atan2

/**
 * Real-time offline 3-axis gravity tilt monitor for detecting:
 * 1. Camera pitch: low-angle ("มุมเสย") vs eye-level ("ระดับสายตา") vs high-angle ("มุมกด")
 * 2. Phone horizon roll: tilted left ("มือถือเอียงซ้าย") vs tilted right ("มือถือเอียงขวา")
 */
class CameraTiltMonitor(context: Context) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val tiltSensor: Sensor? =
        sensorManager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private var smoothGx = 0f
    private var smoothGy = 9.81f
    private var smoothGz = 0f
    private var hasSample = false

    @Volatile
    private var screenTiltUpDeg = 0f

    @Volatile
    private var phoneRollLeftDeg = 0f

    fun start() {
        val sensor = tiltSensor ?: return
        sensorManager?.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)
    }

    fun stop() {
        sensorManager?.unregisterListener(this)
    }

    /**
     * Positive (> 0°): Lens pointing UPWARD (low angle / "มุมเสย")
     * Zero (~0°): Lens horizontal at Eye Level ("ระดับสายตา")
     * Negative (< 0°): Lens pointing DOWNWARD (high angle / "มุมกด")
     */
    fun getCameraLensPitchUpDegrees(isFrontCamera: Boolean): Float {
        return computeLensPitchUp(screenTiltUpDeg, isFrontCamera)
    }

    /**
     * Positive (> 0°): Top of phone leaned LEFT ("มือถือเอียงซ้าย")
     * Zero (~0°): Horizon level ("ตั้งตรง")
     * Negative (< 0°): Top of phone leaned RIGHT ("มือถือเอียงขวา")
     */
    fun getPhoneRollLeftDegrees(): Float = phoneRollLeftDeg

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || event.values.size < 3) return
        val gx = event.values[0]
        val gy = event.values[1]
        val gz = event.values[2]
        if (!hasSample) {
            smoothGx = gx
            smoothGy = gy
            smoothGz = gz
            hasSample = true
        } else {
            val alpha = 0.22f
            smoothGx += alpha * (gx - smoothGx)
            smoothGy += alpha * (gy - smoothGy)
            smoothGz += alpha * (gz - smoothGz)
        }
        val safeGy = smoothGy.coerceAtLeast(0.5f).toDouble()
        screenTiltUpDeg = Math.toDegrees(atan2(smoothGz.toDouble(), safeGy)).toFloat().coerceIn(-89f, 89f)
        phoneRollLeftDeg = Math.toDegrees(atan2(smoothGx.toDouble(), safeGy)).toFloat().coerceIn(-89f, 89f)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // Not needed
    }

    companion object {
        fun computeLensPitchUp(screenTiltUpDeg: Float, isFrontCamera: Boolean): Float {
            return if (isFrontCamera) screenTiltUpDeg else -screenTiltUpDeg
        }
    }
}
