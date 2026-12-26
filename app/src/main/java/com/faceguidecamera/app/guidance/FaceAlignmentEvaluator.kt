package com.faceguidecamera.app.guidance

import com.faceguidecamera.app.settings.BlinkGuardMode
import com.faceguidecamera.app.settings.CaptureMode
import com.faceguidecamera.app.settings.FramingPreset
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot

data class NormalizedFace(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val headEulerAngleX: Float = 0f,
    val headEulerAngleY: Float = 0f,
    val headEulerAngleZ: Float = 0f,
    val smilingProbability: Float? = null,
    val leftEyeOpenProbability: Float? = null,
    val rightEyeOpenProbability: Float? = null
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    val area: Float get() = width * height
}

data class UserSpaceBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

enum class CameraAngleQuality {
    EYE_LEVEL,
    LOW_ANGLE,
    HIGH_ANGLE
}

enum class SceneCategory(val thaiLabel: String) {
    UNKNOWN(""),
    SKY_NATURE("วิวท้องฟ้าและธรรมชาติ"),
    WATER("วิวผืนน้ำหรือทะเล"),
    BUILDING("วิวอาคารและสถานที่"),
    INDOOR("บรรยากาศภายในอาคาร"),
    FOOD_DRINK("อาหารและเครื่องดื่ม"),
    ELECTRONICS("อุปกรณ์อิเล็กทรอนิกส์"),
    EVERYDAY_OBJECT("สิ่งของและของใช้ทั่วไป")
}

enum class GuidanceState {
    NO_FACE,
    TOO_CLOSE,
    TOO_FAR,
    MOVE_LEFT,
    MOVE_RIGHT,
    MOVE_UP,
    MOVE_DOWN,
    MOVE_LEFT_UP,
    MOVE_LEFT_DOWN,
    MOVE_RIGHT_UP,
    MOVE_RIGHT_DOWN,
    CAMERA_LOW_ANGLE,
    CAMERA_HIGH_ANGLE,
    PHONE_TILTED_LEFT,
    PHONE_TILTED_RIGHT,
    HEAD_CHIN_DOWN,
    HEAD_CHIN_UP,
    TURN_FACE_STRAIGHT,
    STRAIGHTEN_CAMERA,
    GROUP_STEP_BACK,
    GROUP_EDGE_LEFT,
    GROUP_EDGE_RIGHT,
    EYES_CLOSED,
    WAIT_FOR_SMILE,
    ALIGNED_HOLDING,
    GROUP_ALIGNED_HOLDING,
    ALIGNED_MANUAL_READY,
    GROUP_ALIGNED_MANUAL_READY,
    AUTO_CAPTURE_NOW,
    // v10.0 Object/Food & Landscape/Scenery states
    LENS_BLOCKED,
    NO_FOOD,
    NO_OBJECT,
    OBJECT_TOO_CLOSE,
    OBJECT_TOO_FAR,
    TILT_DOWN_FOR_FOOD,
    TILT_UP_FOR_FOOD,
    FLATTEN_FOR_TOPDOWN,
    OBJECT_ALIGNED_MANUAL_READY,
    LANDSCAPE_TOO_HIGH,
    LANDSCAPE_TOO_LOW,
    LANDSCAPE_HOLD_STILL,
    LANDSCAPE_ALIGNED_MANUAL_READY
}

data class FaceGuidanceResult(
    val state: GuidanceState,
    val thaiPrompt: String,
    val isAligned: Boolean,
    val shouldTriggerAutoCapture: Boolean,
    val stereoPan: Float,
    val verticalOffset: Float,
    val centerProximity: Float,
    val holdProgress: Float,
    val faceCount: Int = 0,
    val countdownNumber: Int? = null,
    val isLowLight: Boolean = false,
    val isSmiling: Boolean = false,
    val eyesOpenChecked: Boolean = false,
    val eyesOpen: Boolean = true,
    val cameraAngleQuality: CameraAngleQuality = CameraAngleQuality.EYE_LEVEL,
    val userSpaceBoxes: List<UserSpaceBox> = emptyList(),
    val sceneCategory: SceneCategory = SceneCategory.UNKNOWN,
    val horizonRollDegrees: Float = 0f
)

