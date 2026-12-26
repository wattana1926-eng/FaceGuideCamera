package com.faceguidecamera.app.audio

import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import com.faceguidecamera.app.guidance.FaceGuidanceResult
import com.faceguidecamera.app.guidance.GuidanceState
import com.faceguidecamera.app.guidance.SceneCategory
import com.faceguidecamera.app.settings.AppSettings
import com.faceguidecamera.app.settings.VoiceProfile
import java.util.Locale

class GuidanceAudioEngine(
    context: Context,
    private val settings: AppSettings
) : TextToSpeech.OnInitListener {

    private val appContext = context.applicationContext
    private val stereoPlayer = StereoTonePlayer()
    private val neuralVoicePlayer = NeuralVoicePlayer(appContext)
    private val vibrator: Vibrator? = resolveVibrator(appContext)
    private var tts: TextToSpeech? = TextToSpeech(appContext, this)

    @Volatile
    private var ttsReady = false

    private var lastGuidance: FaceGuidanceResult? = null
    private var lastSpokenState: GuidanceState? = null
    private var lastSpokenTimeMs: Long = 0L
    private var lastBeepTimeMs: Long = 0L
    private var lastAlignedChimeMs: Long = 0L
    private var lastCountdownTickMs: Long = 0L
    private var lastSpokenCountdown: Int? = null
    private var lastAnnouncedGroupCount: Int = 0
    private var lastLowLightWarnMs: Long = 0L
    private var lastVibrateTimeMs: Long = 0L
    private var pendingTtsSpeech: String? = null
    private var lastAnnouncedScene: SceneCategory = SceneCategory.UNKNOWN
    private var lastSceneAnnounceMs: Long = 0L

    // Calm NO_FACE tracking: announce ONCE after brief confirmation, then stay quiet until a face appears
    private var noFaceFirstSeenMs: Long = 0L
    private var hasAnnouncedNoFaceSinceLastFace: Boolean = false

    // TalkBack courtesy pause: silence automatic camera guidance while the user is exploring buttons
    private var talkBackQuietUntilMs: Long = 0L
    // Protected speech lock: prevent automatic camera guidance from interrupting capture success / welcome
    private var protectedSpeechUntilMs: Long = 0L
    private var isAutomaticGuidanceSpeaking: Boolean = false

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val engine = tts ?: return
            selectBestThaiAndroidVoice(engine)
            engine.setSpeechRate(settings.speechRate)
            ttsReady = true
            pendingTtsSpeech?.let {
                pendingTtsSpeech = null
                speakWithAndroidTts(it)
            }
        }
    }

    private fun selectBestThaiAndroidVoice(engine: TextToSpeech) {
        val thaiLocale = Locale("th", "TH")
        val langResult = engine.setLanguage(thaiLocale)
        if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            engine.language = Locale.getDefault()
            return
        }
        try {
            val bestVoice = engine.voices
                ?.filter { voice ->
                    voice.locale?.language.equals("th", ignoreCase = true) &&
                        !voice.isNetworkConnectionRequired
                }
                ?.maxWithOrNull(
                    compareBy<Voice> { it.quality }
                        .thenByDescending { it.latency }
                )
                ?: engine.voices
                    ?.filter { it.locale?.language.equals("th", ignoreCase = true) }
                    ?.maxByOrNull { it.quality }

            if (bestVoice != null) {
                engine.voice = bestVoice
            }
        } catch (_: Throwable) {
        }
    }

    fun applySettings() {
        if (ttsReady) {
            tts?.setSpeechRate(settings.speechRate)
        }
    }

    /**
     * Called when TalkBack explores/focuses a UI button so our automatic camera guidance
     * yields immediately and never clashes with TalkBack.
     */
    fun suppressGuidanceForTalkBack(durationMs: Long = 4500L) {
        val now = SystemClock.elapsedRealtime()
        talkBackQuietUntilMs = maxOf(talkBackQuietUntilMs, now + durationMs)
        if (isAutomaticGuidanceSpeaking) {
            neuralVoicePlayer.stop()
            tts?.stop()
            isAutomaticGuidanceSpeaking = false
        }
    }

    fun playActionToneOnly() {
        if (settings.audioCuesEnabled) {
            stereoPlayer.playActionClick(settings.effectiveCueVolume())
        }
        if (settings.hapticEnabled) {
            vibrateOneShot(25L)
        }
    }

    fun stopSpeechNow() {
        neuralVoicePlayer.stop()
        tts?.stop()
        isAutomaticGuidanceSpeaking = false
    }

    fun resumeGuidanceImmediately() {
        talkBackQuietUntilMs = 0L
    }

    fun processGuidance(result: FaceGuidanceResult) {
        lastGuidance = result
        val now = SystemClock.elapsedRealtime()

        // Track NO_FACE / NO_FOOD / NO_OBJECT transitions even while quiet
        val isEmptySubject = result.state == GuidanceState.NO_FACE ||
            result.state == GuidanceState.NO_FOOD ||
            result.state == GuidanceState.NO_OBJECT
        if (isEmptySubject) {
            if (noFaceFirstSeenMs == 0L) {
                noFaceFirstSeenMs = now
            }
        } else {
            noFaceFirstSeenMs = 0L
            hasAnnouncedNoFaceSinceLastFace = false
        }

        // Respect TalkBack courtesy pause and never interrupt protected speech (welcome / capture success / user actions)
        if (now < talkBackQuietUntilMs || now < protectedSpeechUntilMs) {
            return
        }
        val voiceBusy = neuralVoicePlayer.isPlaying() || (tts?.isSpeaking == true)
        if (!isAutomaticGuidanceSpeaking && voiceBusy) {
            return
        }

        val cueVol = settings.effectiveCueVolume()
        val isHoldingState = result.state == GuidanceState.ALIGNED_HOLDING ||
            result.state == GuidanceState.GROUP_ALIGNED_HOLDING

        if (!isHoldingState) {
            lastSpokenCountdown = null
        }

        // 1. Stereo panning audio cues & countdown ticks (calm cadence, never overlap spoken voice)
        if (settings.audioCuesEnabled && cueVol > 0.01f && !voiceBusy) {
            when (result.state) {
                GuidanceState.NO_FACE, GuidanceState.NO_FOOD, GuidanceState.NO_OBJECT, GuidanceState.LENS_BLOCKED -> {
                    // Silent beeps when no subject or lens is blocked
                }
                GuidanceState.ALIGNED_HOLDING, GuidanceState.GROUP_ALIGNED_HOLDING -> {
                    if (lastSpokenState != result.state && now - lastAlignedChimeMs >= 3000L) {
                        stereoPlayer.playAlignedChime(cueVol)
                        lastAlignedChimeMs = now
                        lastCountdownTickMs = now
                    } else if (!settings.countdownVoiceEnabled && now - lastCountdownTickMs >= 950L) {
                        stereoPlayer.playCountdownTick(cueVol)
                        lastCountdownTickMs = now
                    }
                }
                GuidanceState.ALIGNED_MANUAL_READY,
                GuidanceState.GROUP_ALIGNED_MANUAL_READY,
                GuidanceState.OBJECT_ALIGNED_MANUAL_READY,
                GuidanceState.LANDSCAPE_ALIGNED_MANUAL_READY -> {
                    if (lastSpokenState != result.state && now - lastAlignedChimeMs >= 3000L) {
                        stereoPlayer.playAlignedChime(cueVol)
                        lastAlignedChimeMs = now
                        lastBeepTimeMs = now
                    }
                }
                GuidanceState.AUTO_CAPTURE_NOW,
                GuidanceState.EYES_CLOSED,
                GuidanceState.WAIT_FOR_SMILE,
                GuidanceState.LANDSCAPE_HOLD_STILL -> {
                    // Handled by speech cue
                }
                else -> {
                    val intervalMs = (2100L - (result.centerProximity * 950f).toLong()).coerceIn(1150L, 2100L)
                    if (now - lastBeepTimeMs >= intervalMs && now - lastSpokenTimeMs >= 950L) {
                        stereoPlayer.playDirectionalBeep(
                            pan = result.stereoPan,
                            verticalOffset = result.verticalOffset,
                            proximity = result.centerProximity,
                            volume = cueVol
                        )
                        lastBeepTimeMs = now
                    }
                }
            }
        }

        // 2. Haptic feedback on alignment lock
        if (settings.hapticEnabled && result.isAligned && lastSpokenState != result.state) {
            if (now - lastVibrateTimeMs >= 600L) {
                vibratePattern(longArrayOf(0, 45, 55, 65))
                lastVibrateTimeMs = now
            }
        }

        // 3. Spoken guidance (Neural Voice Pack or Android High-Quality TTS)
        if (!settings.speechEnabled || settings.effectiveTtsVolume() <= 0.01f) {
            lastSpokenState = result.state
            return
        }

        // 3a. Neural 3-2-1 Countdown during aligned hold (never skip "3" due to earlier speech!)
        if (isHoldingState && settings.countdownVoiceEnabled && result.countdownNumber != null) {
            val count = result.countdownNumber
            if (lastSpokenCountdown != count) {
                val clip = when (count) {
                    3 -> VoiceClip.COUNT_3
                    2 -> VoiceClip.COUNT_2
                    else -> VoiceClip.COUNT_1
                }
                if (settings.audioCuesEnabled && cueVol > 0.01f) {
                    stereoPlayer.playCountdownTick(cueVol)
                }
                speakGuidanceClip(clip, clip.fallbackText)
                lastSpokenCountdown = count
                lastSpokenState = result.state
                lastSpokenTimeMs = now + 450L
                return
            }
            // While holding and countdown voice is active, don't overwrite countdown with routine text
            return
        }

        // 3b. Calm NO_FACE / NO_OBJECT: speak ONCE after 1.3s, then stay quiet until subject enters
        if (isEmptySubject) {
            if (!hasAnnouncedNoFaceSinceLastFace &&
                (now - noFaceFirstSeenMs >= 1300L) &&
                (now >= lastSpokenTimeMs + 1200L) &&
                !voiceBusy
            ) {
                val clip = clipForGuidanceState(result.state)
                speakGuidanceClip(clip, result.thaiPrompt)
                hasAnnouncedNoFaceSinceLastFace = true
                lastSpokenState = result.state
                lastSpokenTimeMs = now
            }
            return
        }

        // 3b-2. Calm scene atmosphere announcement in Landscape / Food mode when scene changes (never during countdown)
        if (result.sceneCategory != SceneCategory.UNKNOWN &&
            result.sceneCategory != lastAnnouncedScene &&
            !isHoldingState &&
            result.state != GuidanceState.LENS_BLOCKED &&
            now - lastSceneAnnounceMs >= 7500L &&
            now - lastSpokenTimeMs >= 1800L &&
            !voiceBusy
        ) {
            val sceneClip = when (result.sceneCategory) {
                SceneCategory.SKY_NATURE -> VoiceClip.SCENE_SKY_NATURE
                SceneCategory.WATER -> VoiceClip.SCENE_WATER
                SceneCategory.BUILDING -> VoiceClip.SCENE_BUILDING
                SceneCategory.INDOOR -> VoiceClip.SCENE_INDOOR
                SceneCategory.FOOD_DRINK -> VoiceClip.SCENE_FOOD
                SceneCategory.ELECTRONICS -> VoiceClip.SCENE_ELECTRONICS
                SceneCategory.EVERYDAY_OBJECT -> VoiceClip.SCENE_EVERYDAY_OBJECT
                SceneCategory.UNKNOWN -> null
            }
            if (sceneClip != null) {
                lastAnnouncedScene = result.sceneCategory
                lastSceneAnnounceMs = now
                speakGuidanceClip(sceneClip, sceneClip.fallbackText)
                lastSpokenTimeMs = now + 900L
                return
            }
        }

        // 3c. Announce group face count change when entering multi-person view (>= 2 faces)
        if (result.faceCount >= 2 && result.faceCount != lastAnnouncedGroupCount && now - lastSpokenTimeMs >= 1400L) {
            lastAnnouncedGroupCount = result.faceCount
            val groupClip = when (result.faceCount) {
                2 -> VoiceClip.GROUP_2
                3 -> VoiceClip.GROUP_3
                4 -> VoiceClip.GROUP_4
                else -> VoiceClip.GROUP_MANY
            }
            speakGuidanceClip(groupClip, groupClip.fallbackText)
            lastSpokenTimeMs = now + 950L
            return
        } else if (result.faceCount < 2) {
            lastAnnouncedGroupCount = result.faceCount
        }

        // 3d. Low-light warning (calm, spaced out every 12 seconds, never interrupts aligned hold)
        if (settings.lowLightWarningEnabled && result.isLowLight && !result.isAligned &&
            now - lastLowLightWarnMs >= 12000L && now - lastSpokenTimeMs >= 2000L && !voiceBusy
        ) {
            lastLowLightWarnMs = now
            speakGuidanceClip(VoiceClip.LOW_LIGHT, VoiceClip.LOW_LIGHT.fallbackText)
            lastSpokenTimeMs = now + 2000L
            return
        }

        // 3e. Primary alignment guidance (calm pacing; never chatter on Blink/Smile states)
        val stateChanged = result.state != lastSpokenState
        val repeatInterval = when (result.state) {
            GuidanceState.ALIGNED_HOLDING, GuidanceState.GROUP_ALIGNED_HOLDING -> 4500L
            GuidanceState.ALIGNED_MANUAL_READY, GuidanceState.GROUP_ALIGNED_MANUAL_READY -> 4200L
            GuidanceState.WAIT_FOR_SMILE, GuidanceState.EYES_CLOSED -> 4500L
            else -> 3200L
        }
        val minSwitchGap = when {
            result.state == GuidanceState.WAIT_FOR_SMILE || result.state == GuidanceState.EYES_CLOSED -> 2200L
            result.isAligned -> 900L
            else -> 1400L
        }

        val shouldSpeak = when {
            result.state == GuidanceState.AUTO_CAPTURE_NOW -> false // Let 3-2-1 / smile chime flow cleanly into capture success!
            isHoldingState && result.countdownNumber == null && settings.smileShutterEnabled && result.isSmiling -> false // Instant smile snap — don't start a speech sentence that gets cut off in 300ms
            voiceBusy -> false // Never chop off ongoing guidance speech
            stateChanged && (now - lastSpokenTimeMs >= minSwitchGap) -> true
            !stateChanged && (now - lastSpokenTimeMs >= repeatInterval) -> true
            else -> false
        }

        if (shouldSpeak) {
            val clip = clipForGuidanceState(result.state)
            speakGuidanceClip(clip, result.thaiPrompt)
            lastSpokenState = result.state
            lastSpokenTimeMs = now
        }
    }

    fun repeatLastGuidance() {
        talkBackQuietUntilMs = 0L
        val current = lastGuidance
        val cueVol = settings.effectiveCueVolume()
        if (current != null) {
            if (settings.audioCuesEnabled && cueVol > 0.01f) {
                if (current.isAligned) {
                    stereoPlayer.playAlignedChime(cueVol)
                } else if (current.state != GuidanceState.NO_FACE) {
                    stereoPlayer.playDirectionalBeep(
                        pan = current.stereoPan,
                        verticalOffset = current.verticalOffset,
                        proximity = current.centerProximity,
                        volume = cueVol
                    )
                } else {
                    stereoPlayer.playActionClick(cueVol)
                }
            }
            isAutomaticGuidanceSpeaking = false
            speakClipInternal(clipForGuidanceState(current.state), current.thaiPrompt)
            lastSpokenTimeMs = SystemClock.elapsedRealtime()
        } else {
            announceClip(VoiceClip.DETECTING_WAIT, playTone = true)
        }
    }

    fun announceWelcome() {
        isAutomaticGuidanceSpeaking = false
        val now = SystemClock.elapsedRealtime()
        protectedSpeechUntilMs = now + 4600L
        if (settings.audioCuesEnabled) {
            stereoPlayer.playAlignedChime(settings.effectiveCueVolume())
        }
        speakClipInternal(VoiceClip.WELCOME, VoiceClip.WELCOME.fallbackText)
        lastSpokenTimeMs = now + 4600L
        lastSpokenState = null
    }

    fun announceVoiceSelected(profile: VoiceProfile) {
        isAutomaticGuidanceSpeaking = false
        val now = SystemClock.elapsedRealtime()
        protectedSpeechUntilMs = now + 2000L
        if (settings.audioCuesEnabled) {
            stereoPlayer.playActionClick(settings.effectiveCueVolume())
        }
        if (settings.hapticEnabled) {
            vibrateOneShot(35L)
        }
        if (profile == VoiceProfile.ANDROID_SYSTEM) {
            neuralVoicePlayer.stop()
            speakWithAndroidTts("เลือกเสียงระบบแอนดรอยด์คุณภาพสูงแล้ว")
        } else {
            speakClipInternal(VoiceClip.VOICE_SELECTED, "เลือกเสียง ${profile.displayNameThai} แล้ว")
        }
        lastSpokenTimeMs = now + 2000L
    }

    fun announceEditAppliedClip(clip: VoiceClip) {
        isAutomaticGuidanceSpeaking = false
        val now = SystemClock.elapsedRealtime()
        protectedSpeechUntilMs = now + 2200L
        if (settings.audioCuesEnabled) {
            stereoPlayer.playAlignedChime(settings.effectiveCueVolume())
        }
        if (settings.hapticEnabled) {
            vibratePattern(longArrayOf(0, 35, 45, 50))
        }
        speakClipInternal(clip, clip.fallbackText)
        lastSpokenTimeMs = now + 2200L
    }

    fun announceClip(clip: VoiceClip, playTone: Boolean = true) {
        isAutomaticGuidanceSpeaking = false
        val now = SystemClock.elapsedRealtime()
        protectedSpeechUntilMs = now + 1800L
        if (playTone && settings.audioCuesEnabled) {
            stereoPlayer.playActionClick(settings.effectiveCueVolume())
        }
        if (settings.hapticEnabled) {
            vibrateOneShot(30L)
        }
        speakClipInternal(clip, clip.fallbackText)
        lastSpokenTimeMs = now + 1800L
    }

    fun announceClipSequence(
        clips: List<VoiceClip>,
        fallbackText: String,
        playTone: Boolean = true
    ) {
        isAutomaticGuidanceSpeaking = false
        if (playTone && settings.audioCuesEnabled) {
            stereoPlayer.playActionClick(settings.effectiveCueVolume())
        }
        if (settings.hapticEnabled) {
            vibrateOneShot(30L)
        }
        val vol = settings.effectiveTtsVolume()
        if (vol <= 0.01f) return

        val profile = settings.voiceProfile
        if (profile != VoiceProfile.ANDROID_SYSTEM && clips.isNotEmpty()) {
            tts?.stop()
            val played = neuralVoicePlayer.playSequence(
                clips = clips,
                profile = profile,
                volume = vol,
                speechRate = settings.speechRate
            )
            if (played) {
                lastSpokenTimeMs = SystemClock.elapsedRealtime() + 1200L
                return
            }
        }
        neuralVoicePlayer.stop()
        speakWithAndroidTts(fallbackText)
        lastSpokenTimeMs = SystemClock.elapsedRealtime() + 1200L
    }

    fun announceAction(text: String, playTone: Boolean = true) {
        isAutomaticGuidanceSpeaking = false
        if (playTone && settings.audioCuesEnabled) {
            stereoPlayer.playActionClick(settings.effectiveCueVolume())
        }
        if (settings.hapticEnabled) {
            vibrateOneShot(30L)
        }
        neuralVoicePlayer.stop()
        speakWithAndroidTts(text)
        lastSpokenTimeMs = SystemClock.elapsedRealtime()
    }

    fun announceCaptureSuccess() {
        isAutomaticGuidanceSpeaking = false
        val now = SystemClock.elapsedRealtime()
        // Protect the entire ~3.4s capture confirmation + calm breath before resuming face guidance
        protectedSpeechUntilMs = now + 4500L
        if (settings.audioCuesEnabled) {
            stereoPlayer.playShutterSuccessChime(settings.effectiveCueVolume())
        }
        if (settings.hapticEnabled) {
            vibratePattern(longArrayOf(0, 70, 50, 90))
        }
        speakClipInternal(VoiceClip.CAPTURE_SUCCESS, VoiceClip.CAPTURE_SUCCESS.fallbackText)
        lastSpokenTimeMs = now + 4500L
        lastSpokenState = null
        lastSpokenCountdown = null
        noFaceFirstSeenMs = 0L
        hasAnnouncedNoFaceSinceLastFace = false
    }

    fun announceErrorClip(clip: VoiceClip) {
        isAutomaticGuidanceSpeaking = false
        if (settings.audioCuesEnabled) {
            stereoPlayer.playErrorTone(settings.effectiveCueVolume())
        }
        if (settings.hapticEnabled) {
            vibrateOneShot(120L)
        }
        speakClipInternal(clip, clip.fallbackText)
        lastSpokenTimeMs = SystemClock.elapsedRealtime()
    }

    fun announceError(text: String) {
        isAutomaticGuidanceSpeaking = false
        if (settings.audioCuesEnabled) {
            stereoPlayer.playErrorTone(settings.effectiveCueVolume())
        }
        if (settings.hapticEnabled) {
            vibrateOneShot(120L)
        }
        neuralVoicePlayer.stop()
        speakWithAndroidTts(text)
        lastSpokenTimeMs = SystemClock.elapsedRealtime()
    }

    fun playStereoDemo() {
        isAutomaticGuidanceSpeaking = false
        val vol = settings.effectiveCueVolume().coerceAtLeast(0.5f)
        stereoPlayer.playStereoDemo(vol)
        speakClipInternal(VoiceClip.TEST_STEREO, VoiceClip.TEST_STEREO.fallbackText)
    }

    fun resetGuidanceThrottle() {
        lastSpokenState = null
        lastSpokenTimeMs = 0L
        lastBeepTimeMs = 0L
        lastSpokenCountdown = null
        lastAnnouncedGroupCount = 0
        noFaceFirstSeenMs = 0L
        hasAnnouncedNoFaceSinceLastFace = false
        lastAnnouncedScene = SceneCategory.UNKNOWN
        lastSceneAnnounceMs = 0L
    }

    private fun speakGuidanceClip(clip: VoiceClip, fallbackText: String) {
        isAutomaticGuidanceSpeaking = true
        speakClipInternal(clip, fallbackText)
    }

    private fun speakClipInternal(clip: VoiceClip, fallbackText: String) {
        val vol = settings.effectiveTtsVolume()
        if (vol <= 0.01f) return

        val profile = settings.voiceProfile
        if (profile != VoiceProfile.ANDROID_SYSTEM) {
            tts?.stop()
            val played = neuralVoicePlayer.play(
                clip = clip,
                profile = profile,
                volume = vol,
                speechRate = settings.speechRate
            )
            if (played) return
        }
        neuralVoicePlayer.stop()
        speakWithAndroidTts(fallbackText)
    }

    private fun speakWithAndroidTts(text: String) {
        val vol = settings.effectiveTtsVolume()
        if (vol <= 0.01f) return
        if (!ttsReady) {
            pendingTtsSpeech = text
            return
        }
        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, vol)
        }
        tts?.setSpeechRate(settings.speechRate)
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, params, "fg_${SystemClock.elapsedRealtime()}")
    }

    private fun clipForGuidanceState(state: GuidanceState): VoiceClip = when (state) {
        GuidanceState.NO_FACE -> VoiceClip.NO_FACE
        GuidanceState.TOO_CLOSE -> VoiceClip.TOO_CLOSE
        GuidanceState.TOO_FAR -> VoiceClip.TOO_FAR
        GuidanceState.MOVE_LEFT -> VoiceClip.MOVE_LEFT
        GuidanceState.MOVE_RIGHT -> VoiceClip.MOVE_RIGHT
        GuidanceState.MOVE_UP -> VoiceClip.MOVE_UP
        GuidanceState.MOVE_DOWN -> VoiceClip.MOVE_DOWN
        GuidanceState.MOVE_LEFT_UP -> VoiceClip.MOVE_LEFT_UP
        GuidanceState.MOVE_LEFT_DOWN -> VoiceClip.MOVE_LEFT_DOWN
        GuidanceState.MOVE_RIGHT_UP -> VoiceClip.MOVE_RIGHT_UP
        GuidanceState.MOVE_RIGHT_DOWN -> VoiceClip.MOVE_RIGHT_DOWN
        GuidanceState.CAMERA_LOW_ANGLE -> VoiceClip.TILT_LOW_ANGLE
        GuidanceState.CAMERA_HIGH_ANGLE -> VoiceClip.TILT_HIGH_ANGLE
        GuidanceState.PHONE_TILTED_LEFT -> VoiceClip.PHONE_TILT_LEFT
        GuidanceState.PHONE_TILTED_RIGHT -> VoiceClip.PHONE_TILT_RIGHT
        GuidanceState.HEAD_CHIN_DOWN -> VoiceClip.HEAD_CHIN_DOWN
        GuidanceState.HEAD_CHIN_UP -> VoiceClip.HEAD_CHIN_UP
        GuidanceState.TURN_FACE_STRAIGHT -> VoiceClip.TURN_FACE_STRAIGHT
        GuidanceState.STRAIGHTEN_CAMERA -> VoiceClip.STRAIGHTEN_CAMERA
        GuidanceState.GROUP_STEP_BACK -> VoiceClip.GROUP_STEP_BACK
        GuidanceState.GROUP_EDGE_LEFT -> VoiceClip.GROUP_EDGE_LEFT
        GuidanceState.GROUP_EDGE_RIGHT -> VoiceClip.GROUP_EDGE_RIGHT
        GuidanceState.EYES_CLOSED -> VoiceClip.OPEN_EYES
        GuidanceState.WAIT_FOR_SMILE -> VoiceClip.SMILE_PROMPT
        GuidanceState.ALIGNED_HOLDING -> VoiceClip.ALIGNED_HOLDING
        GuidanceState.GROUP_ALIGNED_HOLDING -> VoiceClip.GROUP_ALIGNED_HOLDING
        GuidanceState.ALIGNED_MANUAL_READY -> VoiceClip.ALIGNED_MANUAL_READY
        GuidanceState.GROUP_ALIGNED_MANUAL_READY -> VoiceClip.GROUP_ALIGNED_MANUAL
        GuidanceState.AUTO_CAPTURE_NOW -> VoiceClip.AUTO_CAPTURE_NOW
        GuidanceState.LENS_BLOCKED -> VoiceClip.LENS_BLOCKED
        GuidanceState.NO_FOOD -> VoiceClip.OBJ_NO_FOOD
        GuidanceState.NO_OBJECT -> VoiceClip.OBJ_NO_ITEM
        GuidanceState.OBJECT_TOO_CLOSE -> VoiceClip.OBJ_TOO_CLOSE
        GuidanceState.OBJECT_TOO_FAR -> VoiceClip.OBJ_TOO_FAR
        GuidanceState.TILT_DOWN_FOR_FOOD -> VoiceClip.OBJ_TILT_DOWN
        GuidanceState.TILT_UP_FOR_FOOD -> VoiceClip.OBJ_TILT_UP
        GuidanceState.FLATTEN_FOR_TOPDOWN -> VoiceClip.OBJ_FLATTEN_90
        GuidanceState.OBJECT_ALIGNED_MANUAL_READY -> VoiceClip.OBJ_ALIGNED_MANUAL
        GuidanceState.LANDSCAPE_TOO_HIGH -> VoiceClip.LAND_TOO_HIGH
        GuidanceState.LANDSCAPE_TOO_LOW -> VoiceClip.LAND_TOO_LOW
        GuidanceState.LANDSCAPE_HOLD_STILL -> VoiceClip.LAND_HOLD_STILL
        GuidanceState.LANDSCAPE_ALIGNED_MANUAL_READY -> VoiceClip.LAND_ALIGNED_MANUAL
    }

    private fun vibrateOneShot(durationMs: Long) {
        val v = vibrator ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                v.vibrate(VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(durationMs)
            }
        } catch (_: Throwable) {
        }
    }

    private fun vibratePattern(timings: LongArray) {
        val v = vibrator ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                v.vibrate(VibrationEffect.createWaveform(timings, -1))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(timings, -1)
            }
        } catch (_: Throwable) {
        }
    }

    fun release() {
        neuralVoicePlayer.release()
        stereoPlayer.release()
        tts?.stop()
        tts?.shutdown()
        tts = null
    }

    companion object {
        private fun resolveVibrator(context: Context): Vibrator? {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                manager?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        }
    }
}
