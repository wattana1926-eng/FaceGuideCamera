package com.faceguidecamera.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.RectF
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import com.faceguidecamera.app.audio.GuidanceAudioEngine
import com.faceguidecamera.app.audio.VoiceClip
import com.faceguidecamera.app.camera.CameraTiltMonitor
import com.faceguidecamera.app.camera.FaceGuideCameraController
import com.faceguidecamera.app.camera.FrameAnalysis
import com.faceguidecamera.app.databinding.ActivityMainBinding
import com.faceguidecamera.app.guidance.CameraAngleQuality
import com.faceguidecamera.app.guidance.FaceAlignmentEvaluator
import com.faceguidecamera.app.guidance.FaceGuidanceResult
import com.faceguidecamera.app.guidance.LandscapeEvaluator
import com.faceguidecamera.app.guidance.ObjectFoodEvaluator
import com.faceguidecamera.app.guidance.SceneCategory
import com.faceguidecamera.app.guidance.ThaiSceneClassifier
import com.faceguidecamera.app.review.PhotoQualityReport
import com.faceguidecamera.app.review.PhotoQualityStore
import com.faceguidecamera.app.settings.AppSettings
import com.faceguidecamera.app.settings.BlinkGuardMode
import com.faceguidecamera.app.settings.CaptureMode
import com.faceguidecamera.app.settings.FlashModeOption
import com.faceguidecamera.app.settings.FoodAnglePreset
import com.faceguidecamera.app.settings.FramingPreset
import com.faceguidecamera.app.settings.ShootingSubjectMode
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var settings: AppSettings
    private lateinit var audioEngine: GuidanceAudioEngine
    private lateinit var cameraController: FaceGuideCameraController
    private lateinit var tiltMonitor: CameraTiltMonitor
    private lateinit var qualityStore: PhotoQualityStore
    private val alignmentEvaluator = FaceAlignmentEvaluator()
    private val objectFoodEvaluator = ObjectFoodEvaluator()
    private val landscapeEvaluator = LandscapeEvaluator()

    private var isGuidancePaused = false
    private var isCapturing = false
    private var hasCameraStarted = false
    private var hasPlayedWelcome = false

    private var latestFrameAnalysis: FrameAnalysis? = null
    private var latestGuidanceResult: FaceGuidanceResult? = null

    private val pickGalleryPhotoLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            openEditorWithGalleryUri(uri)
        }
    }

    private val fallbackGalleryPhotoLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            openEditorWithGalleryUri(uri)
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val cameraGranted = permissions[Manifest.permission.CAMERA] == true || hasCameraPermission()
        if (cameraGranted) {
            binding.permissionContainer.visibility = View.GONE
            startCameraSession(announceSwitch = false)
        } else {
            showPermissionRequiredUi()
            audioEngine.announceErrorClip(VoiceClip.PERMISSION_DENIED)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = ""
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setAccessibilityPaneTitle(window.decorView, "")

        settings = AppSettings(this)
        audioEngine = GuidanceAudioEngine(this, settings)
        tiltMonitor = CameraTiltMonitor(this)
        qualityStore = PhotoQualityStore(this)
        cameraController = FaceGuideCameraController(
            context = this,
            onFrameAnalyzed = { analysis -> runOnUiThread { handleFrameAnalysis(analysis) } },
            onCameraError = { err -> runOnUiThread { handleCameraError(err) } }
        )

        setupControls()
        refreshControlLabels()
        ensurePermissionsAndStart()
    }

    override fun onResume() {
        super.onResume()
        tiltMonitor.start()
        audioEngine.applySettings()
        cameraController.applyFlashMode(settings.flashMode)
        cameraController.applyFramingZoom(settings.framingPreset)
        refreshControlLabels()
        if (hasCameraPermission() && !hasCameraStarted) {
            startCameraSession(announceSwitch = false)
        }
    }

    override fun onPause() {
        tiltMonitor.stop()
        audioEngine.stopSpeechNow()
        super.onPause()
    }

    override fun dispatchPopulateAccessibilityEvent(event: AccessibilityEvent?): Boolean {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            return true
        }
        return super.dispatchPopulateAccessibilityEvent(event)
    }

    override fun onDestroy() {
        cameraController.release()
        audioEngine.release()
        super.onDestroy()
    }

    private fun setupControls() {
        // TalkBack courtesy auto-pause: whenever user explores/swipes buttons,
        // silence automatic guidance immediately so voices never clash.
        binding.controlsContainer.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onRequestSendAccessibilityEvent(
                host: ViewGroup,
                child: View,
                event: AccessibilityEvent
            ): Boolean {
                when (event.eventType) {
                    AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED,
                    AccessibilityEvent.TYPE_VIEW_HOVER_ENTER,
                    AccessibilityEvent.TYPE_VIEW_FOCUSED -> {
                        audioEngine.suppressGuidanceForTalkBack(4500L)
                    }
                }
                return super.onRequestSendAccessibilityEvent(host, child, event)
            }
        }

        binding.previewView.setOnClickListener {
            audioEngine.resumeGuidanceImmediately()
            audioEngine.repeatLastGuidance()
        }

        binding.btnGrantCamera.setOnClickListener { requestCameraPermissions() }

        // 4-Mode Shooting Subject Selector (Portrait | Food | Object | Landscape)
        binding.btnSubjectPortrait.setOnClickListener { selectSubjectMode(ShootingSubjectMode.PORTRAIT) }
        binding.btnSubjectFood.setOnClickListener { selectSubjectMode(ShootingSubjectMode.FOOD) }
        binding.btnSubjectObject.setOnClickListener { selectSubjectMode(ShootingSubjectMode.OBJECT) }
        binding.btnSubjectLandscape.setOnClickListener { selectSubjectMode(ShootingSubjectMode.LANDSCAPE) }
        binding.btnFoodAnglePreset.setOnClickListener { toggleFoodAnglePreset() }

        // Flagship AI Smart Showcase Toggles
        binding.btnEyeLevel.setOnClickListener { toggleEyeLevelGuard() }
        binding.btnBlinkGuard.setOnClickListener { cycleBlinkGuardMode() }
        binding.btnSmileShutter.setOnClickListener { toggleSmileShutter() }

        // Core Camera Controls
        binding.btnToggleMode.setOnClickListener { toggleCaptureMode() }
        binding.btnSwitchCamera.setOnClickListener { switchCameraLens() }
        binding.btnFlash.setOnClickListener { cycleFlashMode() }
        binding.btnReviewPhotos.setOnClickListener { openPhotoReview() }
        binding.btnCapture.setOnClickListener { triggerPhotoCapture(isAuto = false) }
        binding.btnSettings.setOnClickListener { openSettings() }

        // Quick Voice Guidance & Gallery Editor Controls
        binding.btnRepeat.setOnClickListener { audioEngine.repeatLastGuidance() }
        binding.btnPauseGuidance.setOnClickListener { toggleGuidancePause() }
        binding.btnPickGallery.setOnClickListener { openGalleryPickerForEditor() }
    }

    private fun ensurePermissionsAndStart() {
        if (hasCameraPermission()) {
            binding.permissionContainer.visibility = View.GONE
            startCameraSession(announceSwitch = false)
        } else {
            showPermissionRequiredUi()
            requestCameraPermissions()
        }
    }

    private fun hasCameraPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestCameraPermissions() {
        val needed = mutableListOf(Manifest.permission.CAMERA)
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
            needed.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        permissionLauncher.launch(needed.toTypedArray())
    }

    private fun showPermissionRequiredUi() {
        binding.permissionContainer.visibility = View.VISIBLE
        updateStatusBanner(
            text = getString(R.string.status_permission_required),
            bgColorRes = R.color.status_adjust_bg,
            textColorRes = R.color.status_adjust_text
        )
        binding.btnGrantCamera.requestFocus()
    }

    private fun startCameraSession(announceSwitch: Boolean) {
        alignmentEvaluator.reset()
        objectFoodEvaluator.reset()
        landscapeEvaluator.reset()
        audioEngine.resetGuidanceThrottle()
        val isFront = settings.isFrontCamera
        cameraController.startCamera(
            lifecycleOwner = this,
            previewView = binding.previewView,
            isFrontCamera = isFront,
            flashMode = settings.flashMode,
            framingPreset = settings.framingPreset,
            subjectMode = settings.shootingSubjectMode,
            onStarted = {
                hasCameraStarted = true
                if (!hasPlayedWelcome) {
                    hasPlayedWelcome = true
                    updateStatusBanner(
                        text = getString(R.string.status_welcome),
                        bgColorRes = R.color.status_idle_bg,
                        textColorRes = R.color.status_idle_text
                    )
                    audioEngine.announceWelcome()
                } else if (announceSwitch) {
                    val clip = if (isFront) VoiceClip.CAMERA_FRONT else VoiceClip.CAMERA_BACK
                    updateStatusBanner(
                        text = clip.fallbackText,
                        bgColorRes = R.color.status_idle_bg,
                        textColorRes = R.color.status_idle_text
                    )
                    audioEngine.announceClip(clip, playTone = true)
                }
            }
        )
    }

    private fun handleFrameAnalysis(analysis: FrameAnalysis) {
        latestFrameAnalysis = analysis
        if (isGuidancePaused || isCapturing) {
            return
        }

        val now = SystemClock.elapsedRealtime()
        val result = when (settings.shootingSubjectMode) {
            ShootingSubjectMode.PORTRAIT -> {
                val lensPitchUpDeg = tiltMonitor.getCameraLensPitchUpDegrees(settings.isFrontCamera)
                val phoneRollLeftDeg = tiltMonitor.getPhoneRollLeftDegrees()
                alignmentEvaluator.evaluate(
                    faces = analysis.faces,
                    isFrontCamera = settings.isFrontCamera,
                    captureMode = settings.captureMode,
                    autoCaptureHoldMs = settings.autoCaptureHoldMs,
                    nowMs = now,
                    blinkGuardMode = settings.blinkGuardMode,
                    smileShutterEnabled = settings.smileShutterEnabled,
                    averageLuma = analysis.averageLuma,
                    cameraLensPitchUpDeg = lensPitchUpDeg,
                    phoneRollLeftDeg = phoneRollLeftDeg,
                    eyeLevelGuardEnabled = settings.eyeLevelGuardEnabled,
                    framingPreset = settings.framingPreset
                )
            }

            ShootingSubjectMode.FOOD, ShootingSubjectMode.OBJECT -> {
                val scene = ThaiSceneClassifier.classify(analysis.sceneLabels)
                objectFoodEvaluator.evaluate(
                    objects = analysis.objects,
                    foodAnglePreset = settings.foodAnglePreset,
                    backCameraDownwardDeg = tiltMonitor.getBackCameraDownwardAngleDegrees(),
                    phoneRollLeftDeg = tiltMonitor.getPhoneRollLeftDegrees(),
                    captureMode = settings.captureMode,
                    autoCaptureHoldMs = settings.autoCaptureHoldMs,
                    nowMs = now,
                    averageLuma = analysis.averageLuma,
                    sharpnessScore = analysis.sharpnessScore,
                    sceneCategory = scene,
                    enforceFoodAngle = settings.shootingSubjectMode == ShootingSubjectMode.FOOD
                )
            }

            ShootingSubjectMode.LANDSCAPE -> {
                landscapeEvaluator.evaluate(
                    sceneLabels = analysis.sceneLabels,
                    lensPitchUpDeg = tiltMonitor.getLandscapeLensPitchUpDegrees(),
                    horizonRollDeg = tiltMonitor.getLandscapeHorizonRollDegrees(),
                    isDeviceLandscape = tiltMonitor.isDeviceHeldLandscape(),
                    captureMode = settings.captureMode,
                    autoCaptureHoldMs = settings.autoCaptureHoldMs,
                    nowMs = now,
                    averageLuma = analysis.averageLuma,
                    sharpnessScore = analysis.sharpnessScore,
                    motionDelta = analysis.motionDelta
                )
            }
        }
        latestGuidanceResult = result

        renderGuidanceUi(result)
        audioEngine.processGuidance(result)

        if (result.shouldTriggerAutoCapture && settings.captureMode == CaptureMode.AUTO) {
            triggerPhotoCapture(isAuto = true)
        }
    }

    private fun renderGuidanceUi(result: FaceGuidanceResult) {
        val rects = result.userSpaceBoxes.map {
            RectF(it.left, it.top, it.right, it.bottom)
        }
        val guideY = if (settings.framingPreset == FramingPreset.CLOSE_UP) 0.42f else 0.37f
        binding.faceOverlayView.updateOverlay(
            faceBoxes = rects,
            aligned = result.isAligned,
            progress = result.holdProgress,
            countdown = result.countdownNumber,
            guideCenterY = guideY,
            mode = settings.shootingSubjectMode,
            horizonRollDegrees = result.horizonRollDegrees
        )

        val (bgRes, textRes) = when {
            result.isAligned -> R.color.status_aligned_bg to R.color.status_aligned_text
            rects.isEmpty() -> R.color.status_idle_bg to R.color.status_idle_text
            else -> R.color.status_adjust_bg to R.color.status_adjust_text
        }
        updateStatusBanner(result.thaiPrompt, bgRes, textRes)
        refreshSubStatus(result.holdProgress, result.faceCount)
    }

    private fun triggerPhotoCapture(isAuto: Boolean) {
        if (isCapturing || !hasCameraPermission()) return
        isCapturing = true
        binding.btnCapture.isEnabled = false

        val capturingText = if (isAuto) "ตรงแล้ว กำลังถ่ายภาพอัตโนมัติ" else getString(R.string.status_capturing)
        updateStatusBanner(
            text = capturingText,
            bgColorRes = R.color.status_captured_bg,
            textColorRes = R.color.status_captured_text
        )

        val snapFrame = latestFrameAnalysis
        val snapGuidance = latestGuidanceResult

        val useFrontScreenFlash = settings.isFrontCamera && (
            settings.flashMode == FlashModeOption.ON ||
                (settings.flashMode == FlashModeOption.AUTO && (snapGuidance?.isLowLight == true))
            )

        if (useFrontScreenFlash) {
            binding.frontFlashOverlay.visibility = View.VISIBLE
            binding.frontFlashOverlay.postDelayed({
                performCameraCapture(snapFrame, snapGuidance, clearFrontFlash = true)
            }, 140L)
        } else {
            performCameraCapture(snapFrame, snapGuidance, clearFrontFlash = false)
        }
    }

    private fun performCameraCapture(
        snapFrame: FrameAnalysis?,
        snapGuidance: FaceGuidanceResult?,
        clearFrontFlash: Boolean
    ) {
        val rollForAutoLevel = when (settings.shootingSubjectMode) {
            ShootingSubjectMode.PORTRAIT -> {
                if (settings.eyeLevelGuardEnabled) tiltMonitor.getPhoneRollLeftDegrees() else 0f
            }
            ShootingSubjectMode.FOOD -> {
                if (settings.foodAnglePreset == FoodAnglePreset.ANGLE_45) tiltMonitor.getPhoneRollLeftDegrees() else 0f
            }
            ShootingSubjectMode.OBJECT -> {
                if (tiltMonitor.getBackCameraDownwardAngleDegrees() < 70f) tiltMonitor.getPhoneRollLeftDegrees() else 0f
            }
            ShootingSubjectMode.LANDSCAPE -> {
                tiltMonitor.getLandscapeHorizonRollDegrees()
            }
        }
        cameraController.takePhoto(
            autoLevelRollDegrees = rollForAutoLevel,
            onSuccess = { fileName ->
                if (clearFrontFlash) {
                    binding.frontFlashOverlay.visibility = View.GONE
                }
                isCapturing = false
                binding.btnCapture.isEnabled = true
                val doneNow = SystemClock.elapsedRealtime()
                alignmentEvaluator.notifyPhotoCaptured(doneNow)
                objectFoodEvaluator.notifyPhotoCaptured(doneNow)
                landscapeEvaluator.notifyPhotoCaptured(doneNow)

                val report = PhotoQualityReport(
                    fileName = fileName,
                    faceCount = snapGuidance?.faceCount ?: snapFrame?.faces?.size ?: 0,
                    isAligned = snapGuidance?.isAligned ?: false,
                    averageLuma = snapFrame?.averageLuma ?: 120f,
                    sharpnessScore = snapFrame?.sharpnessScore ?: 18f,
                    isSmiling = snapGuidance?.isSmiling ?: false,
                    eyesChecked = snapGuidance?.eyesOpenChecked ?: false,
                    eyesOpen = snapGuidance?.eyesOpen ?: true,
                    angleQuality = snapGuidance?.cameraAngleQuality ?: CameraAngleQuality.EYE_LEVEL,
                    subjectMode = settings.shootingSubjectMode,
                    sceneCategory = snapGuidance?.sceneCategory ?: SceneCategory.UNKNOWN
                )
                qualityStore.save(report)

                val doneText = "ถ่ายภาพสำเร็จ บันทึกแล้ว ($fileName)"
                updateStatusBanner(
                    text = doneText,
                    bgColorRes = R.color.status_captured_bg,
                    textColorRes = R.color.status_captured_text
                )
                audioEngine.announceCaptureSuccess()
            },
            onError = { errorMsg ->
                if (clearFrontFlash) {
                    binding.frontFlashOverlay.visibility = View.GONE
                }
                isCapturing = false
                binding.btnCapture.isEnabled = true
                updateStatusBanner(
                    text = errorMsg,
                    bgColorRes = R.color.status_adjust_bg,
                    textColorRes = R.color.status_adjust_text
                )
                audioEngine.announceErrorClip(VoiceClip.CAPTURE_ERROR)
            }
        )
    }

    private fun selectSubjectMode(mode: ShootingSubjectMode) {
        val changed = settings.shootingSubjectMode != mode
        settings.shootingSubjectMode = mode
        alignmentEvaluator.reset()
        objectFoodEvaluator.reset()
        landscapeEvaluator.reset()
        audioEngine.resetGuidanceThrottle()

        // Food/Objects & Landscape naturally use the rear camera; returning to Portrait restores front camera automatically!
        val shouldSwitchToBack = mode != ShootingSubjectMode.PORTRAIT && settings.isFrontCamera
        val shouldSwitchToFront = mode == ShootingSubjectMode.PORTRAIT && changed && !settings.isFrontCamera
        val cameraChanged = shouldSwitchToBack || shouldSwitchToFront
        if (shouldSwitchToBack) {
            settings.isFrontCamera = false
        } else if (shouldSwitchToFront) {
            settings.isFrontCamera = true
        }
        if (cameraChanged) {
            refreshControlLabels()
            if (hasCameraPermission()) {
                startCameraSession(announceSwitch = false)
            }
        } else {
            cameraController.setSubjectMode(mode)
            refreshControlLabels()
        }

        val clip = when (mode) {
            ShootingSubjectMode.PORTRAIT -> VoiceClip.SUBJECT_PORTRAIT
            ShootingSubjectMode.FOOD -> VoiceClip.SUBJECT_FOOD
            ShootingSubjectMode.OBJECT -> VoiceClip.SUBJECT_OBJECT
            ShootingSubjectMode.LANDSCAPE -> VoiceClip.SUBJECT_LANDSCAPE
        }
        if (changed || cameraChanged) {
            updateStatusBanner(
                text = clip.fallbackText,
                bgColorRes = R.color.status_idle_bg,
                textColorRes = R.color.status_idle_text
            )
        }
        audioEngine.announceClip(clip, playTone = true)
    }

    private fun toggleFoodAnglePreset() {
        val next = settings.foodAnglePreset.next()
        settings.foodAnglePreset = next
        objectFoodEvaluator.reset()
        audioEngine.resetGuidanceThrottle()
        refreshControlLabels()
        val clip = if (next == FoodAnglePreset.ANGLE_45) VoiceClip.FOOD_ANGLE_45 else VoiceClip.FOOD_ANGLE_90
        audioEngine.announceClip(clip, playTone = true)
    }

    private fun toggleEyeLevelGuard() {
        val next = !settings.eyeLevelGuardEnabled
        settings.eyeLevelGuardEnabled = next
        alignmentEvaluator.reset()
        audioEngine.resetGuidanceThrottle()
        refreshControlLabels()
        audioEngine.announceClip(
            if (next) VoiceClip.EYE_LEVEL_ON else VoiceClip.EYE_LEVEL_OFF,
            playTone = true
        )
    }

    private fun cycleBlinkGuardMode() {
        val next = settings.blinkGuardMode.next()
        settings.blinkGuardMode = next
        alignmentEvaluator.reset()
        audioEngine.resetGuidanceThrottle()
        refreshControlLabels()
        val clip = when (next) {
            BlinkGuardMode.OFF -> VoiceClip.BLINK_OFF
            BlinkGuardMode.BACK_CAMERA_ONLY -> VoiceClip.BLINK_BACK
            BlinkGuardMode.ALWAYS -> VoiceClip.BLINK_ALL
        }
        audioEngine.announceClip(clip, playTone = true)
    }

    private fun toggleSmileShutter() {
        val next = !settings.smileShutterEnabled
        settings.smileShutterEnabled = next
        alignmentEvaluator.reset()
        audioEngine.resetGuidanceThrottle()
        refreshControlLabels()
        audioEngine.announceClip(
            if (next) VoiceClip.SMILE_ON else VoiceClip.SMILE_OFF,
            playTone = true
        )
    }

    private fun toggleCaptureMode() {
        val nextMode = if (settings.captureMode == CaptureMode.AUTO) {
            CaptureMode.MANUAL
        } else {
            CaptureMode.AUTO
        }
        settings.captureMode = nextMode
        alignmentEvaluator.reset()
        audioEngine.resetGuidanceThrottle()
        refreshControlLabels()

        val clip = if (nextMode == CaptureMode.AUTO) VoiceClip.MODE_AUTO else VoiceClip.MODE_MANUAL
        audioEngine.announceClip(clip, playTone = true)
    }

    private fun switchCameraLens() {
        settings.isFrontCamera = !settings.isFrontCamera
        refreshControlLabels()
        if (hasCameraPermission()) {
            startCameraSession(announceSwitch = true)
        } else {
            val clip = if (settings.isFrontCamera) VoiceClip.CAMERA_FRONT else VoiceClip.CAMERA_BACK
            audioEngine.announceClip(clip, playTone = true)
        }
    }

    private fun cycleFlashMode() {
        val nextFlash = settings.flashMode.next()
        settings.flashMode = nextFlash
        cameraController.applyFlashMode(nextFlash)
        refreshControlLabels()
        val clip = when (nextFlash) {
            FlashModeOption.AUTO -> VoiceClip.FLASH_AUTO
            FlashModeOption.ON -> VoiceClip.FLASH_ON
            FlashModeOption.OFF -> VoiceClip.FLASH_OFF
        }
        audioEngine.announceClip(clip, playTone = true)
    }

    private fun cycleVoiceProfile() {
        val nextVoice = settings.voiceProfile.next()
        settings.voiceProfile = nextVoice
        refreshControlLabels()
        audioEngine.announceVoiceSelected(nextVoice)
    }

    private fun toggleGuidancePause() {
        isGuidancePaused = !isGuidancePaused
        alignmentEvaluator.reset()
        audioEngine.resetGuidanceThrottle()
        refreshControlLabels()
        if (isGuidancePaused) {
            binding.faceOverlayView.updateOverlay(emptyList(), false, 0f, null)
            updateStatusBanner(
                text = getString(R.string.status_paused),
                bgColorRes = R.color.status_idle_bg,
                textColorRes = R.color.status_idle_text
            )
            audioEngine.announceClip(VoiceClip.GUIDANCE_PAUSED, playTone = true)
        } else {
            audioEngine.announceClip(VoiceClip.GUIDANCE_RESUMED, playTone = true)
        }
    }

    private fun openPhotoReview() {
        audioEngine.stopSpeechNow()
        startActivity(Intent(this, PhotoReviewActivity::class.java))
    }

    private fun openGalleryPickerForEditor() {
        audioEngine.announceClip(VoiceClip.GALLERY_PICK_OPEN, playTone = true)
        try {
            pickGalleryPhotoLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        } catch (_: Throwable) {
            fallbackGalleryPhotoLauncher.launch("image/*")
        }
    }

    private fun openEditorWithGalleryUri(uri: android.net.Uri) {
        audioEngine.stopSpeechNow()
        val intent = Intent(this, PhotoEditorActivity::class.java).apply {
            data = uri
            putExtra(PhotoEditorActivity.EXTRA_PHOTO_URI, uri.toString())
            putExtra(PhotoEditorActivity.EXTRA_FROM_GALLERY, true)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(intent)
    }

    private fun openSettings() {
        audioEngine.stopSpeechNow()
        startActivity(Intent(this, SettingsActivity::class.java))
    }

    private fun adjustVolumeShortcut(
        label: String,
        currentValue: Float,
        delta: Float,
        setter: (Float) -> Unit
    ) {
        val next = (currentValue + delta).coerceIn(0f, 1f)
        setter(next)
        val percent = (next * 100f).roundToInt()
        audioEngine.announceAction("$label $percent เปอร์เซ็นต์", playTone = true)
    }

    private fun handleCameraError(message: String) {
        updateStatusBanner(
            text = message,
            bgColorRes = R.color.status_adjust_bg,
            textColorRes = R.color.status_adjust_text
        )
        audioEngine.announceError(message)
    }

    private fun refreshControlLabels() {
        // 4-Mode Subject Selector Styling & TalkBack Accessibility
        val subjectMode = settings.shootingSubjectMode
        binding.btnSubjectPortrait.setBackgroundResource(
            if (subjectMode == ShootingSubjectMode.PORTRAIT) R.drawable.bg_active_button else R.drawable.bg_accessible_button
        )
        binding.btnSubjectFood.setBackgroundResource(
            if (subjectMode == ShootingSubjectMode.FOOD) R.drawable.bg_active_button else R.drawable.bg_accessible_button
        )
        binding.btnSubjectObject.setBackgroundResource(
            if (subjectMode == ShootingSubjectMode.OBJECT) R.drawable.bg_active_button else R.drawable.bg_accessible_button
        )
        binding.btnSubjectLandscape.setBackgroundResource(
            if (subjectMode == ShootingSubjectMode.LANDSCAPE) R.drawable.bg_active_button else R.drawable.bg_accessible_button
        )
        binding.btnSubjectPortrait.contentDescription =
            "โหมดถ่ายบุคคล ${if (subjectMode == ShootingSubjectMode.PORTRAIT) "กำลังเลือกอยู่" else "แตะเพื่อสลับเป็นโหมดถ่ายบุคคล"}"
        binding.btnSubjectFood.contentDescription =
            "โหมดถ่ายอาหาร ${if (subjectMode == ShootingSubjectMode.FOOD) "กำลังเลือกอยู่" else "แตะเพื่อสลับไปถ่ายจานอาหารหรือเครื่องดื่ม พร้อมจัดมุม 45 และ 90 องศา"}"
        binding.btnSubjectObject.contentDescription =
            "โหมดถ่ายสิ่งของ ${if (subjectMode == ShootingSubjectMode.OBJECT) "กำลังเลือกอยู่" else "แตะเพื่อสลับไปถ่ายสิ่งของทั่วไปโดยไม่ต้องก้มกล้อง"}"
        binding.btnSubjectLandscape.contentDescription =
            "โหมดถ่ายวิวและสถานที่ ${if (subjectMode == ShootingSubjectMode.LANDSCAPE) "กำลังเลือกอยู่" else "แตะเพื่อสลับไปถ่ายวิวมุมกว้างพร้อมระดับน้ำ"}"

        val isPortrait = subjectMode == ShootingSubjectMode.PORTRAIT
        val isFood = subjectMode == ShootingSubjectMode.FOOD
        binding.tvShowcaseHeader.visibility = if (isPortrait) View.VISIBLE else View.GONE
        binding.aiShowcaseRow.visibility = if (isPortrait) View.VISIBLE else View.GONE
        binding.btnFoodAnglePreset.visibility = if (isFood) View.VISIBLE else View.GONE

        val foodAngle = settings.foodAnglePreset
        binding.btnFoodAnglePreset.text = getString(
            if (foodAngle == FoodAnglePreset.ANGLE_45) R.string.food_angle_45_label else R.string.food_angle_90_label
        )
        binding.btnFoodAnglePreset.contentDescription = if (foodAngle == FoodAnglePreset.ANGLE_45) {
            "มุมถ่ายอาหารเฉียง 45 องศา สำหรับมุมรีวิวอาหาร แตะเพื่อเปลี่ยนเป็นมุมท็อป 90 องศาขนานพื้นโต๊ะ"
        } else {
            "มุมถ่ายอาหารท็อป 90 องศา วางมือถือขนานพื้นโต๊ะ แตะเพื่อเปลี่ยนเป็นมุมเฉียง 45 องศา"
        }

        // Showcase AI Modes (with short helpful purpose & who-it's-for guidance)
        val eyeOn = settings.eyeLevelGuardEnabled
        binding.btnEyeLevel.text = getString(if (eyeOn) R.string.showcase_eye_level_on else R.string.showcase_eye_level_off)
        binding.btnEyeLevel.setBackgroundResource(if (eyeOn) R.drawable.bg_showcase_on else R.drawable.bg_showcase_off)
        binding.btnEyeLevel.contentDescription = if (eyeOn) {
            "กันมุมเสย กำลังเปิดอยู่ ช่วยเตือนไม่ให้ถ่ายมุมช้อนใต้คาง ให้ได้ภาพระดับสายตาสวยงาม แตะเพื่อปิด"
        } else {
            "กันมุมเสย ปิดอยู่ มีไว้ช่วยเตือนจัดมุมกล้องระดับสายตาไม่ให้ถ่ายมุมเสย แตะเพื่อเปิด"
        }

        val blinkMode = settings.blinkGuardMode
        binding.btnBlinkGuard.text = when (blinkMode) {
            BlinkGuardMode.OFF -> getString(R.string.showcase_blink_off)
            BlinkGuardMode.BACK_CAMERA_ONLY -> getString(R.string.showcase_blink_back)
            BlinkGuardMode.ALWAYS -> getString(R.string.showcase_blink_all)
        }
        binding.btnBlinkGuard.setBackgroundResource(
            if (blinkMode == BlinkGuardMode.OFF) R.drawable.bg_showcase_off else R.drawable.bg_showcase_on
        )
        binding.btnBlinkGuard.contentDescription = when (blinkMode) {
            BlinkGuardMode.OFF -> "กันหลับตา ปิดอยู่ ปุ่มนี้มีไว้ป้องกันการถ่ายตอนหลับตา เหมาะสำหรับถ่ายคนอื่นหรือผู้ที่ลืมตาได้ หากลืมตาไม่ได้หรือใส่แว่นกันแดดให้ปิดไว้ แตะเพื่อเปิดเฉพาะกล้องหลัง"
            BlinkGuardMode.BACK_CAMERA_ONLY -> "กันหลับตา เปิดเฉพาะกล้องหลัง เหมาะสำหรับเวลาถ่ายรูปให้เพื่อนหรือครอบครัวไม่ให้หลับตา โดยไม่รบกวนตอนถ่ายเซลฟี่เอง แตะเพื่อเปิดทั้งสองกล้อง"
            BlinkGuardMode.ALWAYS -> "กันหลับตา เปิดทั้งกล้องหน้าและกล้องหลัง ช่วยป้องกันภาพหลับตาทุกกล้อง เหมาะสำหรับผู้ที่ลืมตาได้ แตะเพื่อปิด"
        }

        val smileOn = settings.smileShutterEnabled
        binding.btnSmileShutter.text = getString(if (smileOn) R.string.showcase_smile_on else R.string.showcase_smile_off)
        binding.btnSmileShutter.setBackgroundResource(if (smileOn) R.drawable.bg_showcase_on else R.drawable.bg_showcase_off)
        binding.btnSmileShutter.contentDescription = if (smileOn) {
            "ถ่ายเมื่อยิ้ม กำลังเปิดอยู่ เมื่อใบหน้าตรงและยิ้ม แอปจะถ่ายรูปให้ทันทีโดยไม่ต้องนับถอยหลัง แตะเพื่อปิด"
        } else {
            "ถ่ายเมื่อยิ้ม ปิดอยู่ ปุ่มนี้มีไว้สำหรับคนที่อยากให้แอปถ่ายรูปให้ทันทีเมื่อยิ้มโดยไม่ต้องยิ้มค้างรอนับถอยหลัง แตะเพื่อเปิด"
        }

        // Core camera controls
        val isAuto = settings.captureMode == CaptureMode.AUTO
        binding.btnToggleMode.text = getString(if (isAuto) R.string.mode_auto else R.string.mode_manual)
        binding.btnToggleMode.setBackgroundResource(
            if (isAuto) R.drawable.bg_active_button else R.drawable.bg_accessible_button
        )

        val isFront = settings.isFrontCamera
        binding.btnSwitchCamera.text = getString(if (isFront) R.string.camera_front else R.string.camera_back)

        binding.btnFlash.text = when (settings.flashMode) {
            FlashModeOption.AUTO -> getString(R.string.flash_auto)
            FlashModeOption.ON -> getString(R.string.flash_on)
            FlashModeOption.OFF -> getString(R.string.flash_off)
        }
        binding.btnFlash.setBackgroundResource(
            if (settings.flashMode == FlashModeOption.ON) R.drawable.bg_active_button else R.drawable.bg_accessible_button
        )

        binding.btnPauseGuidance.text = getString(
            if (isGuidancePaused) R.string.btn_resume_guidance else R.string.btn_pause_guidance
        )

        refreshSubStatus(0f, latestGuidanceResult?.faceCount ?: 0)
    }

    private fun refreshSubStatus(holdProgress: Float, faceCount: Int) {
        val modeText = if (settings.captureMode == CaptureMode.AUTO) "ถ่ายอัตโนมัติ" else "กดถ่ายเอง"
        val camText = if (settings.isFrontCamera) "กล้องหน้า" else "กล้องหลัง"
        val subjectLabel = when (settings.shootingSubjectMode) {
            ShootingSubjectMode.PORTRAIT -> if (settings.framingPreset == FramingPreset.CLOSE_UP) "บุคคล•ใกล้" else "บุคคล•ครึ่งตัว"
            ShootingSubjectMode.FOOD -> if (settings.foodAnglePreset == FoodAnglePreset.ANGLE_45) "อาหาร•45°" else "อาหาร•90° ท็อป"
            ShootingSubjectMode.OBJECT -> {
                val scene = latestGuidanceResult?.sceneCategory ?: SceneCategory.UNKNOWN
                if (scene == SceneCategory.ELECTRONICS) "สิ่งของ•อุปกรณ์ไอที" else "สิ่งของ"
            }
            ShootingSubjectMode.LANDSCAPE -> {
                val scene = latestGuidanceResult?.sceneCategory ?: SceneCategory.UNKNOWN
                if (scene != SceneCategory.UNKNOWN) "วิว•${scene.thaiLabel}" else "วิว/สถานที่"
            }
        }
        val peopleText = if (settings.shootingSubjectMode == ShootingSubjectMode.PORTRAIT && faceCount >= 2) " • $faceCount คน" else ""
        val holdText = if (settings.captureMode == CaptureMode.AUTO && holdProgress > 0.05f) {
            " • ล็อก ${(holdProgress * 100).roundToInt()}%"
        } else {
            ""
        }
        binding.tvSubStatus.text = "$subjectLabel • $camText • $modeText$peopleText$holdText"
    }

    private fun updateStatusBanner(text: String, bgColorRes: Int, textColorRes: Int) {
        binding.statusBanner.setBackgroundColor(ContextCompat.getColor(this, bgColorRes))
        binding.tvStatus.setTextColor(ContextCompat.getColor(this, textColorRes))
        if (binding.tvStatus.text.toString() != text) {
            binding.tvStatus.text = text
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (event != null && event.repeatCount > 0 && keyCode != KeyEvent.KEYCODE_PLUS &&
            keyCode != KeyEvent.KEYCODE_MINUS && keyCode != KeyEvent.KEYCODE_EQUALS
        ) {
            return super.onKeyDown(keyCode, event)
        }

        when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN -> {
                if (settings.volumeKeyShutterEnabled) {
                    triggerPhotoCapture(isAuto = false)
                    return true
                }
            }
            KeyEvent.KEYCODE_CAMERA, KeyEvent.KEYCODE_SPACE -> {
                triggerPhotoCapture(isAuto = false)
                return true
            }
            KeyEvent.KEYCODE_1 -> {
                selectSubjectMode(ShootingSubjectMode.PORTRAIT)
                return true
            }
            KeyEvent.KEYCODE_2 -> {
                selectSubjectMode(ShootingSubjectMode.FOOD)
                return true
            }
            KeyEvent.KEYCODE_3 -> {
                selectSubjectMode(ShootingSubjectMode.OBJECT)
                return true
            }
            KeyEvent.KEYCODE_4 -> {
                selectSubjectMode(ShootingSubjectMode.LANDSCAPE)
                return true
            }
            KeyEvent.KEYCODE_J -> {
                selectSubjectMode(settings.shootingSubjectMode.next())
                return true
            }
            KeyEvent.KEYCODE_A -> {
                if (settings.shootingSubjectMode == ShootingSubjectMode.FOOD) {
                    toggleFoodAnglePreset()
                    return true
                }
            }
            KeyEvent.KEYCODE_E -> {
                toggleEyeLevelGuard()
                return true
            }
            KeyEvent.KEYCODE_B -> {
                cycleBlinkGuardMode()
                return true
            }
            KeyEvent.KEYCODE_L -> {
                toggleSmileShutter()
                return true
            }
            KeyEvent.KEYCODE_K -> {
                val nextFraming = settings.framingPreset.next()
                settings.framingPreset = nextFraming
                cameraController.applyFramingZoom(nextFraming)
                alignmentEvaluator.reset()
                audioEngine.resetGuidanceThrottle()
                refreshControlLabels()
                audioEngine.announceClip(
                    if (nextFraming == FramingPreset.HALF_BODY) VoiceClip.FRAMING_HALF_BODY else VoiceClip.FRAMING_CLOSE_UP,
                    playTone = true
                )
                return true
            }
            KeyEvent.KEYCODE_M -> {
                toggleCaptureMode()
                return true
            }
            KeyEvent.KEYCODE_C -> {
                switchCameraLens()
                return true
            }
            KeyEvent.KEYCODE_F -> {
                cycleFlashMode()
                return true
            }
            KeyEvent.KEYCODE_V -> {
                cycleVoiceProfile()
                return true
            }
            KeyEvent.KEYCODE_G -> {
                openPhotoReview()
                return true
            }
            KeyEvent.KEYCODE_O -> {
                openGalleryPickerForEditor()
                return true
            }
            KeyEvent.KEYCODE_R -> {
                audioEngine.repeatLastGuidance()
                return true
            }
            KeyEvent.KEYCODE_P -> {
                toggleGuidancePause()
                return true
            }
            KeyEvent.KEYCODE_S -> {
                openSettings()
                return true
            }
            KeyEvent.KEYCODE_PLUS, KeyEvent.KEYCODE_EQUALS -> {
                adjustVolumeShortcut("ระดับเสียงหลัก", settings.masterVolume, 0.1f) {
                    settings.masterVolume = it
                }
                return true
            }
            KeyEvent.KEYCODE_MINUS -> {
                adjustVolumeShortcut("ระดับเสียงหลัก", settings.masterVolume, -0.1f) {
                    settings.masterVolume = it
                }
                return true
            }
            KeyEvent.KEYCODE_LEFT_BRACKET -> {
                adjustVolumeShortcut("ระดับเสียงพูด", settings.ttsVolume, -0.1f) {
                    settings.ttsVolume = it
                }
                return true
            }
            KeyEvent.KEYCODE_RIGHT_BRACKET -> {
                adjustVolumeShortcut("ระดับเสียงพูด", settings.ttsVolume, 0.1f) {
                    settings.ttsVolume = it
                }
                return true
            }
            KeyEvent.KEYCODE_COMMA -> {
                adjustVolumeShortcut("ระดับเสียงสัญญาณบี๊บ", settings.cueVolume, -0.1f) {
                    settings.cueVolume = it
                }
                return true
            }
            KeyEvent.KEYCODE_PERIOD -> {
                adjustVolumeShortcut("ระดับเสียงสัญญาณบี๊บ", settings.cueVolume, 0.1f) {
                    settings.cueVolume = it
                }
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }
}