/**
 * Pure face-alignment & group-framing evaluator supporting:
 * - Single-face portrait guidance and multi-face group guidance
 * - Front/back camera mirroring into user's physical Left/Right coordinates
 * - Inclusive Blink Guard (OFF by default for blind users who cannot open eyes)
 * - Optional Smile Shutter
 * - 3-2-1 countdown tracking during Auto-Capture hold
 */
class FaceAlignmentEvaluator(
    private val horizontalTolerance: Float = 0.115f,
    private val verticalTolerance: Float = 0.11f,
    private val combinedAxisThreshold: Float = 0.18f,
    private val targetCenterY: Float = 0.37f,
    private val frontMaxFaceWidthRatio: Float = 0.56f,
    private val backMaxFaceWidthRatio: Float = 0.48f,
    private val frontMinFaceWidthRatio: Float = 0.16f,
    private val backMinFaceWidthRatio: Float = 0.13f,
    private val maxYawDegrees: Float = 24f,
    private val maxRollDegrees: Float = 16f,
    private val maxPhoneRollEnterDegrees: Float = 14.0f,
    private val maxPhoneRollExitDegrees: Float = 10.5f,
    private val maxHeadPitchDegrees: Float = 18f,
    private val maxLensLowAngleUpDeg: Float = 13f,
    private val maxLensHighAngleDownDeg: Float = -21f,
    private val edgeMargin: Float = 0.055f,
    private val jitterGraceMs: Long = 420L,
    private val smileInstantHoldMs: Long = 300L,
    private val blinkConfirmMs: Long = 450L,
    private val postCaptureCooldownMs: Long = 5200L,
    private val lowLightThresholdLuma: Float = 44f
) {
    private var alignedSinceMs: Long? = null
    private var lastAlignedFrameMs: Long = 0L
    private var cooldownUntilMs: Long = 0L
    private var smileLocked: Boolean = false
    private var eyesClosedSinceMs: Long? = null
    private var phoneRollAlertSign: Int = 0 // +1 = left tilted, -1 = right tilted, 0 = level

    fun reset() {
        alignedSinceMs = null
        lastAlignedFrameMs = 0L
        smileLocked = false
        eyesClosedSinceMs = null
        phoneRollAlertSign = 0
    }

    fun notifyPhotoCaptured(nowMs: Long) {
        alignedSinceMs = null
        lastAlignedFrameMs = 0L
        smileLocked = false
        eyesClosedSinceMs = null
        phoneRollAlertSign = 0
        cooldownUntilMs = nowMs + postCaptureCooldownMs
    }

    fun evaluate(
        faces: List<NormalizedFace>,
        isFrontCamera: Boolean,
        captureMode: CaptureMode,
        autoCaptureHoldMs: Long,
        nowMs: Long,
        blinkGuardMode: BlinkGuardMode = BlinkGuardMode.OFF,
        smileShutterEnabled: Boolean = false,
        averageLuma: Float = 120f,
        cameraLensPitchUpDeg: Float = 0f,
        phoneRollLeftDeg: Float = 0f,
        eyeLevelGuardEnabled: Boolean = true,
        framingPreset: FramingPreset = FramingPreset.HALF_BODY
    ): FaceGuidanceResult {
        val isLowLight = averageLuma < lowLightThresholdLuma
        val angleQuality = when {
            cameraLensPitchUpDeg > maxLensLowAngleUpDeg -> CameraAngleQuality.LOW_ANGLE
            cameraLensPitchUpDeg < maxLensHighAngleDownDeg -> CameraAngleQuality.HIGH_ANGLE
            else -> CameraAngleQuality.EYE_LEVEL
        }

        val activeTargetY = if (framingPreset == FramingPreset.CLOSE_UP) 0.42f else targetCenterY
        val activeYTol = if (framingPreset == FramingPreset.CLOSE_UP) 0.12f else verticalTolerance
        val activeXTol = if (framingPreset == FramingPreset.CLOSE_UP) 0.12f else horizontalTolerance
        val activeMaxW = when {
            framingPreset == FramingPreset.CLOSE_UP && isFrontCamera -> 0.66f
            framingPreset == FramingPreset.CLOSE_UP -> 0.58f
            isFrontCamera -> frontMaxFaceWidthRatio
            else -> backMaxFaceWidthRatio
        }
        val activeMinW = when {
            framingPreset == FramingPreset.CLOSE_UP && isFrontCamera -> 0.20f
            framingPreset == FramingPreset.CLOSE_UP -> 0.16f
            isFrontCamera -> frontMinFaceWidthRatio
            else -> backMinFaceWidthRatio
        }

        if (faces.isEmpty()) {
            clearHoldIfExpired(nowMs)
            return FaceGuidanceResult(
                state = GuidanceState.NO_FACE,
                thaiPrompt = "ไม่พบใบหน้า ลองหันกล้องเข้าหาใบหน้าช้าๆ",
                isAligned = false,
                shouldTriggerAutoCapture = false,
                stereoPan = 0f,
                verticalOffset = 0f,
                centerProximity = 0f,
                holdProgress = 0f,
                faceCount = 0,
                isLowLight = isLowLight,
                cameraAngleQuality = angleQuality
            )
        }

        val userBoxes = faces.map { face -> toUserSpace(face, isFrontCamera) }
        val isGroup = faces.size >= 2
        val primaryIndex = faces.indices.maxBy { faces[it].area }
        val primary = faces[primaryIndex]

        val maxSmileProb = faces.mapNotNull { it.smilingProbability }.maxOrNull() ?: 0f
        // Smile hysteresis: enter smiling at >= 0.55, hold smiling until dropping below 0.35
        smileLocked = if (smileLocked) maxSmileProb >= 0.35f else maxSmileProb >= 0.55f
        val isSmiling = smileLocked

        val checkBlink = blinkGuardMode.isActiveForCamera(isFrontCamera)
        val rawEyesClosed = checkBlink && faces.any { face ->
            val l = face.leftEyeOpenProbability
            val r = face.rightEyeOpenProbability
            l != null && r != null && l < 0.25f && r < 0.25f
        }
        // Ignore brief natural human blinks (< 450ms) so Blink Guard never chatters rapidly
        val hasClosedEyes = if (rawEyesClosed) {
            if (eyesClosedSinceMs == null) eyesClosedSinceMs = nowMs
            (nowMs - (eyesClosedSinceMs ?: nowMs)) >= blinkConfirmMs
        } else {
            val anyOpenClear = faces.all { face ->
                val l = face.leftEyeOpenProbability
                val r = face.rightEyeOpenProbability
                l == null || r == null || l >= 0.38f || r >= 0.38f
            }
            if (anyOpenClear) {
                eyesClosedSinceMs = null
                false
            } else {
                eyesClosedSinceMs != null && (nowMs - (eyesClosedSinceMs ?: nowMs)) >= blinkConfirmMs
            }
        }

        // Compute union framing box (equals primary face box when faceCount == 1)
        val frameLeft = userBoxes.minOf { it.left }
        val frameTop = userBoxes.minOf { it.top }
        val frameRight = userBoxes.maxOf { it.right }
        val frameBottom = userBoxes.maxOf { it.bottom }

        val centerX = (frameLeft + frameRight) / 2f
        val centerY = (frameTop + frameBottom) / 2f
        val dx = centerX - 0.5f
        val dy = centerY - activeTargetY

        val stereoPan = (dx / 0.35f).coerceIn(-1f, 1f)
        val verticalOffset = (dy / 0.35f).coerceIn(-1f, 1f)
        val distanceFromCenter = hypot(dx.toDouble(), dy.toDouble()).toFloat()
        val proximity = (1f - (distanceFromCenter / 0.55f)).coerceIn(0f, 1f)

        if (isGroup) {
            // Group edge safety checks
            val clipLeft = frameLeft < edgeMargin
            val clipRight = frameRight > (1f - edgeMargin)
            val clipTop = frameTop < edgeMargin
            val clipBottom = frameBottom > (1f - edgeMargin)
            val groupSpanW = frameRight - frameLeft

            if ((clipLeft && clipRight) || (clipTop && clipBottom) || groupSpanW > 0.90f) {
                clearHoldIfExpired(nowMs)
                return makeResult(
                    state = GuidanceState.GROUP_STEP_BACK,
                    prompt = "พบ ${faces.size} คน ถอยกล้องออกไปเล็กน้อย เพื่อให้ครบทุกคน",
                    aligned = false, autoCapture = false, pan = stereoPan, vOff = verticalOffset,
                    proximity = proximity, holdProgress = 0f, faceCount = faces.size,
                    isLowLight = isLowLight, isSmiling = isSmiling,
                    eyesChecked = checkBlink, eyesOpen = !hasClosedEyes, boxes = userBoxes
                )
            }
            if (clipLeft) {
                clearHoldIfExpired(nowMs)
                return makeResult(
                    state = GuidanceState.GROUP_EDGE_LEFT,
                    prompt = "มีคนอยู่ชิดขอบซ้าย ขยับกล้องไปทางซ้าย",
                    aligned = false, autoCapture = false, pan = -0.8f, vOff = verticalOffset,
                    proximity = proximity, holdProgress = 0f, faceCount = faces.size,
                    isLowLight = isLowLight, isSmiling = isSmiling,
                    eyesChecked = checkBlink, eyesOpen = !hasClosedEyes, boxes = userBoxes
                )
            }
            if (clipRight) {
                clearHoldIfExpired(nowMs)
                return makeResult(
                    state = GuidanceState.GROUP_EDGE_RIGHT,
                    prompt = "มีคนอยู่ชิดขอบขวา ขยับกล้องไปทางขวา",
                    aligned = false, autoCapture = false, pan = 0.8f, vOff = verticalOffset,
                    proximity = proximity, holdProgress = 0f, faceCount = faces.size,
                    isLowLight = isLowLight, isSmiling = isSmiling,
                    eyesChecked = checkBlink, eyesOpen = !hasClosedEyes, boxes = userBoxes
                )
            }
            if (clipTop) {
                clearHoldIfExpired(nowMs)
                return makeResult(
                    state = GuidanceState.MOVE_UP,
                    prompt = "ยกกล้องขึ้น",
                    aligned = false, autoCapture = false, pan = stereoPan, vOff = -0.8f,
                    proximity = proximity, holdProgress = 0f, faceCount = faces.size,
                    isLowLight = isLowLight, isSmiling = isSmiling,
                    eyesChecked = checkBlink, eyesOpen = !hasClosedEyes, boxes = userBoxes
                )
            }
            if (clipBottom) {
                clearHoldIfExpired(nowMs)
                return makeResult(
                    state = GuidanceState.MOVE_DOWN,
                    prompt = "ลดกล้องลง",
                    aligned = false, autoCapture = false, pan = stereoPan, vOff = 0.8f,
                    proximity = proximity, holdProgress = 0f, faceCount = faces.size,
                    isLowLight = isLowLight, isSmiling = isSmiling,
                    eyesChecked = checkBlink, eyesOpen = !hasClosedEyes, boxes = userBoxes
                )
            }
        } else {
            // Single-face distance checks (Rule-of-Thirds Half-Body vs Close-Up)
            val faceWidth = primary.width
            if (faceWidth > activeMaxW) {
                clearHoldIfExpired(nowMs)
                return makeResult(
                    state = GuidanceState.TOO_CLOSE,
                    prompt = "ถอยกล้องออกไปเล็กน้อย",
                    aligned = false, autoCapture = false, pan = stereoPan, vOff = verticalOffset,
                    proximity = proximity, holdProgress = 0f, faceCount = 1,
                    isLowLight = isLowLight, isSmiling = isSmiling,
                    eyesChecked = checkBlink, eyesOpen = !hasClosedEyes,
                    angleQuality = angleQuality, boxes = userBoxes
                )
            }
            if (faceWidth < activeMinW) {
                clearHoldIfExpired(nowMs)
                return makeResult(
                    state = GuidanceState.TOO_FAR,
                    prompt = "ขยับกล้องเข้ามาใกล้ขึ้น",
                    aligned = false, autoCapture = false, pan = stereoPan, vOff = verticalOffset,
                    proximity = proximity, holdProgress = 0f, faceCount = 1,
                    isLowLight = isLowLight, isSmiling = isSmiling,
                    eyesChecked = checkBlink, eyesOpen = !hasClosedEyes,
                    angleQuality = angleQuality, boxes = userBoxes
                )
            }
            // Headroom safety: never cut off top of head/hair
            if (frameTop < 0.06f) {
                clearHoldIfExpired(nowMs)
                return makeResult(
                    state = GuidanceState.MOVE_UP,
                    prompt = "ยกกล้องขึ้น",
                    aligned = false, autoCapture = false, pan = stereoPan, vOff = -0.6f,
                    proximity = proximity, holdProgress = 0f, faceCount = 1,
                    isLowLight = isLowLight, isSmiling = isSmiling,
                    eyesChecked = checkBlink, eyesOpen = !hasClosedEyes,
                    angleQuality = angleQuality, boxes = userBoxes
                )
            }
        }

        // Horizon roll guard with hysteresis (only alerts on severe tilt > 14°; mild 3°..14° tilt is Auto-Leveled on save!)
        if (eyeLevelGuardEnabled) {
            phoneRollAlertSign = when {
                phoneRollLeftDeg > maxPhoneRollEnterDegrees -> +1
                phoneRollLeftDeg < -maxPhoneRollEnterDegrees -> -1
                phoneRollAlertSign > 0 && phoneRollLeftDeg > maxPhoneRollExitDegrees -> +1
                phoneRollAlertSign < 0 && phoneRollLeftDeg < -maxPhoneRollExitDegrees -> -1
                else -> 0
            }
            if (phoneRollAlertSign > 0) {
                clearHoldIfExpired(nowMs)
                return makeResult(
                    state = GuidanceState.PHONE_TILTED_LEFT,
                    prompt = "มือถือเอียงซ้าย ปรับเครื่องให้ตั้งตรง",
                    aligned = false, autoCapture = false, pan = 0f, vOff = 0f,
                    proximity = proximity, holdProgress = 0f, faceCount = faces.size,
                    isLowLight = isLowLight, isSmiling = isSmiling,
                    eyesChecked = checkBlink, eyesOpen = !hasClosedEyes,
                    angleQuality = angleQuality, boxes = userBoxes
                )
            }
            if (phoneRollAlertSign < 0) {
                clearHoldIfExpired(nowMs)
                return makeResult(
                    state = GuidanceState.PHONE_TILTED_RIGHT,
                    prompt = "มือถือเอียงขวา ปรับเครื่องให้ตั้งตรง",
                    aligned = false, autoCapture = false, pan = 0f, vOff = 0f,
                    proximity = proximity, holdProgress = 0f, faceCount = faces.size,
                    isLowLight = isLowLight, isSmiling = isSmiling,
                    eyesChecked = checkBlink, eyesOpen = !hasClosedEyes,
                    angleQuality = angleQuality, boxes = userBoxes
                )
            }
        } else {
            phoneRollAlertSign = 0
        }

        // Center alignment checks (Rule of Thirds for Half-Body keeps chest & shirt logo visible!)
        val xTol = if (isGroup) activeXTol + 0.05f else activeXTol
        val yTol = if (isGroup) activeYTol + 0.06f else activeYTol
        val absDx = abs(dx)
        val absDy = abs(dy)
        val offX = absDx > xTol
        val offY = absDy > yTol

        if (offX || offY) {
            clearHoldIfExpired(nowMs)
            val (state, prompt) = when {
                absDx > combinedAxisThreshold && absDy > combinedAxisThreshold -> {
                    when {
                        dx < 0 && dy < 0 -> GuidanceState.MOVE_LEFT_UP to "ขยับกล้องไปทางซ้าย และยกกล้องขึ้น"
                        dx < 0 && dy > 0 -> GuidanceState.MOVE_LEFT_DOWN to "ขยับกล้องไปทางซ้าย และลดกล้องลง"
                        dx > 0 && dy < 0 -> GuidanceState.MOVE_RIGHT_UP to "ขยับกล้องไปทางขวา และยกกล้องขึ้น"
                        else -> GuidanceState.MOVE_RIGHT_DOWN to "ขยับกล้องไปทางขวา และลดกล้องลง"
                    }
                }
                offX && (!offY || absDx >= absDy) -> {
                    if (dx < 0) GuidanceState.MOVE_LEFT to "ขยับกล้องไปทางซ้าย"
                    else GuidanceState.MOVE_RIGHT to "ขยับกล้องไปทางขวา"
                }
                else -> {
                    if (dy < 0) GuidanceState.MOVE_UP to "ยกกล้องขึ้น"
                    else GuidanceState.MOVE_DOWN to "ลดกล้องลง"
                }
            }
            return makeResult(
                state = state, prompt = prompt, aligned = false, autoCapture = false,
                pan = stereoPan, vOff = verticalOffset, proximity = proximity, holdProgress = 0f,
                faceCount = faces.size, isLowLight = isLowLight, isSmiling = isSmiling,
                eyesChecked = checkBlink, eyesOpen = !hasClosedEyes, boxes = userBoxes
            )
        }

        // Eye-level camera pitch guard (prevents unflattering low-angle "มุมเสย" shots!)
        if (eyeLevelGuardEnabled) {
            if (angleQuality == CameraAngleQuality.LOW_ANGLE) {
                clearHoldIfExpired(nowMs)
                return makeResult(
                    state = GuidanceState.CAMERA_LOW_ANGLE,
                    prompt = "กล้องเป็นมุมเสย ยกมือถือขึ้นระดับสายตา แล้วตั้งเครื่องให้ตรง",
                    aligned = false, autoCapture = false, pan = 0f, vOff = -0.6f,
                    proximity = proximity, holdProgress = 0f, faceCount = faces.size,
                    isLowLight = isLowLight, isSmiling = isSmiling,
                    eyesChecked = checkBlink, eyesOpen = !hasClosedEyes,
                    angleQuality = angleQuality, boxes = userBoxes
                )
            }
            if (angleQuality == CameraAngleQuality.HIGH_ANGLE) {
                clearHoldIfExpired(nowMs)
                return makeResult(
                    state = GuidanceState.CAMERA_HIGH_ANGLE,
                    prompt = "กล้องเป็นมุมกด ลดความเอียงเครื่องลงให้ตั้งตรง",
                    aligned = false, autoCapture = false, pan = 0f, vOff = 0.6f,
                    proximity = proximity, holdProgress = 0f, faceCount = faces.size,
                    isLowLight = isLowLight, isSmiling = isSmiling,
                    eyesChecked = checkBlink, eyesOpen = !hasClosedEyes,
                    angleQuality = angleQuality, boxes = userBoxes
                )
            }
        }

        // Single-face head angle & tilt checks
        if (!isGroup) {
            if (eyeLevelGuardEnabled && primary.headEulerAngleX > maxHeadPitchDegrees) {
                clearHoldIfExpired(nowMs)
                return makeResult(
                    state = GuidanceState.HEAD_CHIN_DOWN,
                    prompt = "ก้มหน้าลงเล็กน้อย",
                    aligned = false, autoCapture = false, pan = 0f, vOff = 0f,
                    proximity = proximity, holdProgress = 0f, faceCount = 1,
                    isLowLight = isLowLight, isSmiling = isSmiling,
                    eyesChecked = checkBlink, eyesOpen = !hasClosedEyes,
                    angleQuality = angleQuality, boxes = userBoxes
                )
            }
            if (eyeLevelGuardEnabled && primary.headEulerAngleX < -maxHeadPitchDegrees) {
                clearHoldIfExpired(nowMs)
                return makeResult(
                    state = GuidanceState.HEAD_CHIN_UP,
                    prompt = "เงยหน้าขึ้นเล็กน้อย",
                    aligned = false, autoCapture = false, pan = 0f, vOff = 0f,
                    proximity = proximity, holdProgress = 0f, faceCount = 1,
                    isLowLight = isLowLight, isSmiling = isSmiling,
                    eyesChecked = checkBlink, eyesOpen = !hasClosedEyes,
                    angleQuality = angleQuality, boxes = userBoxes
                )
            }
            if (abs(primary.headEulerAngleY) > maxYawDegrees) {
                clearHoldIfExpired(nowMs)
                return makeResult(
                    state = GuidanceState.TURN_FACE_STRAIGHT,
                    prompt = "หันหน้าให้ตรงกล้อง",
                    aligned = false, autoCapture = false, pan = 0f, vOff = 0f,
                    proximity = proximity, holdProgress = 0f, faceCount = 1,
                    isLowLight = isLowLight, isSmiling = isSmiling,
                    eyesChecked = checkBlink, eyesOpen = !hasClosedEyes, boxes = userBoxes
                )
            }
            if (abs(primary.headEulerAngleZ) > maxRollDegrees) {
                clearHoldIfExpired(nowMs)
                return makeResult(
                    state = GuidanceState.STRAIGHTEN_CAMERA,
                    prompt = "ตั้งกล้องให้ตรง",
                    aligned = false, autoCapture = false, pan = 0f, vOff = 0f,
                    proximity = proximity, holdProgress = 0f, faceCount = 1,
                    isLowLight = isLowLight, isSmiling = isSmiling,
                    eyesChecked = checkBlink, eyesOpen = !hasClosedEyes, boxes = userBoxes
                )
            }
        }

        // Optional Blink Guard (OFF by default — inclusive for blind users who cannot open eyes)
        if (hasClosedEyes) {
            clearHoldIfExpired(nowMs)
            return makeResult(
                state = GuidanceState.EYES_CLOSED,
                prompt = "กำลังหลับตาอยู่ ลืมตาก่อนนะ",
                aligned = false, autoCapture = false, pan = 0f, vOff = 0f,
                proximity = 1f, holdProgress = 0f, faceCount = faces.size,
                isLowLight = isLowLight, isSmiling = isSmiling,
                eyesChecked = true, eyesOpen = false, boxes = userBoxes
            )
        }

        // Optional Smile Shutter (aligned = false until smiling so chime/speech never flickers rapidly)
        if (smileShutterEnabled && !isSmiling) {
            clearHoldIfExpired(nowMs)
            return makeResult(
                state = GuidanceState.WAIT_FOR_SMILE,
                prompt = "ใบหน้าตรงแล้ว ยิ้มได้เลย",
                aligned = false, autoCapture = false, pan = 0f, vOff = 0f,
                proximity = 1f, holdProgress = 0f, faceCount = faces.size,
                isLowLight = isLowLight, isSmiling = false,
                eyesChecked = checkBlink, eyesOpen = true, angleQuality = angleQuality, boxes = userBoxes
            )
        }

        // Face(s) properly aligned!
        if (captureMode == CaptureMode.MANUAL) {
            alignedSinceMs = null
            val manualState = if (isGroup) GuidanceState.GROUP_ALIGNED_MANUAL_READY else GuidanceState.ALIGNED_MANUAL_READY
            val manualPrompt = if (isGroup) {
                "ครบ ${faces.size} คนแล้ว กดปุ่มถ่ายรูปได้เลย"
            } else {
                "ใบหน้าตรงแล้ว กดปุ่มถ่ายรูปได้เลย"
            }
            return makeResult(
                state = manualState, prompt = manualPrompt, aligned = true, autoCapture = false,
                pan = 0f, vOff = 0f, proximity = 1f, holdProgress = 1f,
                faceCount = faces.size, isLowLight = isLowLight, isSmiling = isSmiling,
                eyesChecked = checkBlink, eyesOpen = true, angleQuality = angleQuality, boxes = userBoxes
            )
        }

        // AUTO mode: respect post-capture cooldown
        if (nowMs < cooldownUntilMs) {
            val holdState = if (isGroup) GuidanceState.GROUP_ALIGNED_HOLDING else GuidanceState.ALIGNED_HOLDING
            val holdText = if (isGroup) "ครบ ${faces.size} คนแล้ว" else "ใบหน้าตรงแล้ว"
            return makeResult(
                state = holdState, prompt = holdText, aligned = true, autoCapture = false,
                pan = 0f, vOff = 0f, proximity = 1f, holdProgress = 0f,
                faceCount = faces.size, isLowLight = isLowLight, isSmiling = isSmiling,
                eyesChecked = checkBlink, eyesOpen = true, angleQuality = angleQuality, boxes = userBoxes
            )
        }

        if (alignedSinceMs == null) {
            alignedSinceMs = nowMs
        }
        lastAlignedFrameMs = nowMs

        // Smile Shutter instant capture: snap cleanly after 300ms smile stabilization (no 3-2-1 hold!)
        val holdDuration = if (smileShutterEnabled) {
            smileInstantHoldMs
        } else {
            autoCaptureHoldMs.coerceAtLeast(500L)
        }
        val elapsed = (nowMs - (alignedSinceMs ?: nowMs)).coerceAtLeast(0L)
        val progress = (elapsed.toFloat() / holdDuration.toFloat()).coerceIn(0f, 1f)
        val remainingMs = (holdDuration - elapsed).coerceAtLeast(0L)

        return if (elapsed >= holdDuration) {
            notifyPhotoCaptured(nowMs)
            makeResult(
                state = GuidanceState.AUTO_CAPTURE_NOW,
                prompt = if (smileShutterEnabled) "ยิ้มสวยแล้ว กำลังถ่ายรูป" else "ตรงแล้ว กำลังถ่ายรูป",
                aligned = true, autoCapture = true, pan = 0f, vOff = 0f,
                proximity = 1f, holdProgress = 1f, faceCount = faces.size,
                countdownNumber = null, isLowLight = isLowLight, isSmiling = isSmiling,
                eyesChecked = checkBlink, eyesOpen = true, angleQuality = angleQuality, boxes = userBoxes
            )
        } else if (smileShutterEnabled) {
            val holdState = if (isGroup) GuidanceState.GROUP_ALIGNED_HOLDING else GuidanceState.ALIGNED_HOLDING
            makeResult(
                state = holdState, prompt = "ยิ้มสวยแล้ว กำลังถ่ายรูป", aligned = true, autoCapture = false,
                pan = 0f, vOff = 0f, proximity = 1f, holdProgress = progress,
                faceCount = faces.size, countdownNumber = null,
                isLowLight = isLowLight, isSmiling = isSmiling,
                eyesChecked = checkBlink, eyesOpen = true, angleQuality = angleQuality, boxes = userBoxes
            )
        } else {
            val countdownNum = if (holdDuration >= 1800L) {
                when {
                    progress < (1f / 3f) -> 3
                    progress < (2f / 3f) -> 2
                    else -> 1
                }
            } else {
                if (remainingMs > 0L) ceil(remainingMs / 1000.0).toInt().coerceIn(1, 2) else 1
            }
            val holdState = if (isGroup) GuidanceState.GROUP_ALIGNED_HOLDING else GuidanceState.ALIGNED_HOLDING
            val holdPrompt = if (isGroup) {
                "ครบ ${faces.size} คนแล้ว ถือกล้องนิ่งๆ ($countdownNum)"
            } else {
                "ใบหน้าตรงแล้ว ถือกล้องนิ่งๆ ($countdownNum)"
            }
            makeResult(
                state = holdState, prompt = holdPrompt, aligned = true, autoCapture = false,
                pan = 0f, vOff = 0f, proximity = 1f, holdProgress = progress,
                faceCount = faces.size, countdownNumber = countdownNum,
                isLowLight = isLowLight, isSmiling = isSmiling,
                eyesChecked = checkBlink, eyesOpen = true, angleQuality = angleQuality, boxes = userBoxes
            )
        }
    }

    private fun toUserSpace(face: NormalizedFace, isFrontCamera: Boolean): UserSpaceBox {
        val left = if (isFrontCamera) (1f - face.right).coerceIn(0f, 1f) else face.left.coerceIn(0f, 1f)
        val right = if (isFrontCamera) (1f - face.left).coerceIn(0f, 1f) else face.right.coerceIn(0f, 1f)
        return UserSpaceBox(
            left = left,
            top = face.top.coerceIn(0f, 1f),
            right = right,
            bottom = face.bottom.coerceIn(0f, 1f)
        )
    }

    private fun clearHoldIfExpired(nowMs: Long) {
        if (alignedSinceMs != null && (nowMs - lastAlignedFrameMs) > jitterGraceMs) {
            alignedSinceMs = null
        }
    }

    private fun makeResult(
        state: GuidanceState,
        prompt: String,
        aligned: Boolean,
        autoCapture: Boolean,
        pan: Float,
        vOff: Float,
        proximity: Float,
        holdProgress: Float,
        faceCount: Int,
        countdownNumber: Int? = null,
        isLowLight: Boolean,
        isSmiling: Boolean,
        eyesChecked: Boolean,
        eyesOpen: Boolean,
        angleQuality: CameraAngleQuality = CameraAngleQuality.EYE_LEVEL,
        boxes: List<UserSpaceBox>
    ) = FaceGuidanceResult(
        state = state,
        thaiPrompt = prompt,
        isAligned = aligned,
        shouldTriggerAutoCapture = autoCapture,
        stereoPan = pan,
        verticalOffset = vOff,
        centerProximity = proximity,
        holdProgress = holdProgress,
        faceCount = faceCount,
        countdownNumber = countdownNumber,
        isLowLight = isLowLight,
        isSmiling = isSmiling,
        eyesOpenChecked = eyesChecked,
        eyesOpen = eyesOpen,
        cameraAngleQuality = angleQuality,
        userSpaceBoxes = boxes
    )
}
