package com.faceguidecamera.app.guidance

import android.content.Context
import android.graphics.Bitmap
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.imageclassifier.ImageClassifier
import kotlin.math.roundToInt

/**
 * Offline 1,000-class ImageNet classifier powered by Google MediaPipe EfficientNet-Lite2 (int8).
 * Accurately distinguishes microphones, laptops, keyboards, phones, bottles, books, and everyday
 * objects from real food & drinks — 100% offline, zero API tokens!
 */
class OfflineObjectClassifier(context: Context) {

    private var classifier: ImageClassifier? = null
    private val lock = Any()

    init {
        try {
            val baseOptions = BaseOptions.builder()
                .setModelAssetPath(MODEL_ASSET_PATH)
                .build()
            val options = ImageClassifier.ImageClassifierOptions.builder()
                .setBaseOptions(baseOptions)
                .setRunningMode(RunningMode.IMAGE)
                .setMaxResults(6)
                .setScoreThreshold(0.18f)
                .build()
            classifier = ImageClassifier.createFromOptions(context.applicationContext, options)
        } catch (_: Throwable) {
            classifier = null
        }
    }

    val isAvailable: Boolean
        get() = classifier != null

    /**
     * Classifies a bitmap (or optionally crops around the detected primary object with 15% padding
     * so background desk/table clutter doesn't confuse the 1,000-class model).
     */
    fun classifyBitmap(bitmap: Bitmap, focusObject: NormalizedObject? = null): List<SceneLabel> {
        val activeClassifier = synchronized(lock) { classifier } ?: return emptyList()
        var cropped: Bitmap? = null
        return try {
            val target = if (focusObject != null && focusObject.width >= 0.12f && focusObject.height >= 0.12f) {
                val padX = focusObject.width * 0.15f
                val padY = focusObject.height * 0.15f
                val left = ((focusObject.left - padX).coerceIn(0f, 0.9f) * bitmap.width).roundToInt()
                val top = ((focusObject.top - padY).coerceIn(0f, 0.9f) * bitmap.height).roundToInt()
                val right = ((focusObject.right + padX).coerceIn(0.1f, 1f) * bitmap.width).roundToInt()
                val bottom = ((focusObject.bottom + padY).coerceIn(0.1f, 1f) * bitmap.height).roundToInt()
                val cw = (right - left).coerceAtLeast(16)
                val ch = (bottom - top).coerceAtLeast(16)
                if (left + cw <= bitmap.width && top + ch <= bitmap.height) {
                    cropped = Bitmap.createBitmap(bitmap, left, top, cw, ch)
                    cropped!!
                } else {
                    bitmap
                }
            } else {
                bitmap
            }

            val mpImage = BitmapImageBuilder(target).build()
            val result = synchronized(lock) {
                classifier?.classify(mpImage)
            } ?: return emptyList()

            val categories = result.classificationResult().classifications().firstOrNull()?.categories()
                ?: return emptyList()
            categories.mapNotNull { cat ->
                val name = cat.categoryName()?.trim().orEmpty()
                if (name.isEmpty()) null else SceneLabel(name, cat.score())
            }
        } catch (_: Throwable) {
            emptyList()
        } finally {
            if (cropped != null && !cropped!!.isRecycled) {
                cropped!!.recycle()
            }
        }
    }

    fun close() {
        synchronized(lock) {
            try {
                classifier?.close()
            } catch (_: Throwable) {
            }
            classifier = null
        }
    }

    companion object {
        const val MODEL_ASSET_PATH = "efficientnet_lite2.tflite"
    }
}
