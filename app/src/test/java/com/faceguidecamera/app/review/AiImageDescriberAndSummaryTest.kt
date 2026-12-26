package com.faceguidecamera.app.review

import com.faceguidecamera.app.audio.VoiceClip
import com.faceguidecamera.app.editor.AiPhotoDiagnostics
import com.faceguidecamera.app.guidance.SceneCategory
import com.faceguidecamera.app.settings.ShootingSubjectMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiImageDescriberAndSummaryTest {

    @Test
    fun foodObjectAndLandscapeReportsNeverSayNoFaceFound() {
        val foodReport = PhotoQualityReport(
            fileName = "FaceGuide_Food.jpg",
            faceCount = 0,
            isAligned = true,
            averageLuma = 130f,
            sharpnessScore = 18f,
            isSmiling = false,
            eyesChecked = false,
            eyesOpen = true,
            subjectMode = ShootingSubjectMode.FOOD,
            sceneCategory = SceneCategory.FOOD_DRINK
        )
        val foodSummary = foodReport.buildThaiSummary()
        assertFalse("Food summary must NOT say ไม่พบใบหน้า", foodSummary.contains("ไม่พบใบหน้า"))
        assertTrue(foodSummary.contains("อาหารและเครื่องดื่ม"))
        assertTrue(foodReport.buildVoiceClips().contains(VoiceClip.SCENE_FOOD))

        val objectReport = foodReport.copy(
            subjectMode = ShootingSubjectMode.OBJECT,
            sceneCategory = SceneCategory.ELECTRONICS
        )
        val objSummary = objectReport.buildThaiSummary()
        assertFalse("Object summary must NOT say ไม่พบใบหน้า", objSummary.contains("ไม่พบใบหน้า"))
        assertTrue(objSummary.contains("อุปกรณ์อิเล็กทรอนิกส์"))
        assertTrue(objectReport.buildVoiceClips().contains(VoiceClip.SCENE_ELECTRONICS))

        val landscapeReport = PhotoQualityReport(
            fileName = "FaceGuide_View.jpg",
            faceCount = 0,
            isAligned = true,
            averageLuma = 140f,
            sharpnessScore = 20f,
            isSmiling = false,
            eyesChecked = false,
            eyesOpen = true,
            subjectMode = ShootingSubjectMode.LANDSCAPE,
            sceneCategory = SceneCategory.SKY_NATURE
        )
        val landSummary = landscapeReport.buildThaiSummary()
        assertFalse("Landscape summary must NOT say ไม่พบใบหน้า", landSummary.contains("ไม่พบใบหน้า"))
        assertTrue(landSummary.contains("วิวท้องฟ้าและธรรมชาติ"))
        assertTrue(landscapeReport.buildVoiceClips().contains(VoiceClip.SCENE_SKY_NATURE))
    }

    @Test
    fun editorDiagnosticsIdentifiesFoodOrLandscapeInsteadOfNoFace() {
        val diag = AiPhotoDiagnostics(
            faceCount = 0,
            primaryFace = null,
            overallLuma = 125f,
            faceLuma = 125f,
            backgroundLuma = 125f,
            sharpnessScore = 16f,
            colorCastWarmth = 0f,
            hasPersonMask = false,
            sceneCategory = SceneCategory.WATER
        )
        val report = diag.buildDiagnosticThaiReport()
        assertFalse(report.contains("ไม่พบใบหน้า"))
        assertTrue(report.contains("ผืนน้ำหรือทะเล"))
        assertTrue(diag.buildDiagnosticVoiceClips().contains(VoiceClip.SCENE_WATER))
    }

    @Test
    fun geminiTextSanitizerRemovesClutteringMarkdownForTalkBack() {
        val raw = "**รูปนี้สวยมากครับ** #1 *แสงกำลังดี* `คมชัด`"
        assertEquals("รูปนี้สวยมากครับ 1 แสงกำลังดี คมชัด", AiImageDescriber.sanitizeForSpeech(raw))
    }
}
