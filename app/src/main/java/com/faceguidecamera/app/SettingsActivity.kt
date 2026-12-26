package com.faceguidecamera.app

import android.content.ClipboardManager
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.widget.SeekBar
import androidx.appcompat.app.AppCompatActivity
import com.faceguidecamera.app.audio.GuidanceAudioEngine
import com.faceguidecamera.app.audio.VoiceClip
import com.faceguidecamera.app.databinding.ActivitySettingsBinding
import com.faceguidecamera.app.settings.AppSettings
import com.faceguidecamera.app.settings.BlinkGuardMode
import com.faceguidecamera.app.settings.FramingPreset
import com.faceguidecamera.app.settings.VoiceProfile
import java.util.Locale
import kotlin.math.roundToInt

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var settings: AppSettings
    private lateinit var audioEngine: GuidanceAudioEngine

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        settings = AppSettings(this)
        audioEngine = GuidanceAudioEngine(this, settings)

        bindCurrentValues()
        bindListeners()
    }

    override fun onPause() {
        audioEngine.stopSpeechNow()
        super.onPause()
    }

    override fun onDestroy() {
        audioEngine.release()
        super.onDestroy()
    }

    private fun bindCurrentValues() {
        when (settings.voiceProfile) {
            VoiceProfile.PREMWADEE_NEURAL -> binding.rbVoicePremwadee.isChecked = true
            VoiceProfile.NIWAT_NEURAL -> binding.rbVoiceNiwat.isChecked = true
            VoiceProfile.ANDROID_SYSTEM -> binding.rbVoiceAndroid.isChecked = true
        }

        binding.switchEyeLevelGuard.isChecked = settings.eyeLevelGuardEnabled
        binding.switchCountdownVoice.isChecked = settings.countdownVoiceEnabled
        binding.switchLowLight.isChecked = settings.lowLightWarningEnabled
        binding.switchSmileShutter.isChecked = settings.smileShutterEnabled

        when (settings.framingPreset) {
            FramingPreset.HALF_BODY -> binding.rbFramingHalfBody.isChecked = true
            FramingPreset.CLOSE_UP -> binding.rbFramingCloseUp.isChecked = true
        }

        when (settings.blinkGuardMode) {
            BlinkGuardMode.OFF -> binding.rbBlinkOff.isChecked = true
            BlinkGuardMode.BACK_CAMERA_ONLY -> binding.rbBlinkBackOnly.isChecked = true
            BlinkGuardMode.ALWAYS -> binding.rbBlinkAlways.isChecked = true
        }

        binding.switchSpeech.isChecked = settings.speechEnabled
        binding.switchAudioCues.isChecked = settings.audioCuesEnabled
        binding.switchHaptic.isChecked = settings.hapticEnabled
        binding.switchVolumeShutter.isChecked = settings.volumeKeyShutterEnabled

        binding.seekMasterVolume.progress = (settings.masterVolume * 100f).roundToInt()
        binding.seekTtsVolume.progress = (settings.ttsVolume * 100f).roundToInt()
        binding.seekCueVolume.progress = (settings.cueVolume * 100f).roundToInt()
        binding.seekSpeechRate.progress = ((settings.speechRate - 0.6f) * 100f).roundToInt().coerceIn(0, 120)

        when (settings.autoCaptureHoldMs) {
            1000L -> binding.rbHold10.isChecked = true
            1500L -> binding.rbHold15.isChecked = true
            2000L -> binding.rbHold20.isChecked = true
            else -> binding.rbHold30.isChecked = true
        }

        binding.etGeminiApiKey.setText(settings.userGeminiApiKey)
        refreshGeminiKeyStatus()
        refreshSliderLabels()
    }

    private fun bindListeners() {
        binding.rgVoiceProfile.setOnCheckedChangeListener { _, checkedId ->
            val profile = when (checkedId) {
                R.id.rbVoiceNiwat -> VoiceProfile.NIWAT_NEURAL
                R.id.rbVoiceAndroid -> VoiceProfile.ANDROID_SYSTEM
                else -> VoiceProfile.PREMWADEE_NEURAL
            }
            settings.voiceProfile = profile
            audioEngine.announceVoiceSelected(profile)
        }

        binding.btnTestWelcome.setOnClickListener {
            audioEngine.announceWelcome()
        }

        binding.switchEyeLevelGuard.setOnCheckedChangeListener { _, isChecked ->
            settings.eyeLevelGuardEnabled = isChecked
            audioEngine.announceClip(
                if (isChecked) VoiceClip.EYE_LEVEL_ON else VoiceClip.EYE_LEVEL_OFF,
                playTone = true
            )
        }

        binding.switchCountdownVoice.setOnCheckedChangeListener { _, isChecked ->
            settings.countdownVoiceEnabled = isChecked
            audioEngine.announceAction(
                if (isChecked) "เปิดเสียงนับถอยหลังสามสองหนึ่งแล้ว" else "ปิดเสียงนับถอยหลังแล้ว",
                playTone = true
            )
        }

        binding.switchLowLight.setOnCheckedChangeListener { _, isChecked ->
            settings.lowLightWarningEnabled = isChecked
            audioEngine.announceAction(
                if (isChecked) "เปิดแจ้งเตือนแสงมืดแล้ว" else "ปิดแจ้งเตือนแสงมืดแล้ว",
                playTone = true
            )
        }

        binding.switchSmileShutter.setOnCheckedChangeListener { _, isChecked ->
            settings.smileShutterEnabled = isChecked
            audioEngine.announceClip(
                if (isChecked) VoiceClip.SMILE_ON else VoiceClip.SMILE_OFF,
                playTone = true
            )
        }

        binding.rgFramingPreset.setOnCheckedChangeListener { _, checkedId ->
            val preset = if (checkedId == R.id.rbFramingCloseUp) {
                FramingPreset.CLOSE_UP
            } else {
                FramingPreset.HALF_BODY
            }
            settings.framingPreset = preset
            audioEngine.announceClip(
                if (preset == FramingPreset.HALF_BODY) VoiceClip.FRAMING_HALF_BODY else VoiceClip.FRAMING_CLOSE_UP,
                playTone = true
            )
        }

        binding.rgBlinkGuard.setOnCheckedChangeListener { _, checkedId ->
            val mode = when (checkedId) {
                R.id.rbBlinkBackOnly -> BlinkGuardMode.BACK_CAMERA_ONLY
                R.id.rbBlinkAlways -> BlinkGuardMode.ALWAYS
                else -> BlinkGuardMode.OFF
            }
            settings.blinkGuardMode = mode
            val clip = when (mode) {
                BlinkGuardMode.OFF -> VoiceClip.BLINK_OFF
                BlinkGuardMode.BACK_CAMERA_ONLY -> VoiceClip.BLINK_BACK
                BlinkGuardMode.ALWAYS -> VoiceClip.BLINK_ALL
            }
            audioEngine.announceClip(clip, playTone = true)
        }

        binding.switchSpeech.setOnCheckedChangeListener { _, isChecked ->
            settings.speechEnabled = isChecked
            audioEngine.announceAction(
                if (isChecked) "เปิดเสียงพูดภาษาไทยแล้ว" else "ปิดเสียงพูดภาษาไทยแล้ว",
                playTone = true
            )
        }

        binding.switchAudioCues.setOnCheckedChangeListener { _, isChecked ->
            settings.audioCuesEnabled = isChecked
            audioEngine.announceAction(
                if (isChecked) "เปิดเสียงสัญญาณบี๊บแยกซ้ายขวาแล้ว" else "ปิดเสียงสัญญาณบี๊บแล้ว",
                playTone = isChecked
            )
        }

        binding.switchHaptic.setOnCheckedChangeListener { _, isChecked ->
            settings.hapticEnabled = isChecked
            audioEngine.announceAction(
                if (isChecked) "เปิดระบบสั่นแจ้งเตือนแล้ว" else "ปิดระบบสั่นแล้ว",
                playTone = true
            )
        }

        binding.switchVolumeShutter.setOnCheckedChangeListener { _, isChecked ->
            settings.volumeKeyShutterEnabled = isChecked
            audioEngine.announceAction(
                if (isChecked) "เปิดใช้ปุ่มเพิ่มลดเสียงถ่ายรูปแล้ว" else "ปิดใช้ปุ่มเพิ่มลดเสียงถ่ายรูปแล้ว",
                playTone = true
            )
        }

        binding.btnTestStereo.setOnClickListener {
            audioEngine.playStereoDemo()
        }

        binding.seekMasterVolume.setOnSeekBarChangeListener(simpleSeekListener { progress, fromUser ->
            settings.masterVolume = progress / 100f
            refreshSliderLabels()
            if (fromUser) {
                audioEngine.announceAction("ระดับเสียงหลัก $progress เปอร์เซ็นต์", playTone = true)
            }
        })
        binding.btnMasterVolumeMinus.setOnClickListener {
            stepPercentSlider(binding.seekMasterVolume, -10, "ระดับเสียงหลัก", playTone = true) {
                settings.masterVolume = it / 100f
            }
        }
        binding.btnMasterVolumePlus.setOnClickListener {
            stepPercentSlider(binding.seekMasterVolume, +10, "ระดับเสียงหลัก", playTone = true) {
                settings.masterVolume = it / 100f
            }
        }

        binding.seekTtsVolume.setOnSeekBarChangeListener(simpleSeekListener { progress, fromUser ->
            settings.ttsVolume = progress / 100f
            refreshSliderLabels()
            if (fromUser) {
                audioEngine.announceAction("ระดับเสียงพูด $progress เปอร์เซ็นต์", playTone = false)
            }
        })
        binding.btnTtsVolumeMinus.setOnClickListener {
            stepPercentSlider(binding.seekTtsVolume, -10, "ระดับเสียงพูด", playTone = false) {
                settings.ttsVolume = it / 100f
            }
        }
        binding.btnTtsVolumePlus.setOnClickListener {
            stepPercentSlider(binding.seekTtsVolume, +10, "ระดับเสียงพูด", playTone = false) {
                settings.ttsVolume = it / 100f
            }
        }

        binding.seekCueVolume.setOnSeekBarChangeListener(simpleSeekListener { progress, fromUser ->
            settings.cueVolume = progress / 100f
            refreshSliderLabels()
            if (fromUser) {
                audioEngine.announceAction("ระดับเสียงสัญญาณบี๊บ $progress เปอร์เซ็นต์", playTone = true)
            }
        })
        binding.btnCueVolumeMinus.setOnClickListener {
            stepPercentSlider(binding.seekCueVolume, -10, "ระดับเสียงสัญญาณบี๊บ", playTone = true) {
                settings.cueVolume = it / 100f
            }
        }
        binding.btnCueVolumePlus.setOnClickListener {
            stepPercentSlider(binding.seekCueVolume, +10, "ระดับเสียงสัญญาณบี๊บ", playTone = true) {
                settings.cueVolume = it / 100f
            }
        }

        binding.seekSpeechRate.setOnSeekBarChangeListener(simpleSeekListener { progress, fromUser ->
            val rate = 0.6f + (progress / 100f)
            settings.speechRate = rate
            audioEngine.applySettings()
            refreshSliderLabels()
            if (fromUser) {
                val formatted = String.format(Locale.US, "%.1f", rate)
                audioEngine.announceAction("ความเร็วเสียงพูด $formatted เท่า", playTone = false)
            }
        })
        binding.btnSpeechRateMinus.setOnClickListener {
            stepSpeechRateSlider(-10)
        }
        binding.btnSpeechRatePlus.setOnClickListener {
            stepSpeechRateSlider(+10)
        }

        binding.rgAutoHold.setOnCheckedChangeListener { _, checkedId ->
            val holdMs = when (checkedId) {
                R.id.rbHold10 -> 1000L
                R.id.rbHold15 -> 1500L
                R.id.rbHold30 -> 3000L
                else -> 2000L
            }
            settings.autoCaptureHoldMs = holdMs
            val secText = String.format(Locale.US, "%.1f", holdMs / 1000f)
            audioEngine.announceAction("ตั้งเวลาถือกล้องนิ่งก่อนถ่ายอัตโนมัติ $secText วินาที", playTone = true)
        }

        binding.etGeminiApiKey.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                settings.userGeminiApiKey = s?.toString().orEmpty()
                refreshGeminiKeyStatus()
            }
        })

        binding.btnPasteGeminiKey.setOnClickListener {
            val cm = getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager
            val clipText = cm?.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()?.trim().orEmpty()
            if (clipText.isEmpty()) {
                audioEngine.announceAction("ไม่พบข้อความในคลิปบอร์ด", playTone = true)
            } else {
                binding.etGeminiApiKey.setText(clipText)
                settings.userGeminiApiKey = clipText
                refreshGeminiKeyStatus()
                audioEngine.announceAction("วางและบันทึกคีย์ Gemini ฟรีของคุณเรียบร้อยแล้ว", playTone = true)
            }
        }

        binding.btnClearGeminiKey.setOnClickListener {
            binding.etGeminiApiKey.setText("")
            settings.userGeminiApiKey = ""
            refreshGeminiKeyStatus()
            audioEngine.announceAction("ล้างคีย์ Gemini เรียบร้อยแล้ว กลับไปใช้โหมดส่งไปแอปเอไอฟรีในเครื่อง", playTone = true)
        }

        binding.btnBackSave.setOnClickListener {
            finishWithAnnouncement()
        }
    }

    private fun stepPercentSlider(
        seekBar: SeekBar,
        delta: Int,
        label: String,
        playTone: Boolean,
        onApply: (Int) -> Unit
    ) {
        val current = seekBar.progress
        val next = (current + delta).coerceIn(0, seekBar.max)
        if (next == current) {
            val edgeText = if (delta < 0) "ต่ำสุดแล้ว" else "สูงสุดแล้ว"
            audioEngine.announceAction("$label $edgeText $current เปอร์เซ็นต์", playTone = true)
            return
        }
        seekBar.progress = next
        onApply(next)
        refreshSliderLabels()
        audioEngine.announceAction("$label $next เปอร์เซ็นต์", playTone = playTone)
    }

    private fun stepSpeechRateSlider(delta: Int) {
        val seekBar = binding.seekSpeechRate
        val current = seekBar.progress
        val next = (current + delta).coerceIn(0, seekBar.max)
        val rate = 0.6f + (next / 100f)
        val formatted = String.format(Locale.US, "%.1f", rate)
        if (next == current) {
            val edgeText = if (delta < 0) "ช้าสุดแล้ว" else "เร็วสุดแล้ว"
            audioEngine.announceAction("ความเร็วเสียงพูด $edgeText $formatted เท่า", playTone = true)
            return
        }
        seekBar.progress = next
        settings.speechRate = rate
        audioEngine.applySettings()
        refreshSliderLabels()
        audioEngine.announceAction("ความเร็วเสียงพูด $formatted เท่า", playTone = true)
    }

    private fun refreshSliderLabels() {
        val masterPct = binding.seekMasterVolume.progress
        val ttsPct = binding.seekTtsVolume.progress
        val cuePct = binding.seekCueVolume.progress
        val rate = 0.6f + (binding.seekSpeechRate.progress / 100f)
        val rateStr = String.format(Locale.US, "%.1f", rate)

        binding.tvMasterVolumeLabel.text = "${getString(R.string.label_master_volume)}: $masterPct%"
        binding.tvTtsVolumeLabel.text = "${getString(R.string.label_tts_volume)}: $ttsPct%"
        binding.tvCueVolumeLabel.text = "${getString(R.string.label_cue_volume)}: $cuePct%"
        binding.tvSpeechRateLabel.text = "${getString(R.string.label_speech_rate)}: ${rateStr}x"

        binding.seekMasterVolume.contentDescription = binding.tvMasterVolumeLabel.text
        binding.seekTtsVolume.contentDescription = binding.tvTtsVolumeLabel.text
        binding.seekCueVolume.contentDescription = binding.tvCueVolumeLabel.text
        binding.seekSpeechRate.contentDescription = binding.tvSpeechRateLabel.text

        binding.btnMasterVolumeMinus.contentDescription = "ลดระดับเสียงหลัก ปัจจุบัน $masterPct เปอร์เซ็นต์"
        binding.btnMasterVolumePlus.contentDescription = "เพิ่มระดับเสียงหลัก ปัจจุบัน $masterPct เปอร์เซ็นต์"
        binding.btnTtsVolumeMinus.contentDescription = "ลดระดับเสียงพูด ปัจจุบัน $ttsPct เปอร์เซ็นต์"
        binding.btnTtsVolumePlus.contentDescription = "เพิ่มระดับเสียงพูด ปัจจุบัน $ttsPct เปอร์เซ็นต์"
        binding.btnCueVolumeMinus.contentDescription = "ลดระดับเสียงสัญญาณบี๊บ ปัจจุบัน $cuePct เปอร์เซ็นต์"
        binding.btnCueVolumePlus.contentDescription = "เพิ่มระดับเสียงสัญญาณบี๊บ ปัจจุบัน $cuePct เปอร์เซ็นต์"
        binding.btnSpeechRateMinus.contentDescription = "ลดความเร็วเสียงพูด ปัจจุบัน $rateStr เท่า"
        binding.btnSpeechRatePlus.contentDescription = "เพิ่มความเร็วเสียงพูด ปัจจุบัน $rateStr เท่า"
    }

    private fun refreshGeminiKeyStatus() {
        val hasKey = settings.userGeminiApiKey.isNotEmpty()
        binding.tvGeminiKeyStatus.text = if (hasKey) {
            "สถานะ: บันทึกคีย์ของคุณแล้ว (กดอธิบายรูปจะอ่านจบในแอปทันที)"
        } else {
            "สถานะ: ยังไม่ได้ใส่คีย์ (ใช้โหมดส่งไปแอป AI ฟรีในเครื่อง)"
        }
    }

    private fun finishWithAnnouncement() {
        audioEngine.announceClip(VoiceClip.SETTINGS_SAVED, playTone = true)
        finish()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_ESCAPE) {
            finishWithAnnouncement()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun simpleSeekListener(onStopOrChanged: (progress: Int, fromUser: Boolean) -> Unit): SeekBar.OnSeekBarChangeListener {
        return object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                refreshSliderLabels()
                if (fromUser && seekBar != null && !seekBar.isPressed) {
                    onStopOrChanged(progress, true)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                seekBar?.let { onStopOrChanged(it.progress, true) }
            }
        }
    }
}
