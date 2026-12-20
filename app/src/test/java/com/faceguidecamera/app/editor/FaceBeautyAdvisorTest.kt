package com.faceguidecamera.app.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceBeautyAdvisorTest {

    @Test
    fun beautyModeCyclesThroughAllAdaptiveAndPresetLevels() {
        assertEquals(BeautyMode.AI_ADAPTIVE, BeautyMode.OFF.next())
        assertEquals(BeautyMode.NATURAL, BeautyMode.AI_ADAPTIVE.next())
        assertEquals(BeautyMode.RADIANT, BeautyMode.NATURAL.next())
        assertEquals(BeautyMode.GLAM, BeautyMode.RADIANT.next())
        assertEquals(BeautyMode.OFF, BeautyMode.GLAM.next())
    }

    @Test
    fun aiAdaptiveBeautyCustomizesPerFaceAnalysis() {
        val texturedDarkCircleFace = FaceSkinAnalysis(
            skinTextureScore = 19f,
            cheekLuma = 88f,
            underEyeShadowDelta = 26f,
            faceAspectRatio = 0.86f,
            lipSaturation = 0.14f
        )
        val strong = FaceBeautyAdvisor.computeStrengths(BeautyMode.AI_ADAPTIVE, texturedDarkCircleFace)
        assertTrue(strong.skinSmooth >= 50)
        assertTrue(strong.skinBrighten >= 30)
        assertTrue(strong.underEyeBrighten >= 50)
        assertTrue(strong.faceSlim >= 20)
        assertTrue(strong.lipTint >= 20)

        val smoothSlimBrightFace = FaceSkinAnalysis(
            skinTextureScore = 6f,
            cheekLuma = 180f,
            underEyeShadowDelta = 2f,
            faceAspectRatio = 0.72f,
            lipSaturation = 0.32f
        )
        val gentle = FaceBeautyAdvisor.computeStrengths(BeautyMode.AI_ADAPTIVE, smoothSlimBrightFace)
        assertTrue("Smooth skin gets gentler smoothing", gentle.skinSmooth < strong.skinSmooth)
        assertEquals("Naturally slim face must not be over-slimmed", 0, gentle.faceSlim)
        assertEquals("Naturally vibrant lips need no extra tint", 0, gentle.lipTint)

        val natural = FaceBeautyAdvisor.computeStrengths(BeautyMode.NATURAL, null)
        val radiant = FaceBeautyAdvisor.computeStrengths(BeautyMode.RADIANT, null)
        val glam = FaceBeautyAdvisor.computeStrengths(BeautyMode.GLAM, null)
        assertTrue("v8.0 studio presets visibly scale up", natural.skinSmooth >= 50)
        assertTrue(radiant.skinSmooth > natural.skinSmooth)
        assertTrue(glam.skinSmooth > radiant.skinSmooth)
        assertTrue(glam.faceSlim > radiant.faceSlim)
    }
}
