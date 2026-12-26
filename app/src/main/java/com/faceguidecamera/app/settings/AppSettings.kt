package com.faceguidecamera.app.settings

import android.content.Context
import android.content.SharedPreferences

enum class CaptureMode {
    AUTO,
    MANUAL
}

enum class VoiceProfile(val displayNameThai: String) {
    PREMWADEE_NEURAL("เปรมวดี (หญิง Neural)"),
    NIWAT_NEURAL("นิวัฒน์ (ชาย Neural)"),
    ANDROID_SYSTEM("เสียงระบบ Android");

    fun next(): VoiceProfile = when (this) {
        PREMWADEE_NEURAL -> NIWAT_NEURAL
        NIWAT_NEURAL -> ANDROID_SYSTEM
        ANDROID_SYSTEM -> PREMWADEE_NEURAL
    }
}

enum class BlinkGuardMode(val displayNameThai: String) {
    OFF("ปิด (แนะนำ — รองรับผู้ที่ลืมตาไม่ได้และแว่นกันแดด)"),
    BACK_CAMERA_ONLY("เปิดเฉพาะกล้องหลัง (สำหรับถ่ายผู้อื่น)"),
    ALWAYS("เปิดทั้งกล้องหน้าและกล้องหลัง");

    fun next(): BlinkGuardMode = when (this) {
        OFF -> BACK_CAMERA_ONLY
        BACK_CAMERA_ONLY -> ALWAYS
        ALWAYS -> OFF
    }

    fun isActiveForCamera(isFrontCamera: Boolean): Boolean = when (this) {
        OFF -> false
        BACK_CAMERA_ONLY -> !isFrontCamera
        ALWAYS -> true
    }
}

enum class FlashModeOption(val displayNameThai: String) {
    AUTO("แฟลช: อัตโนมัติ"),
    ON("แฟลช: เปิด"),
    OFF("แฟลช: ปิด");

    fun next(): FlashModeOption = when (this) {
        AUTO -> ON
        ON -> OFF
        OFF -> AUTO
    }
}

enum class FramingPreset(val displayNameThai: String) {
    HALF_BODY("ครึ่งตัว (เห็นใบหน้าและช่วงอก/โลโก้เสื้อ — แนะนำ)"),
    CLOSE_UP("ระยะใกล้ (เน้นใบหน้าสำหรับรูปโปรไฟล์)");

    fun next(): FramingPreset = when (this) {
        HALF_BODY -> CLOSE_UP
        CLOSE_UP -> HALF_BODY
    }
}

enum class ShootingSubjectMode(val displayNameThai: String, val shortLabelThai: String) {
    PORTRAIT("ถ่ายบุคคล", "บุคคล"),
    FOOD("ถ่ายอาหาร", "อาหาร"),
    OBJECT("ถ่ายสิ่งของ", "สิ่งของ"),
    LANDSCAPE("ถ่ายวิวและสถานที่", "วิว");

    fun next(): ShootingSubjectMode = when (this) {
        PORTRAIT -> FOOD
        FOOD -> OBJECT
        OBJECT -> LANDSCAPE
        LANDSCAPE -> PORTRAIT
    }
}

enum class FoodAnglePreset(val displayNameThai: String, val shortLabelThai: String) {
    ANGLE_45("มุมเฉียง 45° (รีวิวอาหาร)", "มุมอาหาร: 45°"),
    TOP_DOWN_90("มุมท็อป 90° (มองตรงลงบนโต๊ะ)", "มุมอาหาร: 90° ท็อป");

    fun next(): FoodAnglePreset = when (this) {
        ANGLE_45 -> TOP_DOWN_90
        TOP_DOWN_90 -> ANGLE_45
    }
}

