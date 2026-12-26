package com.faceguidecamera.app.guidance

import com.faceguidecamera.app.settings.CaptureMode
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil

data class SceneLabel(
    val text: String,
    val confidence: Float
)

/**
 * Offline Thai Scene & Object Classifier mapping 1,000-class ImageNet (EfficientNet-Lite2)
 * and Google ML Kit labels into strictly separated Thai categories:
 * Electronics vs Everyday Objects vs Real Food/Drinks vs Scenery.
 */
object ThaiSceneClassifier {

    private val wordRegex = Regex("[a-z0-9]+")

    private val electronicsPhrases = setOf(
        "microphone", "mike", "loudspeaker", "speaker", "headphone", "headphones", "earphone",
        "laptop", "notebook computer", "desktop computer", "computer keyboard", "keyboard",
        "mouse", "cellular telephone", "cellphone", "smartphone", "mobile phone", "ipod",
        "monitor", "screen", "crt screen", "television", "remote control", "joystick",
        "camera", "reflex camera", "polaroid camera", "tripod", "projector",
        "printer", "modem", "router", "amplifier", "cassette", "cassette player",
        "radio", "cd player", "tape player", "hard disc", "oscilloscope",
        "handheld computer", "space bar", "typewriter keyboard", "switch", "electric switch",
        "electric fan", "vacuum", "hair dryer", "microwave", "toaster", "calculator",
        "electronic", "electronics", "gadget", "computer", "audio", "studio", "power cord", "charger"
    )

    // Strictly real food & beverages (NO tableware/table/empty cup so mics/objects on desks NEVER match food!)
    private val foodPhrases = setOf(
        "food", "fast food", "baked goods", "dish", "meal", "cuisine", "dessert", "snack",
        "pizza", "cheeseburger", "hamburger", "hotdog", "sandwich", "meat loaf", "burrito",
        "taco", "carbonara", "spaghetti", "pasta", "noodle", "ramen", "soup", "consomme",
        "broth", "stew", "curry", "rice", "sushi", "salad", "steak", "guacamole", "mashed potato",
        "french loaf", "bagel", "pretzel", "croissant", "donut", "doughnut", "cake", "chocolate",
        "chocolate sauce", "cookie", "muffin", "waffle", "pancake", "ice cream", "ice lolly",
        "trifle", "bakery", "pastry", "bread", "pie", "potpie", "hot pot",
        "fruit", "banana", "orange", "lemon", "apple", "granny smith", "strawberry", "pineapple",
        "mango", "fig", "pomegranate", "grape", "watermelon", "custard apple", "jackfruit",
        "broccoli", "cauliflower", "mushroom", "corn", "bell pepper", "cucumber", "head cabbage",
        "coffee", "espresso", "cappuccino", "latte", "tea", "green tea", "iced tea",
        "milk", "juice", "smoothie", "beverage", "drink", "eggnog", "red wine", "beer", "cocktail",
        "plate of food", "breakfast", "lunch", "dinner", "vegetable"
    )

    private val everydayObjectPhrases = setOf(
        "water bottle", "wine bottle", "beer bottle", "pill bottle", "pop bottle", "bottle",
        "perfume", "lotion", "book", "bookjacket", "notebook", "binder", "envelope",
        "fountain pen", "ballpoint", "pen", "pencil", "pencil box", "wallet", "purse",
        "handbag", "backpack", "suitcase", "briefcase", "umbrella", "sunglass", "sunglasses",
        "analog clock", "wall clock", "digital clock", "digital watch", "watch", "clock",
        "running shoe", "shoe", "sandal", "boot", "hat", "cap", "helmet", "shirt", "jacket",
        "toy", "teddy", "vase", "table lamp", "lamp", "lampshade", "candle", "scissors",
        "comb", "toothbrush", "soap", "towel", "pillow", "chair", "desk", "table", "sofa",
        "mug", "coffee mug", "cup", "pitcher", "teapot", "kettle", "glasses", "padlock",
        "hammer", "screwdriver", "bicycle", "car", "guitar", "violin", "drum", "piano",
        "home good", "fashion good", "tool", "stationery", "cosmetics", "glasses"
    )

