package com.faceguidecamera.app.editor

import com.faceguidecamera.app.guidance.NormalizedFace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiPhotoAdvisorTest {

    @Test
    fun backlitPortraitTriggersTargetedFaceRelightingAndBokeh() {
        val diag = AiPhotoDiagnostics(
            faceCount = 1,
            primaryFace = NormalizedFace(0.35f, 0.25f, 0.65f, 0.55f, headEulerAngleZ = 11f),
            overallLuma = 140f,
            faceLuma = 78f,
            backgroundLuma = 195f,
            sharpnessScore = 7.5f,
            colorCastWarmth = -20f,
            hasPersonMask = true
        )

        assertTrue(diag.isBacklit)
        val report = diag.buildDiagnosticThaiReport()
        assertTrue(report.contains("ย้อนแสง"))

        val plan = AiPhotoAdvisor.buildAutoEnhancePlan(diag)
        assertTrue("Expected face relight >= 18", plan.params.faceRelight >= 18)
        assertTrue("Expected portrait blur > 0", plan.params.backgroundBlur > 0)
        assertTrue("Expected auto-straighten", kotlin.math.abs(plan.params.autoStraightenDegrees) >= 3f)
        assertTrue("Expected warm WB fix", plan.params.warmth > 0)
        assertTrue("Expected sharpness boost", plan.params.sharpness >= 40)
        assertTrue(plan.params.isAiAutoEnhanced)
        assertFalse(plan.params.isUnmodified())
    }

    @Test
    fun overexposedPhotoReducesBrightness() {
        val diag = AiPhotoDiagnostics(
            faceCount = 1,
            primaryFace = NormalizedFace(0.35f, 0.25f, 0.65f, 0.55f),
            overallLuma = 225f,
            faceLuma = 215f,
            backgroundLuma = 230f,
            sharpnessScore = 20f,
            colorCastWarmth = 0f,
            hasPersonMask = false
        )

        val plan = AiPhotoAdvisor.buildAutoEnhancePlan(diag)
        assertTrue("Expected brightness reduction", plan.params.brightness < 0)
        assertEquals(0, plan.params.backgroundBlur)
    }

    @Test
    fun smartFaceCropKeepsOffCenterFaceInsideSquareBoundsWithHeadroom() {
        val offCenterFace = NormalizedFace(left = 0.62f, top = 0.12f, right = 0.86f, bottom = 0.36f)
        val crop = AiPhotoAdvisor.computeSmartFaceCropRect(
            imageWidth = 1200,
            imageHeight = 1600,
            targetRatioWOverH = 1.0f,
            primaryFace = offCenterFace
        )

        assertEquals(1200, crop.width)
        assertEquals(1200, crop.height)
        assertTrue(crop.left >= 0 && crop.left + crop.width <= 1200)
        assertTrue(crop.top >= 0 && crop.top + crop.height <= 1600)

        val faceTopPx = (offCenterFace.top * 1600).toInt()
        val faceBottomPx = (offCenterFace.bottom * 1600).toInt()
        assertTrue("Face top must remain inside crop", faceTopPx >= crop.top)
        assertTrue("Face bottom must remain inside crop", faceBottomPx <= crop.top + crop.height)
    }
}
