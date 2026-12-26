package com.faceguidecamera.app.editor

import com.faceguidecamera.app.audio.VoiceClip
import com.faceguidecamera.app.guidance.NormalizedFace
import com.faceguidecamera.app.guidance.SceneCategory
import kotlin.math.abs
import kotlin.math.roundToInt

data class AiPhotoDiagnostics(
    val faceCount: Int,
    val primaryFace: NormalizedFace?,
    val overallLuma: Float,
    val faceLuma: Float,
    val backgroundLuma: Float,
    val sharpnessScore: Float,
    val colorCastWarmth: Float,
    val hasPersonMask: Boolean,
    val tiltResult: ImageTiltResult = ImageTiltResult(),
    val sceneCategory: SceneCategory = SceneCategory.UNKNOWN
) {
    // Unified, realistic thresholds matching PhotoQualityReport so Review & AI Editor always agree!
    val isBacklit: Boolean
        get() = hasPersonMask && (backgroundLuma - faceLuma) > 48f && faceLuma < 105f

    val isDark: Boolean
        get() = faceLuma < 62f || overallLuma < 56f

    val isOverexposed: Boolean
        get() = overallLuma > 218f && faceLuma > 205f

    val headRollDegrees: Float
        get() = primaryFace?.headEulerAngleZ ?: 0f

    /**
     * Unified clockwise tilt angle from Dual-Engine Detector (Face Mesh Eyes + Scene Horizon),
     * with backward-compatible fallback to ML Kit headEulerAngleZ.
     */
    val effectiveTiltResult: ImageTiltResult
        get() = when {
            tiltResult.source != TiltSource.NONE -> tiltResult
            abs(headRollDegrees) in 3f..26f -> ImageTiltResult(
                tiltDegrees = -headRollDegrees,
                confidence = 0.75f,
                source = TiltSource.FACE_POSE
            )
            else -> ImageTiltResult()
        }

    val isTilted: Boolean
        get() = effectiveTiltResult.isTilted

    val recommendedStraightenDegrees: Float
        get() = effectiveTiltResult.correctionDegrees

    val isSlightlySoft: Boolean
        get() = sharpnessScore in 0.1f..8.5f

    fun buildDiagnosticThaiReport(): String {
        val parts = mutableListOf<String>()
        when {
            faceCount <= 0 -> {
                val sceneText = when (sceneCategory) {
                    SceneCategory.FOOD_DRINK -> "รูปอาหารและเครื่องดื่ม"
                    SceneCategory.ELECTRONICS -> "รูปอุปกรณ์อิเล็กทรอนิกส์"
                    SceneCategory.EVERYDAY_OBJECT -> "รูปสิ่งของและของใช้ทั่วไป"
                    SceneCategory.SKY_NATURE -> "รูปวิวท้องฟ้าและธรรมชาติ"
                    SceneCategory.WATER -> "รูปวิวผืนน้ำหรือทะเล"
                    SceneCategory.BUILDING -> "รูปวิวอาคารและสถานที่"
                    SceneCategory.INDOOR -> "รูปบรรยากาศภายในอาคาร"
                    SceneCategory.UNKNOWN -> "รูปสิ่งของและวัตถุทั่วไป"
                }
                parts.add(sceneText)
            }
            faceCount == 1 -> parts.add("พบ 1 คน")
            else -> parts.add("พบ $faceCount คน")
        }

        when {
            isBacklit -> parts.add("ใบหน้ามืดกว่าพื้นหลังเนื่องจากย้อนแสง")
            isDark -> parts.add("แสงค่อนข้างมืด")
            isOverexposed -> parts.add("แสงค่อนข้างจ้า")
            else -> parts.add("แสงสว่างกำลังดี")
        }

        if (isSlightlySoft) {
            parts.add("รูปนี้อาจเบลอเล็กน้อย")
        } else {
            parts.add("รูปคมชัด")
        }

        val tilt = effectiveTiltResult
        if (tilt.isTilted) {
            parts.add(tilt.describeThai())
        }

        if (hasPersonMask) {
            parts.add("แยกพื้นหลังชัด ทำหน้าชัดหลังเบลอได้")
        }

        if (tilt.isTilted) {
            parts.add("สามารถกดปุ่มปรับรูปให้ตรง หรือกดปุ่มเอไอแต่งรูปอัตโนมัติได้เลย")
        } else {
            parts.add("แนะนำให้กดปุ่มเอไอแต่งรูปอัตโนมัติ")
        }
        return parts.joinToString(separator = " ")
    }

    fun buildDiagnosticVoiceClips(): List<VoiceClip> {
        val clips = mutableListOf<VoiceClip>()
        when {
            faceCount <= 0 -> {
                clips.add(
                    when (sceneCategory) {
                        SceneCategory.FOOD_DRINK -> VoiceClip.SCENE_FOOD
                        SceneCategory.ELECTRONICS -> VoiceClip.SCENE_ELECTRONICS
                        SceneCategory.EVERYDAY_OBJECT -> VoiceClip.SCENE_EVERYDAY_OBJECT
                        SceneCategory.SKY_NATURE -> VoiceClip.SCENE_SKY_NATURE
                        SceneCategory.WATER -> VoiceClip.SCENE_WATER
                        SceneCategory.BUILDING -> VoiceClip.SCENE_BUILDING
                        SceneCategory.INDOOR -> VoiceClip.SCENE_INDOOR
                        SceneCategory.UNKNOWN -> VoiceClip.Q_SUBJECT_OBJECT
                    }
                )
            }
            faceCount == 1 -> clips.add(VoiceClip.Q_ONE_PERSON)
            faceCount == 2 -> clips.add(VoiceClip.GROUP_2)
            faceCount == 3 -> clips.add(VoiceClip.GROUP_3)
            faceCount == 4 -> clips.add(VoiceClip.GROUP_4)
            else -> clips.add(VoiceClip.GROUP_MANY)
        }

        when {
            isBacklit -> clips.add(VoiceClip.ED_DIAG_BACKLIT)
            isDark -> clips.add(VoiceClip.Q_LIGHT_DARK)
            isOverexposed -> clips.add(VoiceClip.Q_LIGHT_BRIGHT)
            else -> clips.add(VoiceClip.Q_LIGHT_GOOD)
        }

        if (isSlightlySoft) {
            clips.add(VoiceClip.Q_SHARP_BLUR)
        } else {
            clips.add(VoiceClip.Q_SHARP_GOOD)
        }

        val tilt = effectiveTiltResult
        if (tilt.isTilted) {
            clips.add(if (tilt.isTiltedRight) VoiceClip.ED_DIAG_TILT_RIGHT else VoiceClip.ED_DIAG_TILT_LEFT)
        }

        if (hasPersonMask) {
            clips.add(VoiceClip.ED_DIAG_MASK_OK)
        }

        clips.add(VoiceClip.ED_DIAG_RECOMMEND)
        return clips
    }
}