    private val waterPhrases = setOf(
        "water", "sea", "ocean", "beach", "lake", "river", "coast", "wave", "pool",
        "shore", "seashore", "lakeside", "waterfall", "sandbar", "promontory", "coral reef"
    )

    private val buildingPhrases = setOf(
        "building", "architecture", "house", "skyscraper", "tower", "city", "street", "road",
        "bridge", "temple", "monument", "roof", "urban", "highway", "palace", "church",
        "castle", "stupa", "mosque", "viaduct", "steel arch bridge", "suspension bridge"
    )

    private val naturePhrases = setOf(
        "sky", "cloud", "tree", "plant", "mountain", "forest", "grass", "flower", "nature",
        "park", "garden", "sunset", "sunrise", "hill", "landscape", "valley", "volcano",
        "alp", "cliff", "daisy", "sunflower", "rose"
    )

    private val indoorPhrases = setOf(
        "room", "interior", "library", "office", "kitchen", "bedroom", "living room",
        "restaurant", "shop", "store", "classroom", "hallway", "ceiling", "floor", "wall",
        "furniture", "bookshop", "barbershop"
    )

    private fun matchesAny(lowerLabel: String, tokens: Set<String>, phrases: Set<String>): Boolean {
        for (p in phrases) {
            if (p.contains(' ')) {
                if (lowerLabel.contains(p)) return true
            } else {
                if (tokens.contains(p)) return true
            }
        }
        return false
    }

    fun classify(labels: List<SceneLabel>): SceneCategory {
        if (labels.isEmpty()) return SceneCategory.UNKNOWN

        var electronicsScore = 0f
        var foodScore = 0f
        var everydayScore = 0f
        var waterScore = 0f
        var buildingScore = 0f
        var natureScore = 0f
        var indoorScore = 0f

        for (label in labels) {
            if (label.confidence < 0.20f) continue
            val lower = label.text.lowercase(Locale.US).trim()
            val tokens = wordRegex.findAll(lower).map { it.value }.toSet()

            when {
                matchesAny(lower, tokens, electronicsPhrases) -> electronicsScore += label.confidence
                matchesAny(lower, tokens, foodPhrases) -> foodScore += label.confidence
                matchesAny(lower, tokens, everydayObjectPhrases) -> everydayScore += label.confidence
                matchesAny(lower, tokens, waterPhrases) -> waterScore += label.confidence
                matchesAny(lower, tokens, buildingPhrases) -> buildingScore += label.confidence
                matchesAny(lower, tokens, naturePhrases) -> natureScore += label.confidence
                matchesAny(lower, tokens, indoorPhrases) -> indoorScore += label.confidence
            }
        }

        // Strict Veto: Electronics (microphone, laptop, phone, keyboard, speaker) ALWAYS wins over accidental food/cup guesses!
        if (electronicsScore >= 0.22f && electronicsScore >= foodScore * 0.65f) {
            return SceneCategory.ELECTRONICS
        }

        // Strict Food gate: must be genuinely food/drink with strong score and beat everyday object/electronics
        if (foodScore >= 0.35f && foodScore > everydayScore * 1.15f && foodScore > electronicsScore) {
            return SceneCategory.FOOD_DRINK
        }

        val best = maxOf(electronicsScore, everydayScore, waterScore, buildingScore, natureScore, indoorScore)
        if (best < 0.28f) return SceneCategory.UNKNOWN

        return when (best) {
            electronicsScore -> SceneCategory.ELECTRONICS
            everydayScore -> SceneCategory.EVERYDAY_OBJECT
            waterScore -> SceneCategory.WATER
            buildingScore -> SceneCategory.BUILDING
            natureScore -> SceneCategory.SKY_NATURE
            else -> SceneCategory.INDOOR
        }
    }
}

/**
 * Pure, unit-testable evaluator for Landscape & Scenery photography for blind users:
 * - Detects finger-over-lens or pointing directly at a blank wall
 * - 2-axis horizon & eye-level pitch guidance (works in BOTH Portrait and Landscape holds!)
 * - Motion stability check so panning doesn't cause blurry photos
 * - Announces high-level Thai scene atmosphere via offline ML Kit Image Labeling
 * - Auto-captures with 3-2-1 countdown when horizon is level and steady
 */
