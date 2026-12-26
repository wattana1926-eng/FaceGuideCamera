package com.faceguidecamera.app.guidance

import com.faceguidecamera.app.settings.CaptureMode
import com.faceguidecamera.app.settings.FoodAnglePreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ObjectAndLandscapeEvaluatorTest {

    @Test
    fun objectFoodGuidesCenteringEdgeSafetyAnd45DegAngle() {
        val evaluator = ObjectFoodEvaluator()

        // No food in FOOD mode -> NO_FOOD
        val emptyRes = evaluator.evaluate(
            objects = emptyList(),
            foodAnglePreset = FoodAnglePreset.ANGLE_45,
            backCameraDownwardDeg = 45f,
            phoneRollLeftDeg = 0f,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 3000L,
            nowMs = 1000L,
            enforceFoodAngle = true
        )
        assertEquals(GuidanceState.NO_FOOD, emptyRes.state)

        // Plate clipped on left edge -> MOVE_LEFT with negative stereo pan
        val leftPlate = NormalizedObject(left = 0.01f, top = 0.25f, right = 0.50f, bottom = 0.75f, category = "Food")
        val leftRes = evaluator.evaluate(
            objects = listOf(leftPlate),
            foodAnglePreset = FoodAnglePreset.ANGLE_45,
            backCameraDownwardDeg = 45f,
            phoneRollLeftDeg = 0f,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 3000L,
            nowMs = 1500L
        )
        assertEquals(GuidanceState.MOVE_LEFT, leftRes.state)
        assertTrue(leftRes.stereoPan < -0.2f)

        // Centered dish but phone held vertical (10°) -> prompts TILT_DOWN_FOR_FOOD
        val centeredDish = NormalizedObject(left = 0.24f, top = 0.24f, right = 0.76f, bottom = 0.76f, category = "Food")
        val verticalRes = evaluator.evaluate(
            objects = listOf(centeredDish),
            foodAnglePreset = FoodAnglePreset.ANGLE_45,
            backCameraDownwardDeg = 10f,
            phoneRollLeftDeg = 0f,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 3000L,
            nowMs = 2000L
        )
        assertEquals(GuidanceState.TILT_DOWN_FOR_FOOD, verticalRes.state)

        // Centered dish at 45° -> ALIGNED_HOLDING with 3-2-1 countdown & auto-capture!
        val holdStart = evaluator.evaluate(
            objects = listOf(centeredDish),
            foodAnglePreset = FoodAnglePreset.ANGLE_45,
            backCameraDownwardDeg = 46f,
            phoneRollLeftDeg = 2f,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 3000L,
            nowMs = 3000L
        )
        assertEquals(GuidanceState.ALIGNED_HOLDING, holdStart.state)
        assertEquals(3, holdStart.countdownNumber)

        val snap = evaluator.evaluate(
            objects = listOf(centeredDish),
            foodAnglePreset = FoodAnglePreset.ANGLE_45,
            backCameraDownwardDeg = 46f,
            phoneRollLeftDeg = 2f,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 3000L,
            nowMs = 6100L
        )
        assertEquals(GuidanceState.AUTO_CAPTURE_NOW, snap.state)
        assertTrue(snap.shouldTriggerAutoCapture)
    }

    @Test
    fun objectFoodTopDown90GuidesFlatLay() {
        val evaluator = ObjectFoodEvaluator()
        val dish = NormalizedObject(left = 0.25f, top = 0.25f, right = 0.75f, bottom = 0.75f)

        // 45° is not flat enough for TOP_DOWN_90
        val angled = evaluator.evaluate(
            objects = listOf(dish),
            foodAnglePreset = FoodAnglePreset.TOP_DOWN_90,
            backCameraDownwardDeg = 48f,
            phoneRollLeftDeg = 0f,
            captureMode = CaptureMode.MANUAL,
            autoCaptureHoldMs = 3000L,
            nowMs = 1000L
        )
        assertEquals(GuidanceState.FLATTEN_FOR_TOPDOWN, angled.state)

        // 82° flat parallel to table -> OBJECT_ALIGNED_MANUAL_READY
        val flat = evaluator.evaluate(
            objects = listOf(dish),
            foodAnglePreset = FoodAnglePreset.TOP_DOWN_90,
            backCameraDownwardDeg = 82f,
            phoneRollLeftDeg = 20f, // roll ignored when flat top-down!
            captureMode = CaptureMode.MANUAL,
            autoCaptureHoldMs = 3000L,
            nowMs = 1500L
        )
        assertEquals(GuidanceState.OBJECT_ALIGNED_MANUAL_READY, flat.state)
        assertTrue(flat.isAligned)
    }

    @Test
    fun objectModeDoesNotDemand45DegFoodTiltForEyeLevelItemsLikeMicrophone() {
        val evaluator = ObjectFoodEvaluator()
        val mic = NormalizedObject(left = 0.25f, top = 0.22f, right = 0.75f, bottom = 0.78f)

        // Held straight ahead (5°) in OBJECT mode (enforceFoodAngle = false) MUST align immediately!
        val straightAhead = evaluator.evaluate(
            objects = listOf(mic),
            foodAnglePreset = FoodAnglePreset.ANGLE_45,
            backCameraDownwardDeg = 5f,
            phoneRollLeftDeg = 2f,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 3000L,
            nowMs = 1000L,
            sceneCategory = SceneCategory.ELECTRONICS,
            enforceFoodAngle = false
        )
        assertEquals(GuidanceState.ALIGNED_HOLDING, straightAhead.state)
        assertTrue(straightAhead.isAligned)
        assertEquals(3, straightAhead.countdownNumber)

        // No object in OBJECT mode -> NO_OBJECT (NOT NO_FOOD!)
        val emptyObj = evaluator.evaluate(
            objects = emptyList(),
            foodAnglePreset = FoodAnglePreset.ANGLE_45,
            backCameraDownwardDeg = 5f,
            phoneRollLeftDeg = 0f,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 3000L,
            nowMs = 2000L,
            enforceFoodAngle = false
        )
        assertEquals(GuidanceState.NO_OBJECT, emptyObj.state)
    }

    @Test
    fun landscapeGuardsObstructionHorizonPitchMotionAndClassifiesScene() {
        val evaluator = LandscapeEvaluator()
        val skyLabels = listOf(SceneLabel("Sky", 0.92f), SceneLabel("Tree", 0.85f))

        // Finger over lens (dark & flat sharpness) -> LENS_BLOCKED
        val blocked = evaluator.evaluate(
            sceneLabels = emptyList(),
            lensPitchUpDeg = 0f,
            horizonRollDeg = 0f,
            isDeviceLandscape = true,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 3000L,
            nowMs = 1000L,
            averageLuma = 12f,
            sharpnessScore = 1.5f
        )
        assertEquals(GuidanceState.LENS_BLOCKED, blocked.state)

        // Tilted horizon +15° -> PHONE_TILTED_LEFT
        val tilted = evaluator.evaluate(
            sceneLabels = skyLabels,
            lensPitchUpDeg = 0f,
            horizonRollDeg = 15f,
            isDeviceLandscape = true,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 3000L,
            nowMs = 1500L
        )
        assertEquals(GuidanceState.PHONE_TILTED_LEFT, tilted.state)

        // Pointed too high at sky (+22°) -> LANDSCAPE_TOO_HIGH
        val tooHigh = evaluator.evaluate(
            sceneLabels = skyLabels,
            lensPitchUpDeg = 22f,
            horizonRollDeg = 2f,
            isDeviceLandscape = true,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 3000L,
            nowMs = 2000L
        )
        assertEquals(GuidanceState.LANDSCAPE_TOO_HIGH, tooHigh.state)

        // Panning rapidly -> LANDSCAPE_HOLD_STILL
        val panning = evaluator.evaluate(
            sceneLabels = skyLabels,
            lensPitchUpDeg = 2f,
            horizonRollDeg = 2f,
            isDeviceLandscape = true,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 3000L,
            nowMs = 2500L,
            motionDelta = 26f
        )
        assertEquals(GuidanceState.LANDSCAPE_HOLD_STILL, panning.state)
        assertFalse(panning.isAligned)

        // Level, eye-level, steady -> ALIGNED_HOLDING with SKY_NATURE scene!
        val aligned = evaluator.evaluate(
            sceneLabels = skyLabels,
            lensPitchUpDeg = 2f,
            horizonRollDeg = 3f,
            isDeviceLandscape = true,
            captureMode = CaptureMode.AUTO,
            autoCaptureHoldMs = 3000L,
            nowMs = 3000L,
            motionDelta = 2f
        )
        assertEquals(GuidanceState.ALIGNED_HOLDING, aligned.state)
        assertEquals(SceneCategory.SKY_NATURE, aligned.sceneCategory)
        assertEquals(3, aligned.countdownNumber)
    }

    @Test
    fun thaiSceneClassifierSeparatesMicrophoneAndObjectsFromFoodCleanly() {
        // Real-world regression test: desktop microphone on a table must NEVER be classified as food!
        assertEquals(
            SceneCategory.ELECTRONICS,
            ThaiSceneClassifier.classify(
                listOf(
                    SceneLabel("microphone", 0.42f),
                    SceneLabel("tableware", 0.50f),
                    SceneLabel("desk", 0.55f)
                )
            )
        )
        assertEquals(
            SceneCategory.ELECTRONICS,
            ThaiSceneClassifier.classify(listOf(SceneLabel("computer keyboard", 0.48f), SceneLabel("mouse", 0.30f)))
        )
        // Word-boundary check: "steam" / "tableware" must NOT accidentally match "tea" / food!
        assertFalse(
            ThaiSceneClassifier.classify(listOf(SceneLabel("steam", 0.90f), SceneLabel("tableware", 0.85f))) == SceneCategory.FOOD_DRINK
        )
        assertEquals(
            SceneCategory.EVERYDAY_OBJECT,
            ThaiSceneClassifier.classify(listOf(SceneLabel("water bottle", 0.55f), SceneLabel("sunglasses", 0.35f)))
        )
        assertEquals(SceneCategory.FOOD_DRINK, ThaiSceneClassifier.classify(listOf(SceneLabel("pizza", 0.62f))))
        assertEquals(SceneCategory.FOOD_DRINK, ThaiSceneClassifier.classify(listOf(SceneLabel("coffee", 0.88f))))
        assertEquals(SceneCategory.WATER, ThaiSceneClassifier.classify(listOf(SceneLabel("Beach", 0.9f))))
        assertEquals(SceneCategory.BUILDING, ThaiSceneClassifier.classify(listOf(SceneLabel("Skyscraper", 0.85f))))
        assertEquals(SceneCategory.INDOOR, ThaiSceneClassifier.classify(listOf(SceneLabel("Furniture", 0.82f))))
        assertEquals(SceneCategory.UNKNOWN, ThaiSceneClassifier.classify(listOf(SceneLabel("Sky", 0.15f))))
    }
}
