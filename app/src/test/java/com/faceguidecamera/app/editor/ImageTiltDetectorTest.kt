package com.faceguidecamera.app.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class ImageTiltDetectorTest {

    @Test
    fun faceMeshEyeAxisDetectsExactClockwiseAndCounterClockwiseTilt() {
        // Right eye lower than left eye by tan(10°) -> image tilted RIGHT (+10° clockwise)
        val dx = 100f
        val dyRightTilt = (dx * kotlin.math.tan(Math.toRadians(10.0))).toFloat()
        val meshTiltedRight = FaceMeshGeometry(
            faceOval = emptyList(),
            leftEye = listOf(Point2D(200f, 300f)),
            rightEye = listOf(Point2D(200f + dx, 300f + dyRightTilt)),
            leftBrow = emptyList(),
            rightBrow = emptyList(),
            lipPolygon = emptyList(),
            faceLeft = 150f, faceTop = 200f, faceRight = 350f, faceBottom = 450f
        )

        val degRight = ImageTiltDetector.detectFromFaceEyes(meshTiltedRight)!!
        assertEquals(10f, degRight, 0.2f)

        val fusedRight = ImageTiltDetector.fuseTiltEstimates(degRight, null, 0f, 0f)
        assertTrue(fusedRight.isTilted)
        assertTrue(fusedRight.isTiltedRight)
        assertEquals(-10f, fusedRight.correctionDegrees, 0.2f) // Rotate counter-clockwise to level!

        // Right eye higher than left eye (-8°) -> image tilted LEFT (-8° counter-clockwise)
        val dyLeftTilt = -(dx * kotlin.math.tan(Math.toRadians(8.0))).toFloat()
        val meshTiltedLeft = meshTiltedRight.copy(
            rightEye = listOf(Point2D(200f + dx, 300f + dyLeftTilt))
        )
        val degLeft = ImageTiltDetector.detectFromFaceEyes(meshTiltedLeft)!!
        assertEquals(-8f, degLeft, 0.2f)

        val fusedLeft = ImageTiltDetector.fuseTiltEstimates(degLeft, null, 0f, 0f)
        assertTrue(fusedLeft.isTilted)
        assertTrue(fusedLeft.isTiltedLeft)
        assertEquals(8f, fusedLeft.correctionDegrees, 0.2f) // Rotate clockwise to level!
    }

    @Test
    fun sceneHorizonDetectorDetectsTiltedNonFaceGalleryPhoto() {
        val w = 160
        val h = 160
        val targetTiltDeg = 9.0 // Clockwise +9° tilted horizon & vertical building lines
        val rad = Math.toRadians(targetTiltDeg)
        val cosA = cos(rad)
        val sinA = sin(rad)

        // Generate synthetic scene with tilted horizontal stripes & vertical pillars (no face!)
        val luma = FloatArray(w * h)
        val cx = w / 2.0
        val cy = h / 2.0
        for (y in 0 until h) {
            for (x in 0 until w) {
                val dx = x - cx
                val dy = y - cy
                // Inverse rotate into upright scene coords
                val ux = dx * cosA + dy * sinA
                val uy = -dx * sinA + dy * cosA
                val horizBand = if (uy > 0.0) 210f else 60f
                val pillar = if (ux in -45.0..-30.0 || ux in 30.0..45.0) 30f else horizBand
                luma[y * w + x] = pillar
            }
        }

        val (detectedDeg, conf) = ImageTiltDetector.detectFromLumaGrid(luma, w, h)
        assertTrue("Expected high horizon confidence, got $conf", conf >= 0.45f)
        assertEquals("Expected ~+9° tilt, got $detectedDeg", 9.0f, detectedDeg, 1.5f)

        val fused = ImageTiltDetector.fuseTiltEstimates(null, null, detectedDeg, conf)
        assertTrue(fused.isTilted)
        assertEquals(TiltSource.SCENE_HORIZON, fused.source)
        assertTrue("Correction must rotate counter-clockwise (~-9°)", fused.correctionDegrees < -7f)

        // Also test LEFT tilt (-7° counter-clockwise)
        val radLeft = Math.toRadians(-7.0)
        val cosL = cos(radLeft)
        val sinL = sin(radLeft)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val dx = x - cx
                val dy = y - cy
                val ux = dx * cosL + dy * sinL
                val uy = -dx * sinL + dy * cosL
                val horizBand = if (uy > 0.0) 210f else 60f
                val pillar = if (ux in -45.0..-30.0 || ux in 30.0..45.0) 30f else horizBand
                luma[y * w + x] = pillar
            }
        }
        val (detectedLeft, confLeft) = ImageTiltDetector.detectFromLumaGrid(luma, w, h)
        assertTrue("Expected high confidence for left tilt, got $confLeft", confLeft >= 0.45f)
        assertEquals("Expected ~-7° tilt, got $detectedLeft", -7.0f, detectedLeft, 1.5f)
    }

    @Test
    fun fusionPreservesStraightRoomWhenPersonGentlyTiltsHead() {
        val fused = ImageTiltDetector.fuseTiltEstimates(
            faceEyeTiltDeg = 7.0f,
            facePoseTiltDeg = null,
            sceneTiltDeg = 0.5f,
            sceneConfidence = 0.85f
        )
        assertFalse("Straight room + mild 7° head tilt should not falsely tilt the whole room", fused.isTilted)
    }
}
