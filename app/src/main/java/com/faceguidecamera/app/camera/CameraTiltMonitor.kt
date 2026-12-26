package com.faceguidecamera.app.camera

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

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

    @Volatile
    private var backCameraDownwardDeg = 0f

    @Volatile
    private var landscapeHorizonRollDeg = 0f

    @Volatile
    private var landscapeLensPitchUpDeg = 0f

    @Volatile
    private var isDeviceLandscape = false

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

    /**
     * Back camera downward tilt toward a table/food:
     * 0° = vertical eye-level, +45° = angled 45° down at food, +90° = flat top-down (Flat Lay).
     */
    fun getBackCameraDownwardAngleDegrees(): Float = backCameraDownwardDeg

    /** True when user holds the phone horizontally for wide landscape scenery shots. */
    fun isDeviceHeldLandscape(): Boolean = isDeviceLandscape

    /** Horizon roll error (0° = level) working seamlessly in BOTH Portrait and Landscape orientation! */
    fun getLandscapeHorizonRollDegrees(): Float = landscapeHorizonRollDeg

    /** Back camera pitch for Landscape mode (+ = pointing up at sky, - = pointing down at ground, 0° = eye-level). */
    fun getLandscapeLensPitchUpDegrees(): Float = landscapeLensPitchUpDeg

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

        // Food/Object downward tilt: gz > 0 when screen faces UP (back camera pointing DOWN at table)
        val inPlaneVertical = hypot(smoothGx.toDouble(), smoothGy.coerceAtLeast(0f).toDouble()).coerceAtLeast(0.05)
        backCameraDownwardDeg = Math.toDegrees(atan2(smoothGz.toDouble(), inPlaneVertical)).toFloat().coerceIn(-89f, 90f)

        // Landscape/Scenery orientation-aware horizon & pitch (works in Portrait AND Landscape hold!)
        val absX = abs(smoothGx)
        val absY = abs(smoothGy)
        isDeviceLandscape = absX > absY * 1.15f
        val gInPlane = hypot(smoothGx.toDouble(), smoothGy.toDouble()).coerceAtLeast(0.5)
        landscapeLensPitchUpDeg = (-Math.toDegrees(atan2(smoothGz.toDouble(), gInPlane))).toFloat().coerceIn(-89f, 89f)
        landscapeHorizonRollDeg = if (isDeviceLandscape) {
            // In landscape, gravity along X is main vertical; residual Y is horizon tilt
            val signX = if (smoothGx >= 0f) 1.0 else -1.0
            Math.toDegrees(atan2(-smoothGy.toDouble() * signX, absX.coerceAtLeast(0.5f).toDouble())).toFloat().coerceIn(-89f, 89f)
        } else {
            phoneRollLeftDeg
        }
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
