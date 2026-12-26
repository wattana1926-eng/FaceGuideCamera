package com.faceguidecamera.app

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.widget.SeekBar
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.lifecycle.lifecycleScope
import com.faceguidecamera.app.audio.GuidanceAudioEngine
import com.faceguidecamera.app.audio.VoiceClip
import com.faceguidecamera.app.databinding.ActivityPhotoEditorBinding
import com.faceguidecamera.app.editor.AiPhotoAdvisor
import com.faceguidecamera.app.editor.BeautyMode
import com.faceguidecamera.app.editor.CropAspect
import com.faceguidecamera.app.editor.EditVerificationMetrics
import com.faceguidecamera.app.editor.LoadedPhotoContext
import com.faceguidecamera.app.editor.PhotoEditParams
import com.faceguidecamera.app.editor.PhotoEditorEngine
import com.faceguidecamera.app.editor.PhotoPreset
import com.faceguidecamera.app.review.AiImageDescriber
import com.faceguidecamera.app.settings.AppSettings
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

class PhotoEditorActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPhotoEditorBinding
    private lateinit var settings: AppSettings
    private lateinit var audioEngine: GuidanceAudioEngine
    private lateinit var editorEngine: PhotoEditorEngine

    private var photoContext: LoadedPhotoContext? = null
    private var currentParams = PhotoEditParams()
    private val undoStack = ArrayDeque<PhotoEditParams>()
    private var currentRenderedBitmap: Bitmap? = null
    private var savedEditedUri: Uri? = null
    private var showingBeforeOriginal = false
    private var suppressSliderCallbacks = false
    private var renderJob: Job? = null
    private var aiDescDialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = ""
        binding = ActivityPhotoEditorBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setAccessibilityPaneTitle(window.decorView, "")

        settings = AppSettings(this)
        audioEngine = GuidanceAudioEngine(this, settings)
        editorEngine = PhotoEditorEngine(this)

        val uriStr = intent.getStringExtra(EXTRA_PHOTO_URI)
        val photoUri = intent.data ?: uriStr?.let { Uri.parse(it) }
        if (photoUri == null) {
            audioEngine.announceError("ไม่พบรูปที่ต้องการแต่ง")
            finish()
            return
        }

        setupControls()
        setControlsEnabled(false)
        loadAndAnalyzePhoto(photoUri)
    }

    override fun dispatchPopulateAccessibilityEvent(event: AccessibilityEvent?): Boolean {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            return true
        }
        return super.dispatchPopulateAccessibilityEvent(event)
    }

    override fun onPause() {
        audioEngine.stopSpeechNow()
        super.onPause()
    }

    override fun onDestroy() {
        aiDescDialog?.dismiss()
        renderJob?.cancel()
        recycleRenderedBitmap()
        photoContext?.sourceBitmap?.recycle()
        editorEngine.release()
        audioEngine.release()
        super.onDestroy()
    }

    private fun setupControls() {
        binding.btnAiAutoEnhance.setOnClickListener { runAiAutoEnhance() }
        binding.btnBeautyMode.setOnClickListener { cycleBeautyMode() }
        binding.btnAutoStraighten.setOnClickListener { toggleAutoStraighten() }
        binding.btnCyclePreset.setOnClickListener { cyclePreset() }
        binding.btnSmartCrop.setOnClickListener { cycleSmartCrop() }
        binding.btnRotateLeft.setOnClickListener { rotateImage(-1) }
        binding.btnRotateRight.setOnClickListener { rotateImage(1) }
        binding.btnCompare.setOnClickListener { toggleBeforeAfter() }
        binding.btnUndo.setOnClickListener { undoLastEdit() }
        binding.btnResetEdit.setOnClickListener { resetToOriginal() }
        binding.btnSaveCopy.setOnClickListener { saveEditedCopy() }
        binding.btnShareEdited.setOnClickListener { shareSavedEditedCopy() }
        binding.btnDescribeEditedWithAi.setOnClickListener { triggerEditorAiDescription() }
        binding.btnEditorBack.setOnClickListener { finish() }

        binding.seekEditBrightness.setOnSeekBarChangeListener(editorSeekListener { progress ->
            val value = progress - 50
            applyManualChange(currentParams.copy(brightness = value, isAiAutoEnhanced = false))
            audioEngine.announceAction("ความสว่าง $value เปอร์เซ็นต์", playTone = false)
        })
        binding.btnBrightnessMinus.setOnClickListener {
            stepEditorSlider(binding.seekEditBrightness, -10, offset = -50, label = "ความสว่าง") { value ->
                applyManualChange(currentParams.copy(brightness = value, isAiAutoEnhanced = false))
            }
        }
        binding.btnBrightnessPlus.setOnClickListener {
            stepEditorSlider(binding.seekEditBrightness, +10, offset = -50, label = "ความสว่าง") { value ->
                applyManualChange(currentParams.copy(brightness = value, isAiAutoEnhanced = false))
            }
        }

        binding.seekEditSharpness.setOnSeekBarChangeListener(editorSeekListener { progress ->
            applyManualChange(currentParams.copy(sharpness = progress, isAiAutoEnhanced = false))
            audioEngine.announceAction("ความคมชัด $progress เปอร์เซ็นต์", playTone = false)
        })
        binding.btnSharpnessMinus.setOnClickListener {
            stepEditorSlider(binding.seekEditSharpness, -10, offset = 0, label = "ความคมชัด") { value ->
                applyManualChange(currentParams.copy(sharpness = value, isAiAutoEnhanced = false))
            }
        }
        binding.btnSharpnessPlus.setOnClickListener {
            stepEditorSlider(binding.seekEditSharpness, +10, offset = 0, label = "ความคมชัด") { value ->
                applyManualChange(currentParams.copy(sharpness = value, isAiAutoEnhanced = false))
            }
        }

        binding.seekEditSaturation.setOnSeekBarChangeListener(editorSeekListener { progress ->
            val value = progress - 100
            applyManualChange(currentParams.copy(saturation = value, isAiAutoEnhanced = false))
            audioEngine.announceAction("สีสัน $value เปอร์เซ็นต์", playTone = false)
        })
        binding.btnSaturationMinus.setOnClickListener {
            stepEditorSlider(binding.seekEditSaturation, -10, offset = -100, label = "สีสัน") { value ->
                applyManualChange(currentParams.copy(saturation = value, isAiAutoEnhanced = false))
            }
        }
        binding.btnSaturationPlus.setOnClickListener {
            stepEditorSlider(binding.seekEditSaturation, +10, offset = -100, label = "สีสัน") { value ->
                applyManualChange(currentParams.copy(saturation = value, isAiAutoEnhanced = false))
            }
        }

        binding.seekEditSkinSmooth.setOnSeekBarChangeListener(editorSeekListener { progress ->
            applyManualChange(currentParams.copy(skinSmooth = progress, isAiAutoEnhanced = false))
            audioEngine.announceAction("ผิวเนียน $progress เปอร์เซ็นต์", playTone = false)
        })
        binding.btnSkinSmoothMinus.setOnClickListener {
            stepEditorSlider(binding.seekEditSkinSmooth, -10, offset = 0, label = "ผิวเนียน") { value ->
                applyManualChange(currentParams.copy(skinSmooth = value, isAiAutoEnhanced = false))
            }
        }
        binding.btnSkinSmoothPlus.setOnClickListener {
            stepEditorSlider(binding.seekEditSkinSmooth, +10, offset = 0, label = "ผิวเนียน") { value ->
                applyManualChange(currentParams.copy(skinSmooth = value, isAiAutoEnhanced = false))
            }
        }

        binding.seekEditBgBlur.setOnSeekBarChangeListener(editorSeekListener { progress ->
            applyManualChange(currentParams.copy(backgroundBlur = progress, isAiAutoEnhanced = false))
            announceBgBlurLevel(progress)
        })
        binding.btnBgBlurMinus.setOnClickListener {
            stepEditorSlider(binding.seekEditBgBlur, -10, offset = 0, label = "เบลอพื้นหลัง", customAnnounce = ::announceBgBlurLevel) { value ->
                applyManualChange(currentParams.copy(backgroundBlur = value, isAiAutoEnhanced = false))
            }
        }
        binding.btnBgBlurPlus.setOnClickListener {
            stepEditorSlider(binding.seekEditBgBlur, +10, offset = 0, label = "เบลอพื้นหลัง", customAnnounce = ::announceBgBlurLevel) { value ->
                applyManualChange(currentParams.copy(backgroundBlur = value, isAiAutoEnhanced = false))
            }
        }
    }

    private fun announceBgBlurLevel(progress: Int) {
        val ctx = photoContext
        if (ctx != null && !ctx.diagnostics.hasPersonMask && progress > 0) {
            audioEngine.announceAction("รูปนี้แยกพื้นหลังไม่ชัดเจน เบลอพื้นหลัง $progress เปอร์เซ็นต์", playTone = true)
        } else {
            audioEngine.announceAction("เบลอพื้นหลัง $progress เปอร์เซ็นต์", playTone = true)
        }
    }

    private fun stepEditorSlider(
        seekBar: SeekBar,
        delta: Int,
        offset: Int,
        label: String,
        customAnnounce: ((Int) -> Unit)? = null,
        onApply: (Int) -> Unit
    ) {
        if (photoContext == null) return
        val current = seekBar.progress
        val next = (current + delta).coerceIn(0, seekBar.max)
        val displayVal = next + offset
        if (next == current) {
            val edgeText = if (delta < 0) "ต่ำสุดแล้ว" else "สูงสุดแล้ว"
            audioEngine.announceAction("$label $edgeText $displayVal เปอร์เซ็นต์", playTone = true)
            return
        }
        onApply(displayVal)
        if (customAnnounce != null) {
            customAnnounce(displayVal)
        } else {
            audioEngine.announceAction("$label $displayVal เปอร์เซ็นต์", playTone = true)
        }
    }

    private fun loadAndAnalyzePhoto(uri: Uri) {
        binding.progressEditor.visibility = View.VISIBLE
        binding.tvEditorStatus.text = getString(R.string.editor_loading)
        // Subtle chime while analyzing (~0.4s) so opening speech never overlaps the AI diagnosis
        audioEngine.playActionToneOnly()

        lifecycleScope.launch {
            val loaded = editorEngine.loadAndAnalyze(uri)
            if (loaded == null) {
                binding.progressEditor.visibility = View.GONE
                binding.tvEditorStatus.text = "ไม่สามารถเปิดรูปภาพนี้ได้"
                audioEngine.announceError("ไม่สามารถเปิดรูปภาพนี้ได้")
                return@launch
            }

            photoContext = loaded
            binding.ivEditPreview.setImageBitmap(loaded.sourceBitmap)
            binding.progressEditor.visibility = View.GONE
            setControlsEnabled(true)
            syncUiWithParams()

            val report = loaded.diagnostics.buildDiagnosticThaiReport()
            val clips = loaded.diagnostics.buildDiagnosticVoiceClips()
            binding.tvEditorStatus.text = report
            audioEngine.announceClipSequence(clips, report, playTone = true)
        }
    }

    private fun runAiAutoEnhance() {
        val ctx = photoContext ?: return
        audioEngine.announceClip(VoiceClip.EDITOR_AI_START, playTone = true)
        pushUndoState()
        showingBeforeOriginal = false

        val plan = AiPhotoAdvisor.buildAutoEnhancePlan(ctx.diagnostics)
        // Preserve any user manual crop/rotation if already set
        currentParams = plan.params.copy(
            rotationSteps90 = currentParams.rotationSteps90,
            cropAspect = currentParams.cropAspect
        )
        syncUiWithParams()
        renderCurrentParams { metrics ->
            binding.tvEditorStatus.text = plan.thaiSummary + metrics.formatThaiBadge()
            audioEngine.announceClipSequence(plan.voiceClips, plan.thaiSummary, playTone = true)
        }
    }

    private fun cycleBeautyMode() {
        if (photoContext == null) return
        pushUndoState()
        showingBeforeOriginal = false
        val nextBeauty = currentParams.beautyMode.next()
        currentParams = currentParams.copy(beautyMode = nextBeauty)
        syncUiWithParams()

        // Step 1 audio cue: subtle tap while rendering (~0.3s)
        audioEngine.playActionToneOnly()
        binding.tvEditorStatus.text = if (nextBeauty == BeautyMode.OFF) {
            "กำลังปิดโหมดบิวตี้..."
        } else {
            "กำลังแต่งบิวตี้${nextBeauty.displayNameThai}ลงบนรูปนี้..."
        }

        val clip = when (nextBeauty) {
            BeautyMode.OFF -> VoiceClip.BEAUTY_OFF
            BeautyMode.AI_ADAPTIVE -> VoiceClip.BEAUTY_AI
            BeautyMode.NATURAL -> VoiceClip.BEAUTY_NATURAL
            BeautyMode.RADIANT -> VoiceClip.BEAUTY_RADIANT
            BeautyMode.GLAM -> VoiceClip.BEAUTY_GLAM
        }
        // Step 2 audio cue: chime + clear Neural confirmation ONCE the edit is actually rendered!
        renderCurrentParams { metrics ->
            binding.tvEditorStatus.text = clip.fallbackText + metrics.formatThaiBadge()
            audioEngine.announceEditAppliedClip(clip)
        }
    }

    private fun toggleAutoStraighten() {
        val ctx = photoContext ?: return
        val tilt = ctx.diagnostics.effectiveTiltResult

        if (abs(currentParams.autoStraightenDegrees) >= 0.5f) {
            pushUndoState()
            showingBeforeOriginal = false
            currentParams = currentParams.copy(autoStraightenDegrees = 0f, isAiAutoEnhanced = false)
            syncUiWithParams()
            audioEngine.playActionToneOnly()
            renderCurrentParams {
                binding.tvEditorStatus.text = VoiceClip.ED_STRAIGHTEN_REVERTED.fallbackText
                audioEngine.announceEditAppliedClip(VoiceClip.ED_STRAIGHTEN_REVERTED)
            }
            return
        }

        if (!tilt.isTilted) {
            binding.tvEditorStatus.text = VoiceClip.ED_STRAIGHTEN_ALREADY_OK.fallbackText
            audioEngine.announceClip(VoiceClip.ED_STRAIGHTEN_ALREADY_OK, playTone = true)
            return
        }

        pushUndoState()
        showingBeforeOriginal = false
        val correctionDeg = tilt.correctionDegrees
        currentParams = currentParams.copy(autoStraightenDegrees = correctionDeg)
        syncUiWithParams()
        audioEngine.playActionToneOnly()
        val mag = tilt.roundedMagnitudeDegrees
        val dir = if (tilt.isTiltedRight) "เอียงขวา" else "เอียงซ้าย"
        binding.tvEditorStatus.text = "กำลังปรับรูปให้ตั้งตรง (แก้$dir $mag°)..."
        renderCurrentParams { metrics ->
            binding.tvEditorStatus.text = "ปรับรูปให้ตั้งตรงแล้ว (แก้$dir $mag°)" + metrics.formatThaiBadge()
            audioEngine.announceEditAppliedClip(VoiceClip.ED_STRAIGHTEN_DONE)
        }
    }

    private fun cyclePreset() {
        if (photoContext == null) return
        pushUndoState()
        showingBeforeOriginal = false
        val nextPreset = currentParams.preset.next()
        currentParams = nextPreset.applyTo(currentParams).copy(isAiAutoEnhanced = false)
        syncUiWithParams()
        audioEngine.playActionToneOnly()
        val msg = "แต่งโทน${nextPreset.displayNameThai}ลงบนรูปนี้แล้ว: ${nextPreset.descriptionThai}"
        binding.tvEditorStatus.text = "กำลังปรับโทน${nextPreset.displayNameThai}..."
        val clip = when (nextPreset) {
            PhotoPreset.ORIGINAL -> VoiceClip.ED_PRESET_ORIGINAL
            PhotoPreset.NATURAL -> VoiceClip.ED_PRESET_NATURAL
            PhotoPreset.VIVID -> VoiceClip.ED_PRESET_VIVID
            PhotoPreset.WARM -> VoiceClip.ED_PRESET_WARM
            PhotoPreset.BLACK_WHITE -> VoiceClip.ED_PRESET_BW
            PhotoPreset.PORTRAIT_BOKEH -> VoiceClip.ED_PRESET_BOKEH
        }
        renderCurrentParams {
            binding.tvEditorStatus.text = msg
            audioEngine.announceEditAppliedClip(clip)
        }
    }

    private fun cycleSmartCrop() {
        if (photoContext == null) return
        pushUndoState()
        showingBeforeOriginal = false
        val nextCrop = currentParams.cropAspect.next()
        currentParams = currentParams.copy(cropAspect = nextCrop)
        syncUiWithParams()

        val clip = when (nextCrop) {
            CropAspect.SQUARE_1_1 -> VoiceClip.EDITOR_CROP_SQUARE
            CropAspect.PORTRAIT_3_4 -> VoiceClip.EDITOR_CROP_PORTRAIT
            CropAspect.ORIGINAL -> VoiceClip.EDITOR_CROP_ORIGINAL
        }
        binding.tvEditorStatus.text = clip.fallbackText
        renderCurrentParams {
            audioEngine.announceClip(clip, playTone = true)
        }
    }

    private fun rotateImage(deltaSteps: Int) {
        if (photoContext == null) return
        pushUndoState()
        showingBeforeOriginal = false
        val nextSteps = (((currentParams.rotationSteps90 + deltaSteps) % 4) + 4) % 4
        currentParams = currentParams.copy(rotationSteps90 = nextSteps)
        syncUiWithParams()
        val clip = if (deltaSteps < 0) VoiceClip.ED_ROT_LEFT else VoiceClip.ED_ROT_RIGHT
        binding.tvEditorStatus.text = clip.fallbackText
        renderCurrentParams {
            audioEngine.announceClip(clip, playTone = true)
        }
    }

    private fun toggleBeforeAfter() {
        val ctx = photoContext ?: return
        showingBeforeOriginal = !showingBeforeOriginal
        if (showingBeforeOriginal) {
            binding.ivEditPreview.setImageBitmap(ctx.sourceBitmap)
            binding.btnCompare.text = getString(R.string.btn_compare_after)
            binding.tvEditorStatus.text = "กำลังแสดงภาพต้นฉบับก่อนแต่ง"
            audioEngine.announceClip(VoiceClip.EDITOR_BEFORE, playTone = true)
        } else {
            val preview = currentRenderedBitmap ?: ctx.sourceBitmap
            binding.ivEditPreview.setImageBitmap(preview)
            binding.btnCompare.text = getString(R.string.btn_compare_before)
            val summary = currentParams.describeActiveEditsThai()
            binding.tvEditorStatus.text = "ภาพหลังแต่ง: $summary"
            audioEngine.announceAction("ภาพหลังแต่ง $summary", playTone = true)
        }
    }

    private fun undoLastEdit() {
        if (undoStack.isEmpty()) {
            audioEngine.announceAction("ไม่มีขั้นตอนก่อนหน้าให้ย้อนกลับแล้ว", playTone = true)
            return
        }
        showingBeforeOriginal = false
        currentParams = undoStack.removeLast()
        syncUiWithParams()
        binding.tvEditorStatus.text = "ย้อนกลับแล้ว: ${currentParams.describeActiveEditsThai()}"
        renderCurrentParams {
            audioEngine.announceClip(VoiceClip.EDITOR_UNDO, playTone = true)
        }
    }

    private fun resetToOriginal() {
        if (photoContext == null) return
        pushUndoState()
        showingBeforeOriginal = false
        currentParams = PhotoEditParams()
        syncUiWithParams()
        binding.tvEditorStatus.text = "คืนค่าเป็นภาพต้นฉบับแล้ว"
        renderCurrentParams {
            audioEngine.announceClip(VoiceClip.EDITOR_RESET, playTone = true)
        }
    }

    private fun applyManualChange(nextParams: PhotoEditParams) {
        if (photoContext == null) return
        pushUndoState()
        showingBeforeOriginal = false
        currentParams = nextParams
        syncUiWithParams()
        renderCurrentParams()
    }

    private fun renderCurrentParams(onFinished: ((EditVerificationMetrics) -> Unit)? = null) {
        val ctx = photoContext ?: return
        renderJob?.cancel()
        binding.progressEditor.visibility = View.VISIBLE
        renderJob = lifecycleScope.launch {
            val result = editorEngine.renderPreview(ctx, currentParams)
            val rendered = result.bitmap
            val prev = currentRenderedBitmap
            currentRenderedBitmap = rendered
            if (!showingBeforeOriginal) {
                binding.ivEditPreview.setImageBitmap(rendered)
            }
            if (prev != null && prev !== ctx.sourceBitmap && prev !== rendered) {
                prev.recycle()
            }
            binding.progressEditor.visibility = View.GONE
            onFinished?.invoke(result.verification)
        }
    }

    private fun saveEditedCopy() {
        val ctx = photoContext ?: return
        setControlsEnabled(false)
        binding.progressEditor.visibility = View.VISIBLE
        binding.tvEditorStatus.text = "กำลังบันทึกรูปภาพที่แต่งเป็นไฟล์ใหม่..."

        lifecycleScope.launch {
            val saved = editorEngine.saveEditedCopy(ctx, currentParams)
            binding.progressEditor.visibility = View.GONE
            setControlsEnabled(true)
            if (saved != null) {
                savedEditedUri = saved.first
                binding.btnShareEdited.visibility = View.VISIBLE
                binding.tvEditorStatus.text = "บันทึกเป็นไฟล์ใหม่แล้ว (${saved.second}) เก็บต้นฉบับไว้ปลอดภัย"
                audioEngine.announceClip(VoiceClip.EDITOR_SAVED, playTone = true)
            } else {
                binding.tvEditorStatus.text = "ไม่สามารถบันทึกรูปที่แต่งได้"
                audioEngine.announceErrorClip(VoiceClip.EDITOR_SAVE_ERROR)
            }
        }
    }

    private fun shareSavedEditedCopy() {
        val uri = savedEditedUri ?: photoContext?.sourceUri ?: return
        audioEngine.announceClip(VoiceClip.REVIEW_SHARE, playTone = true)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(shareIntent, getString(R.string.review_share_chooser)))
    }

    private fun triggerEditorAiDescription() {
        val targetUri = savedEditedUri ?: photoContext?.sourceUri ?: return
        val userKey = settings.userGeminiApiKey
        if (userKey.isNotEmpty()) {
            binding.btnDescribeEditedWithAi.isEnabled = false
            binding.progressEditor.visibility = View.VISIBLE
            binding.tvEditorStatus.text = "กำลังส่งรูปให้ Gemini AI อธิบาย (ใช้คีย์ฟรีของคุณ)..."
            audioEngine.announceClip(VoiceClip.AI_DESC_SENDING, playTone = true)

            lifecycleScope.launch {
                val result = AiImageDescriber.describeWithUserGeminiKey(this@PhotoEditorActivity, targetUri, userKey)
                binding.progressEditor.visibility = View.GONE
                binding.btnDescribeEditedWithAi.isEnabled = true
                if (result.success) {
                    binding.tvEditorStatus.text = result.descriptionThai
                    audioEngine.announceAction(result.descriptionThai, playTone = true)
                    showEditorAiResultDialog(targetUri, result.descriptionThai)
                } else {
                    val err = result.errorThai ?: "ไม่สามารถเชื่อมต่อ AI ได้"
                    binding.tvEditorStatus.text = err
                    audioEngine.announceError(err)
                    showEditorFreeAiChooser(targetUri)
                }
            }
        } else {
            showEditorFreeAiChooser(targetUri)
        }
    }

    private fun showEditorAiResultDialog(photoUri: Uri, descriptionText: String) {
        aiDescDialog?.dismiss()
        val dialog = AlertDialog.Builder(this)
            .setTitle("คำอธิบายรูปจาก AI")
            .setMessage(descriptionText)
            .setPositiveButton("ฟังซ้ำ") { _, _ ->
                audioEngine.announceAction(descriptionText, playTone = true)
                showEditorAiResultDialog(photoUri, descriptionText)
            }
            .setNeutralButton("ส่งถามแอป AI อื่น") { _, _ ->
                showEditorFreeAiChooser(photoUri)
            }
            .setNegativeButton("ปิด") { d, _ ->
                audioEngine.stopSpeechNow()
                d.dismiss()
            }
            .create()
        dialog.setOnKeyListener { d, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_ESCAPE) {
                audioEngine.stopSpeechNow()
                d.dismiss()
                true
            } else {
                false
            }
        }
        aiDescDialog = dialog
        dialog.show()
    }

    private fun showEditorFreeAiChooser(photoUri: Uri) {
        AiImageDescriber.copyPromptToClipboard(this)
        val installedAi = AiImageDescriber.findInstalledAiApps(this)
        val labels = mutableListOf<String>()
        val actions = mutableListOf<() -> Unit>()

        for (app in installedAi) {
            labels.add("ส่งตรงไปยัง ${app.displayName} (ฟรี)")
            actions.add {
                audioEngine.stopSpeechNow()
                try {
                    startActivity(AiImageDescriber.buildShareToAiIntent(this, photoUri, app.packageName))
                } catch (_: Throwable) {
                    startActivity(AiImageDescriber.buildShareToAiIntent(this, photoUri, null))
                }
            }
        }
        labels.add("เลือกแอป AI หรือแอปอื่นในเครื่อง...")
        actions.add {
            audioEngine.stopSpeechNow()
            startActivity(AiImageDescriber.buildShareToAiIntent(this, photoUri, null))
        }
        labels.add("ตั้งค่าคีย์ Gemini ฟรีของตัวเอง (อ่านจบในแอป)")
        actions.add {
            audioEngine.stopSpeechNow()
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        val hintSuffix = if (savedEditedUri == null && !currentParams.isUnmodified()) {
            " (แนะนำกดบันทึกเป็นไฟล์ใหม่ก่อน เพื่อให้ AI เห็นรูปที่แต่งแล้ว)"
        } else {
            ""
        }
        aiDescDialog?.dismiss()
        val dialog = AlertDialog.Builder(this)
            .setTitle("ให้ AI อธิบายรูปนี้ฟรี$hintSuffix")
            .setItems(labels.toTypedArray()) { _, which ->
                actions.getOrNull(which)?.invoke()
            }
            .setNegativeButton("ยกเลิก") { d, _ -> d.dismiss() }
            .create()
        dialog.setOnKeyListener { d, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_ESCAPE) {
                d.dismiss()
                true
            } else {
                false
            }
        }
        aiDescDialog = dialog
        dialog.show()
        audioEngine.announceClip(VoiceClip.AI_DESC_SHARE_READY, playTone = true)
    }

    private fun pushUndoState() {
        if (undoStack.size >= 15) {
            undoStack.removeFirst()
        }
        undoStack.addLast(currentParams)
    }

    private fun syncUiWithParams() {
        suppressSliderCallbacks = true
        binding.btnBeautyMode.text = when (currentParams.beautyMode) {
            BeautyMode.OFF -> getString(R.string.btn_beauty_off)
            BeautyMode.AI_ADAPTIVE -> getString(R.string.btn_beauty_ai)
            BeautyMode.NATURAL -> getString(R.string.btn_beauty_natural)
            BeautyMode.RADIANT -> getString(R.string.btn_beauty_radiant)
            BeautyMode.GLAM -> getString(R.string.btn_beauty_glam)
        }
        binding.btnBeautyMode.setBackgroundResource(
            if (currentParams.beautyMode == BeautyMode.OFF) R.drawable.bg_showcase_off else R.drawable.bg_showcase_on
        )
        binding.btnBeautyMode.contentDescription = if (currentParams.beautyMode == BeautyMode.OFF) {
            "โหมดบิวตี้ ปิดอยู่ แตะปุ่มนี้เพื่อแต่งบิวตี้เอไอลงบนรูปทันที ระบบจะแต่งให้เลยไม่ต้องกดยืนยันซ้ำ"
        } else {
            "ตอนนี้แต่งบิวตี้แบบ ${currentParams.beautyMode.displayNameThai} ลงบนรูปนี้แล้ว ${currentParams.beautyMode.descriptionThai} หากพอใจแล้วกดปุ่มบันทึกเป็นไฟล์ใหม่ได้เลย หรือแตะปุ่มนี้เพื่อเปลี่ยนระดับ"
        }

        val tilt = photoContext?.diagnostics?.effectiveTiltResult
        val appliedDeg = abs(currentParams.autoStraightenDegrees).roundToInt()
        when {
            abs(currentParams.autoStraightenDegrees) >= 0.5f -> {
                binding.btnAutoStraighten.text = "ปรับรูปตรงแล้ว (แก้เอียง ${appliedDeg}°) — แตะเพื่อคืนค่า"
                binding.btnAutoStraighten.setBackgroundResource(R.drawable.bg_showcase_on)
                binding.btnAutoStraighten.contentDescription =
                    "ตอนนี้ปรับรูปให้ตั้งตรงเรียบร้อยแล้ว โดยแก้ความเอียงประมาณ $appliedDeg องศา หากพอใจแล้วกดบันทึกเป็นไฟล์ใหม่ได้เลย หรือแตะปุ่มนี้เพื่อคืนองศาเดิม"
            }
            tilt != null && tilt.isTilted -> {
                val dir = if (tilt.isTiltedRight) "เอียงขวา" else "เอียงซ้าย"
                val mag = tilt.roundedMagnitudeDegrees
                binding.btnAutoStraighten.text = "ปรับรูปให้ตรง ($dir $mag°)"
                binding.btnAutoStraighten.setBackgroundResource(R.drawable.bg_active_button)
                binding.btnAutoStraighten.contentDescription =
                    "ปรับรูปให้ตรงอัตโนมัติ ตรวจพบว่ารูปนี้${dir}ประมาณ $mag องศา แตะปุ่มนี้เพื่อหมุนปรับรูปให้ตั้งตรงไร้ขอบดำทันที"
            }
            else -> {
                binding.btnAutoStraighten.text = "รูปตั้งตรงแล้ว (0°)"
                binding.btnAutoStraighten.setBackgroundResource(R.drawable.bg_showcase_off)
                binding.btnAutoStraighten.contentDescription =
                    "รูปนี้ตั้งตรงดีอยู่แล้ว ไม่จำเป็นต้องปรับองศา"
            }
        }
        binding.btnCyclePreset.text = "โทน: ${currentParams.preset.displayNameThai}"
        binding.btnCyclePreset.contentDescription = if (currentParams.preset == com.faceguidecamera.app.editor.PhotoPreset.ORIGINAL) {
            "โทนรูป ต้นฉบับ แตะเพื่อใส่โทนสีลงบนรูปทันที"
        } else {
            "ตอนนี้ใส่โทน ${currentParams.preset.displayNameThai} ลงบนรูปนี้แล้ว แตะเพื่อเปลี่ยนโทนอื่น"
        }
        binding.btnSaveCopy.text = if (currentParams.isUnmodified()) {
            getString(R.string.btn_save_copy)
        } else {
            "บันทึกเป็นไฟล์ใหม่ (รวมผลแต่งรูปนี้)"
        }
        binding.btnSaveCopy.contentDescription = if (currentParams.isUnmodified()) {
            "บันทึกเป็นไฟล์ใหม่ ตอนนี้ยังเป็นรูปต้นฉบับ"
        } else {
            "บันทึกเป็นไฟล์ใหม่ โดยไม่ทับรูปต้นฉบับ รวมการแต่งปัจจุบันคือ ${currentParams.describeActiveEditsThai()}"
        }
        binding.btnSmartCrop.text = "ครอป: ${currentParams.cropAspect.displayNameThai}"
        binding.btnCompare.text = getString(
            if (showingBeforeOriginal) R.string.btn_compare_after else R.string.btn_compare_before
        )
        binding.btnUndo.isEnabled = undoStack.isNotEmpty()

        binding.seekEditBrightness.progress = (currentParams.brightness + 50).coerceIn(0, 100)
        binding.seekEditSharpness.progress = currentParams.sharpness.coerceIn(0, 100)
        binding.seekEditSaturation.progress = (currentParams.saturation + 100).coerceIn(0, 200)
        binding.seekEditSkinSmooth.progress = currentParams.skinSmooth.coerceIn(0, 100)
        binding.seekEditBgBlur.progress = currentParams.backgroundBlur.coerceIn(0, 100)

        refreshSliderLabels()
        suppressSliderCallbacks = false
    }

    private fun refreshSliderLabels() {
        val bVal = binding.seekEditBrightness.progress - 50
        val shVal = binding.seekEditSharpness.progress
        val satVal = binding.seekEditSaturation.progress - 100
        val smVal = binding.seekEditSkinSmooth.progress
        val blVal = binding.seekEditBgBlur.progress

        val bText = if (bVal > 0) "+$bVal" else "$bVal"
        val satText = if (satVal > 0) "+$satVal" else "$satVal"

        binding.tvEditBrightness.text = "${getString(R.string.label_edit_brightness)}: $bText%"
        binding.tvEditSharpness.text = "${getString(R.string.label_edit_sharpness)}: $shVal%"
        binding.tvEditSaturation.text = "${getString(R.string.label_edit_saturation)}: $satText%"
        binding.tvEditSkinSmooth.text = "${getString(R.string.label_edit_skin_smooth)}: $smVal%"
        binding.tvEditBgBlur.text = "${getString(R.string.label_edit_bg_blur)}: $blVal%"

        binding.seekEditBrightness.contentDescription = binding.tvEditBrightness.text
        binding.seekEditSharpness.contentDescription = binding.tvEditSharpness.text
        binding.seekEditSaturation.contentDescription = binding.tvEditSaturation.text
        binding.seekEditSkinSmooth.contentDescription = binding.tvEditSkinSmooth.text
        binding.seekEditBgBlur.contentDescription = binding.tvEditBgBlur.text

        binding.btnBrightnessMinus.contentDescription = "ลดความสว่าง ปัจจุบัน $bText เปอร์เซ็นต์"
        binding.btnBrightnessPlus.contentDescription = "เพิ่มความสว่าง ปัจจุบัน $bText เปอร์เซ็นต์"
        binding.btnSharpnessMinus.contentDescription = "ลดความคมชัด ปัจจุบัน $shVal เปอร์เซ็นต์"
        binding.btnSharpnessPlus.contentDescription = "เพิ่มความคมชัด ปัจจุบัน $shVal เปอร์เซ็นต์"
        binding.btnSaturationMinus.contentDescription = "ลดสีสัน ปัจจุบัน $satText เปอร์เซ็นต์"
        binding.btnSaturationPlus.contentDescription = "เพิ่มสีสัน ปัจจุบัน $satText เปอร์เซ็นต์"
        binding.btnSkinSmoothMinus.contentDescription = "ลดผิวเนียน ปัจจุบัน $smVal เปอร์เซ็นต์"
        binding.btnSkinSmoothPlus.contentDescription = "เพิ่มผิวเนียน ปัจจุบัน $smVal เปอร์เซ็นต์"
        binding.btnBgBlurMinus.contentDescription = "ลดเบลอพื้นหลัง ปัจจุบัน $blVal เปอร์เซ็นต์"
        binding.btnBgBlurPlus.contentDescription = "เพิ่มเบลอพื้นหลัง ปัจจุบัน $blVal เปอร์เซ็นต์"
    }

    private fun setControlsEnabled(enabled: Boolean) {
        binding.btnAiAutoEnhance.isEnabled = enabled
        binding.btnBeautyMode.isEnabled = enabled
        binding.btnAutoStraighten.isEnabled = enabled
        binding.btnCyclePreset.isEnabled = enabled
        binding.btnSmartCrop.isEnabled = enabled
        binding.btnRotateLeft.isEnabled = enabled
        binding.btnRotateRight.isEnabled = enabled
        binding.btnCompare.isEnabled = enabled
        binding.btnUndo.isEnabled = enabled && undoStack.isNotEmpty()
        binding.btnResetEdit.isEnabled = enabled
        binding.btnSaveCopy.isEnabled = enabled
        binding.btnDescribeEditedWithAi.isEnabled = enabled
        binding.seekEditBrightness.isEnabled = enabled
        binding.btnBrightnessMinus.isEnabled = enabled
        binding.btnBrightnessPlus.isEnabled = enabled
        binding.seekEditSharpness.isEnabled = enabled
        binding.btnSharpnessMinus.isEnabled = enabled
        binding.btnSharpnessPlus.isEnabled = enabled
        binding.seekEditSaturation.isEnabled = enabled
        binding.btnSaturationMinus.isEnabled = enabled
        binding.btnSaturationPlus.isEnabled = enabled
        binding.seekEditSkinSmooth.isEnabled = enabled
        binding.btnSkinSmoothMinus.isEnabled = enabled
        binding.btnSkinSmoothPlus.isEnabled = enabled
        binding.seekEditBgBlur.isEnabled = enabled
        binding.btnBgBlurMinus.isEnabled = enabled
        binding.btnBgBlurPlus.isEnabled = enabled
    }

    private fun recycleRenderedBitmap() {
        val bmp = currentRenderedBitmap
        currentRenderedBitmap = null
        if (bmp != null && bmp !== photoContext?.sourceBitmap) {
            bmp.recycle()
        }
    }

    private fun editorSeekListener(onCommit: (progress: Int) -> Unit): SeekBar.OnSeekBarChangeListener {
        return object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                refreshSliderLabels()
                if (!suppressSliderCallbacks && fromUser && seekBar != null && !seekBar.isPressed) {
                    onCommit(progress)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                if (!suppressSliderCallbacks && seekBar != null) {
                    onCommit(seekBar.progress)
                }
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_A -> {
                runAiAutoEnhance()
                return true
            }
            KeyEvent.KEYCODE_Y -> {
                cycleBeautyMode()
                return true
            }
            KeyEvent.KEYCODE_L -> {
                toggleAutoStraighten()
                return true
            }
            KeyEvent.KEYCODE_T -> {
                cyclePreset()
                return true
            }
            KeyEvent.KEYCODE_C -> {
                cycleSmartCrop()
                return true
            }
            KeyEvent.KEYCODE_Q -> {
                rotateImage(-1)
                return true
            }
            KeyEvent.KEYCODE_W -> {
                rotateImage(1)
                return true
            }
            KeyEvent.KEYCODE_B -> {
                toggleBeforeAfter()
                return true
            }
            KeyEvent.KEYCODE_R -> {
                val summary = currentParams.describeActiveEditsThai()
                audioEngine.announceAction(summary, playTone = true)
                return true
            }
            KeyEvent.KEYCODE_U -> {
                undoLastEdit()
                return true
            }
            KeyEvent.KEYCODE_0 -> {
                resetToOriginal()
                return true
            }
            KeyEvent.KEYCODE_S -> {
                saveEditedCopy()
                return true
            }
            KeyEvent.KEYCODE_I -> {
                triggerEditorAiDescription()
                return true
            }
            KeyEvent.KEYCODE_X -> {
                if (savedEditedUri != null) {
                    shareSavedEditedCopy()
                    return true
                }
            }
            KeyEvent.KEYCODE_ESCAPE -> {
                finish()
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    companion object {
        const val EXTRA_PHOTO_URI = "extra_photo_uri"
        const val EXTRA_FROM_GALLERY = "extra_from_gallery"
    }
}
