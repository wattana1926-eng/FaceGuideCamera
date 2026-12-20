package com.faceguidecamera.app.guidance

import com.faceguidecamera.app.review.PhotoQualityReport
import com.faceguidecamera.app.settings.BlinkGuardMode
import com.faceguidecamera.app.settings.CaptureMode
import com.faceguidecamera.app.settings.FramingPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceAlignmentEvaluatorTest {

    @Test
    fun noFaceReturnsNoFacePrompt() {
        val evaluator = FaceAlignmentEvaluator()
        val result = evaluator.evaluate(
            faces = emptyList(),
            isFrontCamera = true,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 1500L,
            nowMs = 1000L
        )
        assertEquals(GuidanceState.NO_FACE, result.state)
        assertFalse(result.isAligned)
        assertFalse(result.shouldTriggerAutoCapture)
    }

    @Test
    fun frontCameraMirrorsHorizontalDirectionsCorrectly() {
        val evaluator = FaceAlignmentEvaluator()
        val face = NormalizedFace(left = 0.65f, top = 0.18f, right = 0.95f, bottom = 0.52f)
        val result = evaluator.evaluate(
            faces = listOf(face),
            isFrontCamera = true,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 1500L,
            nowMs = 1000L
        )
        assertEquals(GuidanceState.MOVE_LEFT, result.state)
        assertTrue("Expected left stereo pan, got ${result.stereoPan}", result.stereoPan < -0.2f)
    }

    @Test
    fun backCameraDoesNotMirrorHorizontalDirections() {
        val evaluator = FaceAlignmentEvaluator()
        val face = NormalizedFace(left = 0.65f, top = 0.18f, right = 0.95f, bottom = 0.52f)
        val result = evaluator.evaluate(
            faces = listOf(face),
            isFrontCamera = false,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 1500L,
            nowMs = 1000L
        )
        assertEquals(GuidanceState.MOVE_RIGHT, result.state)
        assertTrue("Expected right stereo pan, got ${result.stereoPan}", result.stereoPan > 0.2f)
    }

    @Test
    fun blinkGuardDefaultOffAllowsClosedEyesToAutoCapture() {
        val evaluator = FaceAlignmentEvaluator()
        // Blind user who cannot open eyes (or wears sunglasses)
        val closedEyeFace = NormalizedFace(
            left = 0.32f, top = 0.18f, right = 0.68f, bottom = 0.52f,
            leftEyeOpenProbability = 0.02f,
            rightEyeOpenProbability = 0.01f
        )

        val hold = evaluator.evaluate(
            faces = listOf(closedEyeFace),
            isFrontCamera = true,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 2000L,
            nowMs = 1000L,
            blinkGuardMode = BlinkGuardMode.OFF
        )
        assertEquals(GuidanceState.ALIGNED_HOLDING, hold.state)
        assertEquals(3, hold.countdownNumber)
        assertFalse(hold.eyesOpenChecked)

        val holdMid = evaluator.evaluate(
            faces = listOf(closedEyeFace),
            isFrontCamera = true,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 2000L,
            nowMs = 1900L,
            blinkGuardMode = BlinkGuardMode.OFF
        )
        assertEquals(2, holdMid.countdownNumber)

        val holdEnd = evaluator.evaluate(
            faces = listOf(closedEyeFace),
            isFrontCamera = true,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 2000L,
            nowMs = 2700L,
            blinkGuardMode = BlinkGuardMode.OFF
        )
        assertEquals(1, holdEnd.countdownNumber)

        val capture = evaluator.evaluate(
            faces = listOf(closedEyeFace),
            isFrontCamera = true,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 2000L,
            nowMs = 3100L,
            blinkGuardMode = BlinkGuardMode.OFF
        )
        assertEquals(GuidanceState.AUTO_CAPTURE_NOW, capture.state)
        assertTrue(capture.shouldTriggerAutoCapture)
    }

    @Test
    fun blinkGuardBackCameraOnlyIgnoresFrontAndGuardsBack() {
        val evaluator = FaceAlignmentEvaluator()
        val closedEyeFace = NormalizedFace(
            left = 0.32f, top = 0.18f, right = 0.68f, bottom = 0.52f,
            leftEyeOpenProbability = 0.05f,
            rightEyeOpenProbability = 0.05f
        )

        val frontResult = evaluator.evaluate(
            faces = listOf(closedEyeFace),
            isFrontCamera = true,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 2000L,
            nowMs = 1000L,
            blinkGuardMode = BlinkGuardMode.BACK_CAMERA_ONLY
        )
        assertEquals(GuidanceState.ALIGNED_HOLDING, frontResult.state)

        // Brief natural blink (< 450ms) on back camera must NOT trigger rapid EYES_CLOSED chatter
        val briefBlink = evaluator.evaluate(
            faces = listOf(closedEyeFace),
            isFrontCamera = false,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 2000L,
            nowMs = 2000L,
            blinkGuardMode = BlinkGuardMode.BACK_CAMERA_ONLY
        )
        assertEquals(GuidanceState.ALIGNED_HOLDING, briefBlink.state)

        // Sustained closed eyes (>= 450ms) triggers EYES_CLOSED
        val backResult = evaluator.evaluate(
            faces = listOf(closedEyeFace),
            isFrontCamera = false,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 2000L,
            nowMs = 2500L,
            blinkGuardMode = BlinkGuardMode.BACK_CAMERA_ONLY
        )
        assertEquals(GuidanceState.EYES_CLOSED, backResult.state)
        assertFalse(backResult.shouldTriggerAutoCapture)
    }

    @Test
    fun smileShutterWaitsForSmileWhenEnabled() {
        val evaluator = FaceAlignmentEvaluator()
        val neutralFace = NormalizedFace(
            left = 0.32f, top = 0.18f, right = 0.68f, bottom = 0.52f,
            smilingProbability = 0.15f
        )
        val waiting = evaluator.evaluate(
            faces = listOf(neutralFace),
            isFrontCamera = true,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 1500L,
            nowMs = 1000L,
            smileShutterEnabled = true
        )
        assertEquals(GuidanceState.WAIT_FOR_SMILE, waiting.state)

        val smilingFace = neutralFace.copy(smilingProbability = 0.85f)
        val aligned = evaluator.evaluate(
            faces = listOf(smilingFace),
            isFrontCamera = true,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 3000L,
            nowMs = 1500L,
            smileShutterEnabled = true
        )
        assertEquals(GuidanceState.ALIGNED_HOLDING, aligned.state)
        assertEquals("Smile Shutter must NOT show 3-2-1 countdown", null, aligned.countdownNumber)
        assertFalse(aligned.shouldTriggerAutoCapture)

        // Captures immediately after brief 300ms smile stabilization without waiting 3 seconds!
        val instantSnap = evaluator.evaluate(
            faces = listOf(smilingFace),
            isFrontCamera = true,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 3000L,
            nowMs = 1850L,
            smileShutterEnabled = true
        )
        assertEquals(GuidanceState.AUTO_CAPTURE_NOW, instantSnap.state)
        assertTrue(instantSnap.shouldTriggerAutoCapture)
    }

    @Test
    fun groupPhotoEvaluatesMultiFaceEdgesAndAlignment() {
        val evaluator = FaceAlignmentEvaluator()
        // Two well-framed faces in back camera
        val f1 = NormalizedFace(left = 0.18f, top = 0.32f, right = 0.44f, bottom = 0.62f)
        val f2 = NormalizedFace(left = 0.56f, top = 0.32f, right = 0.82f, bottom = 0.62f)

        val alignedGroup = evaluator.evaluate(
            faces = listOf(f1, f2),
            isFrontCamera = false,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 3000L,
            nowMs = 1000L
        )
        assertEquals(GuidanceState.GROUP_ALIGNED_HOLDING, alignedGroup.state)
        assertEquals(2, alignedGroup.faceCount)
        assertEquals(3, alignedGroup.countdownNumber)

        // Person clipped on left edge
        val edgeLeft = NormalizedFace(left = 0.01f, top = 0.32f, right = 0.25f, bottom = 0.62f)
        val edgeResult = evaluator.evaluate(
            faces = listOf(edgeLeft, f2),
            isFrontCamera = false,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 3000L,
            nowMs = 2000L
        )
        assertEquals(GuidanceState.GROUP_EDGE_LEFT, edgeResult.state)
    }

    @Test
    fun photoQualityReportRespectsEyesCheckedFlag() {
        val reportWithoutEyeCheck = PhotoQualityReport(
            fileName = "FaceGuide_1.jpg",
            faceCount = 1,
            isAligned = true,
            averageLuma = 120f,
            sharpnessScore = 20f,
            isSmiling = true,
            eyesChecked = false,
            eyesOpen = false
        )
        val summary = reportWithoutEyeCheck.buildThaiSummary()
        assertFalse("Must not mention eyes when blink guard is OFF", summary.contains("หลับตา"))
        assertTrue(summary.contains("รอยยิ้มสวยงาม"))
        assertTrue(summary.contains("มุมกล้องระดับสายตาสวยงาม"))
    }

    @Test
    fun eyeLevelGuardDetectsLowAngleHighAngleAndHeadPitch() {
        val evaluator = FaceAlignmentEvaluator()
        val centeredFace = NormalizedFace(left = 0.32f, top = 0.18f, right = 0.68f, bottom = 0.52f)

        // Front camera tilted upward +20° -> low-angle ("มุมเสย")
        val lowFrontPitch = com.faceguidecamera.app.camera.CameraTiltMonitor.computeLensPitchUp(20f, isFrontCamera = true)
        val lowResult = evaluator.evaluate(
            faces = listOf(centeredFace),
            isFrontCamera = true,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 3000L,
            nowMs = 1000L,
            cameraLensPitchUpDeg = lowFrontPitch,
            eyeLevelGuardEnabled = true
        )
        assertEquals(GuidanceState.CAMERA_LOW_ANGLE, lowResult.state)
        assertEquals(CameraAngleQuality.LOW_ANGLE, lowResult.cameraAngleQuality)
        assertFalse(lowResult.isAligned)

        // Back camera with screen tilted down -22° -> back lens pointing UP +22° -> low-angle ("มุมเสย")
        val lowBackPitch = com.faceguidecamera.app.camera.CameraTiltMonitor.computeLensPitchUp(-22f, isFrontCamera = false)
        val lowBackResult = evaluator.evaluate(
            faces = listOf(centeredFace),
            isFrontCamera = false,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 3000L,
            nowMs = 2000L,
            cameraLensPitchUpDeg = lowBackPitch,
            eyeLevelGuardEnabled = true
        )
        assertEquals(GuidanceState.CAMERA_LOW_ANGLE, lowBackResult.state)

        // Head chin tilted up (+24°) -> ask to lower chin
        val chinUpFace = centeredFace.copy(headEulerAngleX = 24f)
        val chinDownPrompt = evaluator.evaluate(
            faces = listOf(chinUpFace),
            isFrontCamera = true,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 3000L,
            nowMs = 3000L,
            cameraLensPitchUpDeg = 0f,
            eyeLevelGuardEnabled = true
        )
        assertEquals(GuidanceState.HEAD_CHIN_DOWN, chinDownPrompt.state)

        // Eye-level phone (4°) and straight head -> aligned & starts 3-2-1 countdown!
        val eyeLevelResult = evaluator.evaluate(
            faces = listOf(centeredFace),
            isFrontCamera = true,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 3000L,
            nowMs = 4000L,
            cameraLensPitchUpDeg = 4f,
            eyeLevelGuardEnabled = true
        )
        assertEquals(GuidanceState.ALIGNED_HOLDING, eyeLevelResult.state)
        assertEquals(CameraAngleQuality.EYE_LEVEL, eyeLevelResult.cameraAngleQuality)
        assertEquals(3, eyeLevelResult.countdownNumber)
    }

    @Test
    fun phoneHorizonRollGuardAllowsMildTiltForAutoLevelAndWarnsSevereTiltWithHysteresis() {
        val evaluator = FaceAlignmentEvaluator()
        val centeredFace = NormalizedFace(left = 0.30f, top = 0.20f, right = 0.70f, bottom = 0.54f)

        // Mild natural hand tilt (+9.5°) must NOT block capture (Auto-Level straightens on save!)
        val mildTilt = evaluator.evaluate(
            faces = listOf(centeredFace),
            isFrontCamera = true,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 3000L,
            nowMs = 500L,
            phoneRollLeftDeg = 9.5f
        )
        assertEquals(GuidanceState.ALIGNED_HOLDING, mildTilt.state)
        assertTrue(mildTilt.isAligned)

        // Severe phone roll left (+16°) -> warns user to straighten phone
        val tiltLeft = evaluator.evaluate(
            faces = listOf(centeredFace),
            isFrontCamera = true,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 3000L,
            nowMs = 1000L,
            phoneRollLeftDeg = 16.0f
        )
        assertEquals(GuidanceState.PHONE_TILTED_LEFT, tiltLeft.state)
        assertFalse(tiltLeft.isAligned)

        // Hysteresis keeps alert active at +12° (> 10.5° exit threshold) to prevent chatter
        val hysteresisHold = evaluator.evaluate(
            faces = listOf(centeredFace),
            isFrontCamera = true,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 3000L,
            nowMs = 1500L,
            phoneRollLeftDeg = 12.0f
        )
        assertEquals(GuidanceState.PHONE_TILTED_LEFT, hysteresisHold.state)

        // Dropping to +8° (< 10.5°) clears alert cleanly
        val cleared = evaluator.evaluate(
            faces = listOf(centeredFace),
            isFrontCamera = true,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 3000L,
            nowMs = 2000L,
            phoneRollLeftDeg = 8.0f
        )
        assertEquals(GuidanceState.ALIGNED_HOLDING, cleared.state)

        // Severe phone roll right (-16°) -> warns user
        val tiltRight = evaluator.evaluate(
            faces = listOf(centeredFace),
            isFrontCamera = true,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 3000L,
            nowMs = 2500L,
            phoneRollLeftDeg = -16.0f
        )
        assertEquals(GuidanceState.PHONE_TILTED_RIGHT, tiltRight.state)
        assertFalse(tiltRight.isAligned)
    }

    @Test
    fun halfBodyRuleOfThirdsSupportsRealArmLengthAndCloseUp() {
        val evaluator = FaceAlignmentEvaluator()

        // Realistic front-camera arm-length selfie face (width = 0.48, centerY = 0.37) MUST align!
        val armLengthSelfie = NormalizedFace(left = 0.26f, top = 0.20f, right = 0.74f, bottom = 0.54f)
        val okArmLength = evaluator.evaluate(
            faces = listOf(armLengthSelfie),
            isFrontCamera = true,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 3000L,
            nowMs = 500L,
            framingPreset = FramingPreset.HALF_BODY
        )
        assertEquals(GuidanceState.ALIGNED_HOLDING, okArmLength.state)

        // Face placed too low (centerY = 0.56, collar cut off) -> prompts MOVE_DOWN in HALF_BODY
        val lowFace = NormalizedFace(left = 0.32f, top = 0.39f, right = 0.68f, bottom = 0.73f)
        val lowResult = evaluator.evaluate(
            faces = listOf(lowFace),
            isFrontCamera = true,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 3000L,
            nowMs = 1000L,
            framingPreset = FramingPreset.HALF_BODY
        )
        assertEquals(GuidanceState.MOVE_DOWN, lowResult.state)

        // Very close face (width = 0.60) -> TOO_CLOSE in HALF_BODY, but OK in front CLOSE_UP (max 0.66)
        val veryCloseFace = NormalizedFace(left = 0.20f, top = 0.22f, right = 0.80f, bottom = 0.60f)
        val tooCloseHalfBody = evaluator.evaluate(
            faces = listOf(veryCloseFace),
            isFrontCamera = true,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 3000L,
            nowMs = 2000L,
            framingPreset = FramingPreset.HALF_BODY
        )
        assertEquals(GuidanceState.TOO_CLOSE, tooCloseHalfBody.state)

        val okCloseUp = evaluator.evaluate(
            faces = listOf(veryCloseFace),
            isFrontCamera = true,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 3000L,
            nowMs = 3000L,
            framingPreset = FramingPreset.CLOSE_UP
        )
        assertEquals(GuidanceState.ALIGNED_HOLDING, okCloseUp.state)

        // Headroom guard: top of head clipped (top = 0.03 < 0.06) -> MOVE_UP
        val clippedHead = NormalizedFace(left = 0.32f, top = 0.03f, right = 0.68f, bottom = 0.37f)
        val headroomResult = evaluator.evaluate(
            faces = listOf(clippedHead),
            isFrontCamera = true,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 3000L,
            nowMs = 4000L,
            framingPreset = FramingPreset.HALF_BODY
        )
        assertEquals(GuidanceState.MOVE_UP, headroomResult.state)
    }

    @Test
    fun autoLevelHorizonZoomGuaranteesZeroBlackCorners() {
        assertFalse(com.faceguidecamera.app.camera.FaceGuideCameraController.shouldApplyAutoLevel(1.8f))
        assertTrue(com.faceguidecamera.app.camera.FaceGuideCameraController.shouldApplyAutoLevel(8.5f))
        assertTrue(com.faceguidecamera.app.camera.FaceGuideCameraController.shouldApplyAutoLevel(-13.0f))
        assertFalse(com.faceguidecamera.app.camera.FaceGuideCameraController.shouldApplyAutoLevel(18.0f))

        val zoom10 = com.faceguidecamera.app.camera.FaceGuideCameraController.computeAutoLevelZoomFactor(3000, 4000, 10f)
        assertTrue("10° auto-level on 3:4 photo needs ~1.22x zoom, got $zoom10", zoom10 in 1.21f..1.25f)
    }
}