class AppSettings(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var captureMode: CaptureMode
        get() = if (prefs.getString(KEY_CAPTURE_MODE, CaptureMode.AUTO.name) == CaptureMode.MANUAL.name) {
            CaptureMode.MANUAL
        } else {
            CaptureMode.AUTO
        }
        set(value) {
            prefs.edit().putString(KEY_CAPTURE_MODE, value.name).apply()
        }

    var voiceProfile: VoiceProfile
        get() {
            val saved = prefs.getString(KEY_VOICE_PROFILE, VoiceProfile.PREMWADEE_NEURAL.name)
            return VoiceProfile.entries.firstOrNull { it.name == saved } ?: VoiceProfile.PREMWADEE_NEURAL
        }
        set(value) {
            prefs.edit().putString(KEY_VOICE_PROFILE, value.name).apply()
        }

    var blinkGuardMode: BlinkGuardMode
        get() {
            val saved = prefs.getString(KEY_BLINK_GUARD_MODE, BlinkGuardMode.OFF.name)
            return BlinkGuardMode.entries.firstOrNull { it.name == saved } ?: BlinkGuardMode.OFF
        }
        set(value) {
            prefs.edit().putString(KEY_BLINK_GUARD_MODE, value.name).apply()
        }

    var flashMode: FlashModeOption
        get() {
            val saved = prefs.getString(KEY_FLASH_MODE, FlashModeOption.AUTO.name)
            return FlashModeOption.entries.firstOrNull { it.name == saved } ?: FlashModeOption.AUTO
        }
        set(value) {
            prefs.edit().putString(KEY_FLASH_MODE, value.name).apply()
        }

    var smileShutterEnabled: Boolean
        get() = prefs.getBoolean(KEY_SMILE_SHUTTER, false)
        set(value) {
            prefs.edit().putBoolean(KEY_SMILE_SHUTTER, value).apply()
        }

    var countdownVoiceEnabled: Boolean
        get() = prefs.getBoolean(KEY_COUNTDOWN_VOICE, true)
        set(value) {
            prefs.edit().putBoolean(KEY_COUNTDOWN_VOICE, value).apply()
        }

    var lowLightWarningEnabled: Boolean
        get() = prefs.getBoolean(KEY_LOW_LIGHT_WARNING, true)
        set(value) {
            prefs.edit().putBoolean(KEY_LOW_LIGHT_WARNING, value).apply()
        }

    var eyeLevelGuardEnabled: Boolean
        get() = prefs.getBoolean(KEY_EYE_LEVEL_GUARD, true)
        set(value) {
            prefs.edit().putBoolean(KEY_EYE_LEVEL_GUARD, value).apply()
        }

    var framingPreset: FramingPreset
        get() {
            val saved = prefs.getString(KEY_FRAMING_PRESET, FramingPreset.HALF_BODY.name)
            return FramingPreset.entries.firstOrNull { it.name == saved } ?: FramingPreset.HALF_BODY
        }
        set(value) {
            prefs.edit().putString(KEY_FRAMING_PRESET, value.name).apply()
        }

    var shootingSubjectMode: ShootingSubjectMode
        get() {
            val saved = prefs.getString(KEY_SUBJECT_MODE, ShootingSubjectMode.PORTRAIT.name)
            if (saved == "OBJECT_FOOD") return ShootingSubjectMode.OBJECT
            return ShootingSubjectMode.entries.firstOrNull { it.name == saved } ?: ShootingSubjectMode.PORTRAIT
        }
        set(value) {
            prefs.edit().putString(KEY_SUBJECT_MODE, value.name).apply()
        }

    var foodAnglePreset: FoodAnglePreset
        get() {
            val saved = prefs.getString(KEY_FOOD_ANGLE_PRESET, FoodAnglePreset.ANGLE_45.name)
            return FoodAnglePreset.entries.firstOrNull { it.name == saved } ?: FoodAnglePreset.ANGLE_45
        }
        set(value) {
            prefs.edit().putString(KEY_FOOD_ANGLE_PRESET, value.name).apply()
        }

    /** Optional user-supplied free Google AI Studio (Gemini) API key stored locally on device only. */
    var userGeminiApiKey: String
        get() = prefs.getString(KEY_USER_GEMINI_API_KEY, "")?.trim().orEmpty()
        set(value) {
            prefs.edit().putString(KEY_USER_GEMINI_API_KEY, value.trim()).apply()
        }

    var isFrontCamera: Boolean
        get() = prefs.getBoolean(KEY_IS_FRONT_CAMERA, true)
        set(value) {
            prefs.edit().putBoolean(KEY_IS_FRONT_CAMERA, value).apply()
        }

    var speechEnabled: Boolean
        get() = prefs.getBoolean(KEY_SPEECH_ENABLED, true)
        set(value) {
            prefs.edit().putBoolean(KEY_SPEECH_ENABLED, value).apply()
        }

    var audioCuesEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUDIO_CUES_ENABLED, true)
        set(value) {
            prefs.edit().putBoolean(KEY_AUDIO_CUES_ENABLED, value).apply()
        }

    var hapticEnabled: Boolean
        get() = prefs.getBoolean(KEY_HAPTIC_ENABLED, true)
        set(value) {
            prefs.edit().putBoolean(KEY_HAPTIC_ENABLED, value).apply()
        }

    var volumeKeyShutterEnabled: Boolean
        get() = prefs.getBoolean(KEY_VOLUME_SHUTTER, true)
        set(value) {
            prefs.edit().putBoolean(KEY_VOLUME_SHUTTER, value).apply()
        }

    var masterVolume: Float
        get() = prefs.getFloat(KEY_MASTER_VOLUME, 1.0f).coerceIn(0f, 1f)
        set(value) {
            prefs.edit().putFloat(KEY_MASTER_VOLUME, value.coerceIn(0f, 1f)).apply()
        }

    var ttsVolume: Float
        get() = prefs.getFloat(KEY_TTS_VOLUME, 1.0f).coerceIn(0f, 1f)
        set(value) {
            prefs.edit().putFloat(KEY_TTS_VOLUME, value.coerceIn(0f, 1f)).apply()
        }

    var cueVolume: Float
        get() = prefs.getFloat(KEY_CUE_VOLUME, 0.5f).coerceIn(0f, 1f)
        set(value) {
            prefs.edit().putFloat(KEY_CUE_VOLUME, value.coerceIn(0f, 1f)).apply()
        }

    var speechRate: Float
        get() = prefs.getFloat(KEY_SPEECH_RATE, 1.05f).coerceIn(0.6f, 1.8f)
        set(value) {
            prefs.edit().putFloat(KEY_SPEECH_RATE, value.coerceIn(0.6f, 1.8f)).apply()
        }

    var autoCaptureHoldMs: Long
        get() {
            if (!prefs.getBoolean(KEY_MIGRATED_3S_HOLD, false)) {
                val existing = prefs.getLong(KEY_AUTO_HOLD_MS, 3000L)
                val migrated = if (existing <= 2000L) 3000L else existing
                prefs.edit()
                    .putLong(KEY_AUTO_HOLD_MS, migrated)
                    .putBoolean(KEY_MIGRATED_3S_HOLD, true)
                    .apply()
                return migrated
            }
            return prefs.getLong(KEY_AUTO_HOLD_MS, 3000L).coerceIn(800L, 4000L)
        }
        set(value) {
            prefs.edit()
                .putLong(KEY_AUTO_HOLD_MS, value.coerceIn(800L, 4000L))
                .putBoolean(KEY_MIGRATED_3S_HOLD, true)
                .apply()
        }

    fun effectiveTtsVolume(): Float = (masterVolume * ttsVolume).coerceIn(0f, 1f)

    fun effectiveCueVolume(): Float = (masterVolume * cueVolume).coerceIn(0f, 1f)

    companion object {
        private const val PREFS_NAME = "face_guide_camera_prefs"
        private const val KEY_CAPTURE_MODE = "capture_mode"
        private const val KEY_VOICE_PROFILE = "voice_profile"
        private const val KEY_BLINK_GUARD_MODE = "blink_guard_mode"
        private const val KEY_FLASH_MODE = "flash_mode"
        private const val KEY_SMILE_SHUTTER = "smile_shutter"
        private const val KEY_COUNTDOWN_VOICE = "countdown_voice"
        private const val KEY_LOW_LIGHT_WARNING = "low_light_warning"
        private const val KEY_EYE_LEVEL_GUARD = "eye_level_guard"
        private const val KEY_FRAMING_PRESET = "framing_preset"
        private const val KEY_SUBJECT_MODE = "shooting_subject_mode"
        private const val KEY_FOOD_ANGLE_PRESET = "food_angle_preset"
        private const val KEY_USER_GEMINI_API_KEY = "user_gemini_api_key"
        private const val KEY_IS_FRONT_CAMERA = "is_front_camera"
        private const val KEY_SPEECH_ENABLED = "speech_enabled"
        private const val KEY_AUDIO_CUES_ENABLED = "audio_cues_enabled"
        private const val KEY_HAPTIC_ENABLED = "haptic_enabled"
        private const val KEY_VOLUME_SHUTTER = "volume_shutter"
        private const val KEY_MASTER_VOLUME = "master_volume"
        private const val KEY_TTS_VOLUME = "tts_volume"
        private const val KEY_CUE_VOLUME = "cue_volume"
        private const val KEY_SPEECH_RATE = "speech_rate"
        private const val KEY_AUTO_HOLD_MS = "auto_hold_ms"
        private const val KEY_MIGRATED_3S_HOLD = "migrated_3s_hold_v43"
    }
}