data class AutoEnhancePlan(
    val params: PhotoEditParams,
    val thaiSummary: String,
    val voiceClips: List<VoiceClip>
)

data class PixelCropRect(
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int
)

object AiPhotoAdvisor {

    fun buildAutoEnhancePlan(diag: AiPhotoDiagnostics): AutoEnhancePlan {
        var brightness = 0
        var faceRelight = 0
        var contrast = if (diag.faceCount > 0) 16 else 18
        var saturation = if (diag.faceCount > 0) 16 else 22
        var warmth = 0
        var sharpness = if (diag.faceCount > 0) 36 else 44
        var skinSmooth = 0
        var backgroundBlur = 0
        var straightenDeg = 0f

        val changes = mutableListOf<String>()
        val clips = mutableListOf<VoiceClip>(VoiceClip.EDITOR_AI_DONE)

        when {
            diag.isBacklit -> {
                faceRelight = ((150f - diag.faceLuma) * 0.52f).roundToInt().coerceIn(26, 46)
                brightness = 6
                contrast = 18
                changes.add("แก้ภาพย้อนแสงโดยเพิ่มความสว่างเฉพาะใบหน้า")
                clips.add(VoiceClip.ED_FIX_BACKLIT)
            }
            diag.isDark -> {
                val deficit = (125f - diag.faceLuma).coerceAtLeast(18f)
                brightness = (deficit * 0.42f).roundToInt().coerceIn(16, 36)
                faceRelight = if (diag.hasPersonMask) 24 else 0
                contrast = 18
                changes.add("เพิ่มความสว่างให้รูปสดใสขึ้น")
                clips.add(VoiceClip.ED_FIX_BRIGHT)
            }
            diag.isOverexposed -> {
                brightness = -16
                contrast = 16
                changes.add("ลดแสงจ้าลงให้รายละเอียดชัดเจนขึ้น")
                clips.add(VoiceClip.ED_FIX_DIM)
            }
            else -> {
                brightness = 8
                faceRelight = if (diag.hasPersonMask) 18 else 0
                contrast = 16
                changes.add("ปรับสมดุลแสงให้พอดี")
                clips.add(VoiceClip.ED_FIX_LIGHT_BAL)
            }
        }

        if (diag.colorCastWarmth < -14f) {
            warmth = ((-diag.colorCastWarmth) * 0.45f).roundToInt().coerceIn(6, 18)
            changes.add("ปรับโทนสีให้อบอุ่นเป็นธรรมชาติ")
            clips.add(VoiceClip.ED_FIX_WB_WARM)
        } else if (diag.colorCastWarmth > 26f) {
            warmth = (-(diag.colorCastWarmth - 12f) * 0.4f).roundToInt().coerceIn(-16, -6)
            changes.add("ลดโทนเหลืองให้สีผิวเป็นธรรมชาติ")
            clips.add(VoiceClip.ED_FIX_WB_COOL)
        } else {
            warmth = 3
        }

        sharpness = when {
            diag.sharpnessScore < 8.5f -> 52
            diag.sharpnessScore < 14f -> 40
            else -> 32
        }
        changes.add("เพิ่มความคมชัด")
        clips.add(VoiceClip.ED_FIX_SHARP)

        if (diag.faceCount > 0) {
            skinSmooth = 22
            changes.add("ปรับผิวหน้าให้เนียนเป็นธรรมชาติ")
            clips.add(VoiceClip.ED_FIX_SKIN)
        }
        if (diag.hasPersonMask && diag.faceCount > 0) {
            backgroundBlur = 74
            changes.add("เบลอพื้นหลังเบาๆ ให้ใบหน้าโดดเด่น")
            clips.add(VoiceClip.ED_FIX_BLUR)
        }

        if (diag.isTilted) {
            straightenDeg = diag.recommendedStraightenDegrees
            val mag = diag.effectiveTiltResult.roundedMagnitudeDegrees
            changes.add("ปรับองศาให้ตั้งตรง ($mag องศา)")
            clips.add(VoiceClip.ED_FIX_STRAIGHT)
        }

        val params = PhotoEditParams(
            preset = PhotoPreset.NATURAL,
            beautyMode = if (diag.faceCount > 0) BeautyMode.AI_ADAPTIVE else BeautyMode.OFF,
            brightness = brightness,
            faceRelight = faceRelight,
            contrast = contrast,
            saturation = saturation,
            warmth = warmth,
            sharpness = sharpness,
            skinSmooth = if (diag.faceCount > 0) 0 else skinSmooth, // Handled cleanly by 468-pt Face Mesh Beauty!
            backgroundBlur = backgroundBlur,
            rotationSteps90 = 0,
            autoStraightenDegrees = straightenDeg,
            cropAspect = CropAspect.ORIGINAL,
            isAiAutoEnhanced = true
        )

        val summary = "แต่งรูปอัตโนมัติเสร็จแล้ว: " + changes.joinToString(separator = ", ")
        clips.add(VoiceClip.EDITOR_SAVE_HINT)
        return AutoEnhancePlan(params = params, thaiSummary = summary, voiceClips = clips)
    }

