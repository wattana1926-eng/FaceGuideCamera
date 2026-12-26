package com.faceguidecamera.app.review

import android.content.Context
import com.faceguidecamera.app.audio.VoiceClip
import com.faceguidecamera.app.guidance.CameraAngleQuality
import com.faceguidecamera.app.guidance.SceneCategory
import com.faceguidecamera.app.settings.ShootingSubjectMode
import org.json.JSONObject

data class PhotoQualityReport(
    val fileName: String,
    val faceCount: Int,
    val isAligned: Boolean,
    val averageLuma: Float,
    val sharpnessScore: Float,
    val isSmiling: Boolean,
    val eyesChecked: Boolean,
    val eyesOpen: Boolean,
    val angleQuality: CameraAngleQuality = CameraAngleQuality.EYE_LEVEL,
    val subjectMode: ShootingSubjectMode = ShootingSubjectMode.PORTRAIT,
    val sceneCategory: SceneCategory = SceneCategory.UNKNOWN
) {
    fun buildThaiSummary(): String {
        val parts = mutableListOf<String>()

        when (subjectMode) {
            ShootingSubjectMode.FOOD -> {
                val foodText = when (sceneCategory) {
                    SceneCategory.ELECTRONICS -> "รูปอุปกรณ์อิเล็กทรอนิกส์"
                    else -> "รูปอาหารและเครื่องดื่ม"
                }
                parts.add(foodText)
                if (isAligned) {
                    parts.add("จัดกรอบและองศาสวยงาม")
                }
            }

            ShootingSubjectMode.OBJECT -> {
                val objText = when (sceneCategory) {
                    SceneCategory.ELECTRONICS -> "รูปอุปกรณ์อิเล็กทรอนิกส์"
                    SceneCategory.EVERYDAY_OBJECT -> "รูปสิ่งของและของใช้ทั่วไป"
                    SceneCategory.FOOD_DRINK -> "รูปอาหารและเครื่องดื่ม"
                    else -> "รูปสิ่งของและวัตถุทั่วไป"
                }
                parts.add(objText)
                if (isAligned) {
                    parts.add("จัดกรอบและองศาสวยงาม")
                }
            }

            ShootingSubjectMode.LANDSCAPE -> {
                val sceneText = when (sceneCategory) {
                    SceneCategory.SKY_NATURE -> "รูปวิวท้องฟ้าและธรรมชาติ"
                    SceneCategory.WATER -> "รูปวิวผืนน้ำหรือทะเล"
                    SceneCategory.BUILDING -> "รูปวิวอาคารและสถานที่"
                    SceneCategory.INDOOR -> "รูปบรรยากาศภายในอาคาร"
                    SceneCategory.FOOD_DRINK -> "รูปอาหารและเครื่องดื่ม"
                    SceneCategory.ELECTRONICS -> "รูปอุปกรณ์อิเล็กทรอนิกส์"
                    SceneCategory.EVERYDAY_OBJECT -> "รูปสิ่งของและของใช้ทั่วไป"
                    SceneCategory.UNKNOWN -> "รูปวิวและสถานที่"
                }
                parts.add(sceneText)
                if (isAligned) {
                    parts.add("จัดกรอบและองศาสวยงาม")
                }
            }

            ShootingSubjectMode.PORTRAIT -> {
                when {
                    faceCount <= 0 -> parts.add("ไม่พบใบหน้าในรูปนี้")
                    faceCount == 1 -> parts.add("พบ 1 คน")
                    else -> parts.add("พบ $faceCount คน")
                }
                if (faceCount > 0) {
                    if (isAligned) {
                        parts.add("ใบหน้าอยู่ตรงกลางสวยงาม")
                    } else {
                        parts.add("ใบหน้าไม่อยู่กึ่งกลางเล็กน้อย")
                    }
                    when (angleQuality) {
                        CameraAngleQuality.EYE_LEVEL -> parts.add("มุมกล้องระดับสายตาสวยงาม")
                        CameraAngleQuality.LOW_ANGLE -> parts.add("มุมกล้องค่อนข้างเสย")
                        CameraAngleQuality.HIGH_ANGLE -> parts.add("มุมกล้องค่อนข้างกด")
                    }
                }
            }
        }

        when {
            averageLuma < 62f -> parts.add("แสงค่อนข้างมืด")
            averageLuma > 218f -> parts.add("แสงค่อนข้างจ้า")
            else -> parts.add("แสงสว่างกำลังดี")
        }

        when {
            sharpnessScore >= 8.5f -> parts.add("รูปคมชัด")
            sharpnessScore > 0f -> parts.add("รูปนี้อาจเบลอเล็กน้อย")
        }

        if (subjectMode == ShootingSubjectMode.PORTRAIT && faceCount > 0 && isSmiling) {
            parts.add("รอยยิ้มสวยงาม")
        }

        // Respectful & inclusive: only mention eyes when the user explicitly enabled Blink Guard in Portrait mode
        if (subjectMode == ShootingSubjectMode.PORTRAIT && faceCount > 0 && eyesChecked) {
            if (eyesOpen) {
                parts.add("ลืมตาชัดเจน")
            } else {
                parts.add("อาจมีคนหลับตาอยู่ในรูปนี้")
            }
        }

        return parts.joinToString(separator = " ")
    }

    /**
     * Builds an ordered list of studio Premwadee/Niwat Neural VoiceClips so the entire
     * photo quality report is spoken in the user's selected high-quality Neural voice.
     */
    fun buildVoiceClips(): List<VoiceClip> {
        val clips = mutableListOf<VoiceClip>()

        when (subjectMode) {
            ShootingSubjectMode.FOOD -> {
                clips.add(
                    if (sceneCategory == SceneCategory.ELECTRONICS) VoiceClip.SCENE_ELECTRONICS
                    else VoiceClip.SCENE_FOOD
                )
                if (isAligned) clips.add(VoiceClip.Q_FRAMED_GOOD)
            }

            ShootingSubjectMode.OBJECT -> {
                clips.add(
                    when (sceneCategory) {
                        SceneCategory.ELECTRONICS -> VoiceClip.SCENE_ELECTRONICS
                        SceneCategory.EVERYDAY_OBJECT -> VoiceClip.SCENE_EVERYDAY_OBJECT
                        SceneCategory.FOOD_DRINK -> VoiceClip.SCENE_FOOD
                        else -> VoiceClip.Q_SUBJECT_OBJECT
                    }
                )
                if (isAligned) clips.add(VoiceClip.Q_FRAMED_GOOD)
            }

            ShootingSubjectMode.LANDSCAPE -> {
                clips.add(
                    when (sceneCategory) {
                        SceneCategory.SKY_NATURE -> VoiceClip.SCENE_SKY_NATURE
                        SceneCategory.WATER -> VoiceClip.SCENE_WATER
                        SceneCategory.BUILDING -> VoiceClip.SCENE_BUILDING
                        SceneCategory.INDOOR -> VoiceClip.SCENE_INDOOR
                        SceneCategory.FOOD_DRINK -> VoiceClip.SCENE_FOOD
                        SceneCategory.ELECTRONICS -> VoiceClip.SCENE_ELECTRONICS
                        SceneCategory.EVERYDAY_OBJECT -> VoiceClip.SCENE_EVERYDAY_OBJECT
                        SceneCategory.UNKNOWN -> VoiceClip.Q_SUBJECT_LANDSCAPE
                    }
                )
                if (isAligned) clips.add(VoiceClip.Q_FRAMED_GOOD)
            }

            ShootingSubjectMode.PORTRAIT -> {
                when {
                    faceCount <= 0 -> clips.add(VoiceClip.Q_NO_FACE)
                    faceCount == 1 -> clips.add(VoiceClip.Q_ONE_PERSON)
                    faceCount == 2 -> clips.add(VoiceClip.GROUP_2)
                    faceCount == 3 -> clips.add(VoiceClip.GROUP_3)
                    faceCount == 4 -> clips.add(VoiceClip.GROUP_4)
                    else -> clips.add(VoiceClip.GROUP_MANY)
                }

                if (faceCount > 0) {
                    clips.add(if (isAligned) VoiceClip.Q_ALIGNED_GOOD else VoiceClip.Q_ALIGNED_OFF)
                    clips.add(
                        when (angleQuality) {
                            CameraAngleQuality.EYE_LEVEL -> VoiceClip.Q_ANGLE_EYE_LEVEL
                            CameraAngleQuality.LOW_ANGLE -> VoiceClip.Q_ANGLE_LOW
                            CameraAngleQuality.HIGH_ANGLE -> VoiceClip.Q_ANGLE_HIGH
                        }
                    )
                }
            }
        }

        when {
            averageLuma < 62f -> clips.add(VoiceClip.Q_LIGHT_DARK)
            averageLuma > 218f -> clips.add(VoiceClip.Q_LIGHT_BRIGHT)
            else -> clips.add(VoiceClip.Q_LIGHT_GOOD)
        }

        when {
            sharpnessScore >= 8.5f -> clips.add(VoiceClip.Q_SHARP_GOOD)
            sharpnessScore > 0f -> clips.add(VoiceClip.Q_SHARP_BLUR)
        }

        if (subjectMode == ShootingSubjectMode.PORTRAIT && faceCount > 0 && isSmiling) {
            clips.add(VoiceClip.Q_SMILING)
        }

        if (subjectMode == ShootingSubjectMode.PORTRAIT && faceCount > 0 && eyesChecked) {
            clips.add(if (eyesOpen) VoiceClip.Q_EYES_OPEN else VoiceClip.Q_EYES_CLOSED)
        }

        return clips
    }
}

class PhotoQualityStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun save(report: PhotoQualityReport) {
        val obj = JSONObject().apply {
            put("faceCount", report.faceCount)
            put("isAligned", report.isAligned)
            put("averageLuma", report.averageLuma.toDouble())
            put("sharpnessScore", report.sharpnessScore.toDouble())
            put("isSmiling", report.isSmiling)
            put("eyesChecked", report.eyesChecked)
            put("eyesOpen", report.eyesOpen)
            put("angleQuality", report.angleQuality.name)
            put("subjectMode", report.subjectMode.name)
            put("sceneCategory", report.sceneCategory.name)
        }
        prefs.edit().putString(report.fileName, obj.toString()).apply()
    }

    fun get(fileName: String): PhotoQualityReport? {
        val raw = prefs.getString(fileName, null) ?: return null
        return try {
            val obj = JSONObject(raw)
            PhotoQualityReport(
                fileName = fileName,
                faceCount = obj.optInt("faceCount", 0),
                isAligned = obj.optBoolean("isAligned", false),
                averageLuma = obj.optDouble("averageLuma", 120.0).toFloat(),
                sharpnessScore = obj.optDouble("sharpnessScore", 18.0).toFloat(),
                isSmiling = obj.optBoolean("isSmiling", false),
                eyesChecked = obj.optBoolean("eyesChecked", false),
                eyesOpen = obj.optBoolean("eyesOpen", true),
                angleQuality = CameraAngleQuality.entries.firstOrNull {
                    it.name == obj.optString("angleQuality", CameraAngleQuality.EYE_LEVEL.name)
                } ?: CameraAngleQuality.EYE_LEVEL,
                subjectMode = when (val rawMode = obj.optString("subjectMode", ShootingSubjectMode.PORTRAIT.name)) {
                    "OBJECT_FOOD" -> ShootingSubjectMode.OBJECT
                    else -> ShootingSubjectMode.entries.firstOrNull { it.name == rawMode } ?: ShootingSubjectMode.PORTRAIT
                },
                sceneCategory = SceneCategory.entries.firstOrNull {
                    it.name == obj.optString("sceneCategory", SceneCategory.UNKNOWN.name)
                } ?: SceneCategory.UNKNOWN
            )
        } catch (_: Throwable) {
            null
        }
    }

    fun remove(fileName: String) {
        prefs.edit().remove(fileName).apply()
    }

    companion object {
        private const val PREFS_NAME = "face_guide_photo_quality"
    }
}