class LandscapeEvaluator(
    private val maxHorizonRollEnterDeg: Float = 12.0f,
    private val maxHorizonRollExitDeg: Float = 8.5f,
    private val maxPitchUpDeg: Float = 16.0f,
    private val maxPitchDownDeg: Float = -16.0f,
    private val maxPanMotionDelta: Float = 18.0f,
    private val jitterGraceMs: Long = 450L,
    private val postCaptureCooldownMs: Long = 5200L,
    private val lowLightThresholdLuma: Float = 38f
) {
    private var alignedSinceMs: Long? = null
    private var lastAlignedFrameMs: Long = 0L
    private var cooldownUntilMs: Long = 0L
    private var horizonRollAlertSign: Int = 0

    fun reset() {
        alignedSinceMs = null
        lastAlignedFrameMs = 0L
        horizonRollAlertSign = 0
    }

    fun notifyPhotoCaptured(nowMs: Long) {
        alignedSinceMs = null
        lastAlignedFrameMs = 0L
        horizonRollAlertSign = 0
        cooldownUntilMs = nowMs + postCaptureCooldownMs
    }

    fun evaluate(
        sceneLabels: List<SceneLabel>,
        lensPitchUpDeg: Float,
        horizonRollDeg: Float,
        isDeviceLandscape: Boolean,
        captureMode: CaptureMode,
        autoCaptureHoldMs: Long,
        nowMs: Long,
        averageLuma: Float = 120f,
        sharpnessScore: Float = 16f,
        motionDelta: Float = 0f
    ): FaceGuidanceResult {
        val isLowLight = averageLuma < lowLightThresholdLuma
        val scene = ThaiSceneClassifier.classify(sceneLabels)

        // 1. Finger over lens, pitch black, or blank close wall obstruction
        if ((averageLuma < 22f && sharpnessScore < 3.5f) || sharpnessScore < 2.2f) {
            clearHoldIfExpired(nowMs)
            return FaceGuidanceResult(
                state = GuidanceState.LENS_BLOCKED,
                thaiPrompt = "อาจมีสิ่งกีดขวางบังเลนส์หรือหันชนผนัง ลองขยับหามุมเปิดโล่ง",
                isAligned = false,
                shouldTriggerAutoCapture = false,
                stereoPan = 0f,
                verticalOffset = 0f,
                centerProximity = 0f,
                holdProgress = 0f,
                isLowLight = isLowLight,
                sceneCategory = scene,
                horizonRollDegrees = horizonRollDeg
            )
        }

        // 2. Horizon roll guard with hysteresis (mild < 12° tilt is auto-leveled on save!)
        horizonRollAlertSign = when {
            horizonRollDeg > maxHorizonRollEnterDeg -> +1
            horizonRollDeg < -maxHorizonRollEnterDeg -> -1
            horizonRollAlertSign > 0 && horizonRollDeg > maxHorizonRollExitDeg -> +1
            horizonRollAlertSign < 0 && horizonRollDeg < -maxHorizonRollExitDeg -> -1
            else -> 0
        }
        val proximity = (1f - (abs(horizonRollDeg) / 25f + abs(lensPitchUpDeg) / 35f) * 0.5f).coerceIn(0f, 1f)

        if (horizonRollAlertSign > 0) {
            clearHoldIfExpired(nowMs)
            return makeResult(
                state = GuidanceState.PHONE_TILTED_LEFT,
                prompt = "มือถือเอียงซ้าย ปรับระดับน้ำให้ตรง",
                aligned = false, autoCapture = false, vOff = 0f, proximity = proximity,
                holdProgress = 0f, isLowLight = isLowLight, scene = scene, rollDeg = horizonRollDeg
            )
        }
        if (horizonRollAlertSign < 0) {
            clearHoldIfExpired(nowMs)
            return makeResult(
                state = GuidanceState.PHONE_TILTED_RIGHT,
                prompt = "มือถือเอียงขวา ปรับระดับน้ำให้ตรง",
                aligned = false, autoCapture = false, vOff = 0f, proximity = proximity,
                holdProgress = 0f, isLowLight = isLowLight, scene = scene, rollDeg = horizonRollDeg
            )
        }

        // 3. Eye-level pitch guard (never point only at sky or only at asphalt ground)
        if (lensPitchUpDeg > maxPitchUpDeg) {
            clearHoldIfExpired(nowMs)
            return makeResult(
                state = GuidanceState.LANDSCAPE_TOO_HIGH,
                prompt = "กล้องเงยขึ้นฟ้ามากเกินไป ลดมุมกล้องลงระดับสายตา",
                aligned = false, autoCapture = false, vOff = -0.6f, proximity = proximity,
                holdProgress = 0f, isLowLight = isLowLight, scene = scene, rollDeg = horizonRollDeg
            )
        }
        if (lensPitchUpDeg < maxPitchDownDeg) {
            clearHoldIfExpired(nowMs)
            return makeResult(
                state = GuidanceState.LANDSCAPE_TOO_LOW,
                prompt = "กล้องก้มลงพื้นมากเกินไป ยกมุมกล้องขึ้นระดับสายตา",
                aligned = false, autoCapture = false, vOff = 0.6f, proximity = proximity,
                holdProgress = 0f, isLowLight = isLowLight, scene = scene, rollDeg = horizonRollDeg
            )
        }

        // 4. Panning/motion check so user can sweep the camera freely until they pause on a view
        if (motionDelta > maxPanMotionDelta) {
            clearHoldIfExpired(nowMs)
            return makeResult(
                state = GuidanceState.LANDSCAPE_HOLD_STILL,
                prompt = "ถือกล้องให้นิ่งสักครู่ กำลังวัดระดับน้ำและโฟกัสวิว",
                aligned = false, autoCapture = false, vOff = 0f, proximity = proximity,
                holdProgress = 0f, isLowLight = isLowLight, scene = scene, rollDeg = horizonRollDeg
            )
        }

        val orientText = if (isDeviceLandscape) "แนวนอน" else "แนวตั้ง"
        val scenePrefix = if (scene != SceneCategory.UNKNOWN) "${scene.thaiLabel} • " else ""

        // 5. Level, steady, clear scenery!
        if (captureMode == CaptureMode.MANUAL) {
            alignedSinceMs = null
            return makeResult(
                state = GuidanceState.LANDSCAPE_ALIGNED_MANUAL_READY,
                prompt = "${scenePrefix}ระดับน้ำตรง ($orientText) กดปุ่มถ่ายรูปได้เลย",
                aligned = true, autoCapture = false, vOff = 0f, proximity = 1f,
                holdProgress = 1f, isLowLight = isLowLight, scene = scene, rollDeg = horizonRollDeg
            )
        }

        if (nowMs < cooldownUntilMs) {
            return makeResult(
                state = GuidanceState.ALIGNED_HOLDING,
                prompt = "${scenePrefix}ระดับน้ำตรงแล้ว ($orientText)",
                aligned = true, autoCapture = false, vOff = 0f, proximity = 1f,
                holdProgress = 0f, isLowLight = isLowLight, scene = scene, rollDeg = horizonRollDeg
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
                prompt = "ตรงแล้ว กำลังถ่ายรูปวิว",
                aligned = true, autoCapture = true, vOff = 0f, proximity = 1f,
                holdProgress = 1f, countdownNumber = null, isLowLight = isLowLight,
                scene = scene, rollDeg = horizonRollDeg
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
                prompt = "${scenePrefix}ระดับน้ำตรง ($orientText) ถือกล้องนิ่งๆ ($countdownNum)",
                aligned = true, autoCapture = false, vOff = 0f, proximity = 1f,
                holdProgress = progress, countdownNumber = countdownNum, isLowLight = isLowLight,
                scene = scene, rollDeg = horizonRollDeg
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
        vOff: Float,
        proximity: Float,
        holdProgress: Float,
        countdownNumber: Int? = null,
        isLowLight: Boolean,
        scene: SceneCategory,
        rollDeg: Float
    ) = FaceGuidanceResult(
        state = state,
        thaiPrompt = prompt,
        isAligned = aligned,
        shouldTriggerAutoCapture = autoCapture,
        stereoPan = 0f,
        verticalOffset = vOff,
        centerProximity = proximity,
        holdProgress = holdProgress,
        faceCount = 0,
        countdownNumber = countdownNumber,
        isLowLight = isLowLight,
        sceneCategory = scene,
        horizonRollDegrees = rollDeg
    )
}
