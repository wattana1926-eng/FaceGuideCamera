package com.faceguidecamera.app.guidance

import com.faceguidecamera.app.settings.CaptureMode
import com.faceguidecamera.app.settings.FoodAnglePreset
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot

data class NormalizedObject(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val category: String = "",
    val confidence: Float = 0f
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    val area: Float get() = width * height
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f
}

/**
 * Pure, unit-testable evaluator for Object & Food photography for blind users:
 * - Detects lens obstruction / extreme darkness
 * - Locks onto the primary dish/object on the table
 * - Guides centering & edge safety with Stereo Panning (never cuts a plate in half!)
 * - Guides camera angle (45° angled food review shot OR 90° flat-lay top-down shot)
 * - Auto-captures with 3-2-1 countdown when framed cleanly
 */
class ObjectFoodEvaluator(
    private val centerToleranceX: Float = 0.145f,
    private val centerToleranceY: Float = 0.145f,
    private val edgeMargin: Float = 0.035f,
    private val maxObjectSpan: Float = 0.86f,
    private val minObjectSpan: Float = 0.13f,
    private val angle45MinDeg: Float = 26f,
    private val angle45MaxDeg: Float = 66f,
    private val topDownMinDeg: Float = 72f,
    private val maxPhoneRollEnterDeg: Float = 15.0f,
    private val maxPhoneRollExitDeg: Float = 11.0f,
    private val jitterGraceMs: Long = 450L,
    private val postCaptureCooldownMs: Long = 5200L,
    private val lowLightThresholdLuma: Float = 40f
) {
    private var alignedSinceMs: Long? = null
    private var lastAlignedFrameMs: Long = 0L
    private var cooldownUntilMs: Long = 0L
    private var phoneRollAlertSign: Int = 0

    fun reset() {
        alignedSinceMs = null
        lastAlignedFrameMs = 0L
        phoneRollAlertSign = 0
    }

    fun notifyPhotoCaptured(nowMs: Long) {
        alignedSinceMs = null
        lastAlignedFrameMs = 0L
        phoneRollAlertSign = 0
        cooldownUntilMs = nowMs + postCaptureCooldownMs
    }

    fun evaluate(
        objects: List<NormalizedObject>,
        foodAnglePreset: FoodAnglePreset,
        backCameraDownwardDeg: Float,
        phoneRollLeftDeg: Float,
        captureMode: CaptureMode,
        autoCaptureHoldMs: Long,
        nowMs: Long,
        averageLuma: Float = 120f,
        sharpnessScore: Float = 16f,
        sceneCategory: SceneCategory = SceneCategory.UNKNOWN,
        enforceFoodAngle: Boolean = true
    ): FaceGuidanceResult {
        val isLowLight = averageLuma < lowLightThresholdLuma

        // 1. Finger-over-lens / pitch-black obstruction check
        if (averageLuma < 22f && sharpnessScore < 3.5f) {
            clearHoldIfExpired(nowMs)
            return FaceGuidanceResult(
                state = GuidanceState.LENS_BLOCKED,
                thaiPrompt = "อาจมีสิ่งกีดขวางบังเลนส์หรือมืดเกินไป ลองขยับหามุมเปิดโล่ง",
                isAligned = false,
                shouldTriggerAutoCapture = false,
                stereoPan = 0f,
                verticalOffset = 0f,
                centerProximity = 0f,
                holdProgress = 0f,
                isLowLight = true,
                sceneCategory = sceneCategory
            )
        }

        // 2. Pick the most prominent valid object (favoring large & central objects)
        val validObjects = objects.filter { it.area >= 0.02f }
        val primary = validObjects.maxByOrNull { obj ->
            val distFromCenter = hypot((obj.centerX - 0.5f).toDouble(), (obj.centerY - 0.5f).toDouble()).toFloat()
            obj.area * (1.35f - distFromCenter.coerceAtMost(0.75f))
        }

        if (primary == null) {
            clearHoldIfExpired(nowMs)
            return FaceGuidanceResult(
                state = if (enforceFoodAngle) GuidanceState.NO_FOOD else GuidanceState.NO_OBJECT,
                thaiPrompt = if (enforceFoodAngle) {
                    "ไม่พบจานอาหารหรือเครื่องดื่ม ลองเล็งกล้องไปที่อาหารช้าๆ"
                } else {
                    "ไม่พบสิ่งของตรงหน้า ลองหันกล้องไปที่สิ่งของช้าๆ"
                },
                isAligned = false,
                shouldTriggerAutoCapture = false,
                stereoPan = 0f,
                verticalOffset = 0f,
                centerProximity = 0f,
                holdProgress = 0f,
                isLowLight = isLowLight,
                sceneCategory = sceneCategory
            )
        }

        val box = UserSpaceBox(primary.left, primary.top, primary.right, primary.bottom)
        val boxes = listOf(box)

        val dx = primary.centerX - 0.5f
        val dy = primary.centerY - 0.5f
        val stereoPan = (dx / 0.35f).coerceIn(-1f, 1f)
        val verticalOffset = (dy / 0.35f).coerceIn(-1f, 1f)
        val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat()
        val proximity = (1f - (dist / 0.55f)).coerceIn(0f, 1f)

        // 3. Too close / clipped on opposite edges (never cut a plate or object in half!)
        val clipLeft = primary.left < edgeMargin
        val clipRight = primary.right > (1f - edgeMargin)
        val clipTop = primary.top < edgeMargin
        val clipBottom = primary.bottom > (1f - edgeMargin)

        if (primary.width > maxObjectSpan || primary.height > maxObjectSpan ||
            (clipLeft && clipRight) || (clipTop && clipBottom)
        ) {
            clearHoldIfExpired(nowMs)
            return makeResult(
                state = GuidanceState.OBJECT_TOO_CLOSE,
                prompt = "อยู่ใกล้เกินไป ยกกล้องออกห่างอีกนิดเพื่อให้เห็นครบทั้งชิ้น",
                aligned = false, autoCapture = false, pan = stereoPan, vOff = verticalOffset,
                proximity = proximity, holdProgress = 0f, isLowLight = isLowLight,
                boxes = boxes, sceneCategory = sceneCategory
            )
        }

        // 4. Too far (object is tiny in frame)
        if (primary.width < minObjectSpan && primary.height < minObjectSpan) {
            clearHoldIfExpired(nowMs)
            return makeResult(
                state = GuidanceState.OBJECT_TOO_FAR,
                prompt = "วัตถุอยู่ไกลไป ขยับกล้องเข้าไปใกล้ขึ้นเล็กน้อย",
                aligned = false, autoCapture = false, pan = stereoPan, vOff = verticalOffset,
                proximity = proximity, holdProgress = 0f, isLowLight = isLowLight,
                boxes = boxes, sceneCategory = sceneCategory
            )
        }

        // 5. Edge clip or off-center guidance (back camera: non-mirrored directions!)
        val offX = abs(dx) > centerToleranceX || clipLeft || clipRight
        val offY = abs(dy) > centerToleranceY || clipTop || clipBottom
        if (offX || offY) {
            clearHoldIfExpired(nowMs)
            val (state, prompt) = when {
                clipLeft -> GuidanceState.MOVE_LEFT to "วัตถุชิดขอบซ้าย ขยับกล้องไปทางซ้าย"
                clipRight -> GuidanceState.MOVE_RIGHT to "วัตถุชิดขอบขวา ขยับกล้องไปทางขวา"
                clipTop -> GuidanceState.MOVE_UP to "วัตถุชิดขอบบน ยกกล้องขึ้น"
                clipBottom -> GuidanceState.MOVE_DOWN to "วัตถุชิดขอบล่าง ลดกล้องลง"
                offX && (!offY || abs(dx) >= abs(dy)) -> {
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
                isLowLight = isLowLight, boxes = boxes, sceneCategory = sceneCategory
            )
        }

        // 6. Angle & Roll Guide:
        // - FOOD mode (enforceFoodAngle = true): enforces 45° food review OR 90° flat-lay top-down angle!
        // - OBJECT mode (enforceFoodAngle = false): FREE natural angle (eye-level 0° to tilted down) — never demands 45° food tilt!
        if (enforceFoodAngle) {
            when (foodAnglePreset) {
                FoodAnglePreset.ANGLE_45 -> {
                    if (backCameraDownwardDeg < angle45MinDeg) {
                        clearHoldIfExpired(nowMs)
                        return makeResult(
                            state = GuidanceState.TILT_DOWN_FOR_FOOD,
                            prompt = "ก้มกล้องลงอีกนิดให้ได้มุมถ่ายอาหาร 45 องศา",
                            aligned = false, autoCapture = false, pan = 0f, vOff = 0.5f,
                            proximity = proximity, holdProgress = 0f, isLowLight = isLowLight,
                            boxes = boxes, sceneCategory = sceneCategory
                        )
                    }
                    if (backCameraDownwardDeg > angle45MaxDeg) {
                        clearHoldIfExpired(nowMs)
                        return makeResult(
                            state = GuidanceState.TILT_UP_FOR_FOOD,
                            prompt = "เงยกล้องขึ้นเล็กน้อยให้ได้มุมเฉียง 45 องศา",
                            aligned = false, autoCapture = false, pan = 0f, vOff = -0.5f,
                            proximity = proximity, holdProgress = 0f, isLowLight = isLowLight,
                            boxes = boxes, sceneCategory = sceneCategory
                        )
                    }
                }
                FoodAnglePreset.TOP_DOWN_90 -> {
                    phoneRollAlertSign = 0
                    if (backCameraDownwardDeg < topDownMinDeg) {
                        clearHoldIfExpired(nowMs)
                        return makeResult(
                            state = GuidanceState.FLATTEN_FOR_TOPDOWN,
                            prompt = "วางมือถือให้ขนานกับพื้นโต๊ะสำหรับมุมท็อป 90 องศา",
                            aligned = false, autoCapture = false, pan = 0f, vOff = 0.6f,
                            proximity = proximity, holdProgress = 0f, isLowLight = isLowLight,
                            boxes = boxes, sceneCategory = sceneCategory
                        )
                    }
                }
            }
        }

        // Guard severe side roll when camera is not flat top-down (applies to both Food 45° and Object mode)
        val isFlatHold = (enforceFoodAngle && foodAnglePreset == FoodAnglePreset.TOP_DOWN_90) || backCameraDownwardDeg >= 70f
        if (!isFlatHold) {
            phoneRollAlertSign = when {
                phoneRollLeftDeg > maxPhoneRollEnterDeg -> +1
                phoneRollLeftDeg < -maxPhoneRollEnterDeg -> -1
                phoneRollAlertSign > 0 && phoneRollLeftDeg > maxPhoneRollExitDeg -> +1
                phoneRollAlertSign < 0 && phoneRollLeftDeg < -maxPhoneRollExitDeg -> -1
                else -> 0
            }
            if (phoneRollAlertSign > 0) {
                clearHoldIfExpired(nowMs)
                return makeResult(
                    state = GuidanceState.PHONE_TILTED_LEFT,
                    prompt = "มือถือเอียงซ้าย ปรับเครื่องให้ตั้งตรง",
                    aligned = false, autoCapture = false, pan = 0f, vOff = 0f,
                    proximity = proximity, holdProgress = 0f, isLowLight = isLowLight,
                    boxes = boxes, sceneCategory = sceneCategory
                )
            }
            if (phoneRollAlertSign < 0) {
                clearHoldIfExpired(nowMs)
                return makeResult(
                    state = GuidanceState.PHONE_TILTED_RIGHT,
                    prompt = "มือถือเอียงขวา ปรับเครื่องให้ตั้งตรง",
                    aligned = false, autoCapture = false, pan = 0f, vOff = 0f,
                    proximity = proximity, holdProgress = 0f, isLowLight = isLowLight,
                    boxes = boxes, sceneCategory = sceneCategory
                )
            }
        } else {
            phoneRollAlertSign = 0
        }

        // 7. Object is framed cleanly at the right angle!
        if (captureMode == CaptureMode.MANUAL) {
            alignedSinceMs = null
            return makeResult(
                state = GuidanceState.OBJECT_ALIGNED_MANUAL_READY,
                prompt = "จัดกรอบวัตถุตรงสวยงามแล้ว กดปุ่มถ่ายรูปได้เลย",
                aligned = true, autoCapture = false, pan = 0f, vOff = 0f,
                proximity = 1f, holdProgress = 1f, isLowLight = isLowLight,
                boxes = boxes, sceneCategory = sceneCategory
            )
        }

        if (nowMs < cooldownUntilMs) {
            return makeResult(
                state = GuidanceState.ALIGNED_HOLDING,
                prompt = "จัดกรอบวัตถุตรงแล้ว",
                aligned = true, autoCapture = false, pan = 0f, vOff = 0f,
                proximity = 1f, holdProgress = 0f, isLowLight = isLowLight,
                boxes = boxes, sceneCategory = sceneCategory
            )
        }

        if (alignedSinceMs == null) {
            alignedSinceMs = nowMs
        }
        lastAlignedFrameMs = nowMs

        val holdDuration = autoCaptureHoldMs.coerceAtLeast(500L)
        val elapsed = (nowMs - (alignedSinceMs ?: nowMs)).coerceAtLeast(0L)
        val progress = (elapsed.toFloat() / holdDuration.toFloat()).coerceIn(0f, 1f)
        val remainingMs = (holdDuration - elapsed).coerceAtLeast(0L)

        return if (elapsed >= holdDuration) {
            notifyPhotoCaptured(nowMs)
            makeResult(
                state = GuidanceState.AUTO_CAPTURE_NOW,
                prompt = "ตรงแล้ว กำลังถ่ายรูป",
                aligned = true, autoCapture = true, pan = 0f, vOff = 0f,
                proximity = 1f, holdProgress = 1f, countdownNumber = null,
                isLowLight = isLowLight, boxes = boxes, sceneCategory = sceneCategory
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
            makeResult(
                state = GuidanceState.ALIGNED_HOLDING,
                prompt = "จัดกรอบวัตถุตรงแล้ว ถือกล้องนิ่งๆ ($countdownNum)",
                aligned = true, autoCapture = false, pan = 0f, vOff = 0f,
                proximity = 1f, holdProgress = progress, countdownNumber = countdownNum,
                isLowLight = isLowLight, boxes = boxes, sceneCategory = sceneCategory
            )
        }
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
        countdownNumber: Int? = null,
        isLowLight: Boolean,
        boxes: List<UserSpaceBox>,
        sceneCategory: SceneCategory
    ) = FaceGuidanceResult(
        state = state,
        thaiPrompt = prompt,
        isAligned = aligned,
        shouldTriggerAutoCapture = autoCapture,
        stereoPan = pan,
        verticalOffset = vOff,
        centerProximity = proximity,
        holdProgress = holdProgress,
        faceCount = 0,
        countdownNumber = countdownNumber,
        isLowLight = isLowLight,
        userSpaceBoxes = boxes,
        sceneCategory = sceneCategory
    )
}