    fun computeSmartFaceCropRect(
        imageWidth: Int,
        imageHeight: Int,
        targetRatioWOverH: Float,
        primaryFace: NormalizedFace?
    ): PixelCropRect {
        val w = imageWidth.coerceAtLeast(1)
        val h = imageHeight.coerceAtLeast(1)
        val currentRatio = w.toFloat() / h.toFloat()

        val cropW: Int
        val cropH: Int
        if (currentRatio > targetRatioWOverH) {
            cropH = h
            cropW = (h * targetRatioWOverH).roundToInt().coerceIn(1, w)
        } else {
            cropW = w
            cropH = (w / targetRatioWOverH).roundToInt().coerceIn(1, h)
        }

        val anchorX: Float
        val anchorY: Float
        if (primaryFace != null) {
            anchorX = ((primaryFace.left + primaryFace.right) * 0.5f) * w
            val faceCenterY = ((primaryFace.top + primaryFace.bottom) * 0.5f) * h
            anchorY = faceCenterY + (cropH * 0.08f)
        } else {
            anchorX = w * 0.5f
            anchorY = h * 0.5f
        }

        val left = (anchorX - cropW * 0.5f).roundToInt().coerceIn(0, (w - cropW).coerceAtLeast(0))
        val top = (anchorY - cropH * 0.5f).roundToInt().coerceIn(0, (h - cropH).coerceAtLeast(0))

        return PixelCropRect(left = left, top = top, width = cropW, height = cropH)
    }
}
