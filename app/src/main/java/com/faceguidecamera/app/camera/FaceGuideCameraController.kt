package com.faceguidecamera.app.camera

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.LifecycleOwner
import com.faceguidecamera.app.guidance.NormalizedFace
import com.faceguidecamera.app.guidance.NormalizedObject
import com.faceguidecamera.app.guidance.OfflineObjectClassifier
import com.faceguidecamera.app.guidance.SceneLabel
import com.faceguidecamera.app.settings.FlashModeOption
import com.faceguidecamera.app.settings.FramingPreset
import com.faceguidecamera.app.settings.ShootingSubjectMode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.label.ImageLabeler
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.ObjectDetector
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

data class FrameAnalysis(
    val faces: List<NormalizedFace>,
    val averageLuma: Float,
    val sharpnessScore: Float,
    val objects: List<NormalizedObject> = emptyList(),
    val sceneLabels: List<SceneLabel> = emptyList(),
    val motionDelta: Float = 0f
)

class FaceGuideCameraController(
    private val context: Context,
    private val onFrameAnalyzed: (FrameAnalysis) -> Unit,
    private val onCameraError: (String) -> Unit
) {
    private val analysisExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val isProcessingFrame = AtomicBoolean(false)
    private var cameraProvider: ProcessCameraProvider? = null
    private var activeCamera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private var currentIsFrontCamera: Boolean = true
    private var currentFlashMode: FlashModeOption = FlashModeOption.AUTO
    private var currentFramingPreset: FramingPreset = FramingPreset.HALF_BODY

    @Volatile
    private var currentSubjectMode: ShootingSubjectMode = ShootingSubjectMode.PORTRAIT

    @Volatile
    private var cachedSceneLabels: List<SceneLabel> = emptyList()
    private var frameCounter: Int = 0
    private var prevLumaSignature: FloatArray? = null

    private val faceDetector: FaceDetector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_NONE)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .setMinFaceSize(0.11f)
            .enableTracking()
            .build()
    )

    private val objectDetector: ObjectDetector = ObjectDetection.getClient(
        ObjectDetectorOptions.Builder()
            .setDetectorMode(ObjectDetectorOptions.STREAM_MODE)
            .enableMultipleObjects()
            .enableClassification()
            .build()
    )

    private val imageLabeler: ImageLabeler = ImageLabeling.getClient(
        ImageLabelerOptions.Builder()
            .setConfidenceThreshold(0.55f)
            .build()
    )

    private val offlineObjectClassifier = OfflineObjectClassifier(context)

    fun setSubjectMode(mode: ShootingSubjectMode) {
        currentSubjectMode = mode
        cachedSceneLabels = emptyList()
        prevLumaSignature = null
        applyFramingZoom(currentFramingPreset, mode)
    }

    fun startCamera(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        isFrontCamera: Boolean,
        flashMode: FlashModeOption,
        framingPreset: FramingPreset = FramingPreset.HALF_BODY,
        subjectMode: ShootingSubjectMode = ShootingSubjectMode.PORTRAIT,
        onStarted: () -> Unit
    ) {
        currentIsFrontCamera = isFrontCamera
        currentFlashMode = flashMode
        currentFramingPreset = framingPreset
        currentSubjectMode = subjectMode
        cachedSceneLabels = emptyList()
        prevLumaSignature = null
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            try {
                val provider = providerFuture.get()
                cameraProvider = provider
                bindUseCases(lifecycleOwner, previewView, isFrontCamera, flashMode, framingPreset, subjectMode, provider)
                onStarted()
            } catch (e: Exception) {
                onCameraError("ไม่สามารถเปิดกล้องได้: ${e.localizedMessage ?: "เกิดข้อผิดพลาด"}")
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun applyFramingZoom(
        framingPreset: FramingPreset,
        subjectMode: ShootingSubjectMode = currentSubjectMode
    ) {
        currentFramingPreset = framingPreset
        val cam = activeCamera ?: return
        try {
            val zoomState = cam.cameraInfo.zoomState.value ?: return
            val minZoom = zoomState.minZoomRatio
            val maxZoom = zoomState.maxZoomRatio
            val targetZoom = when (subjectMode) {
                ShootingSubjectMode.LANDSCAPE -> {
                    if (minZoom < 0.98f) minZoom.coerceAtLeast(0.65f) else 1.0f.coerceIn(minZoom, maxZoom)
                }
                ShootingSubjectMode.FOOD, ShootingSubjectMode.OBJECT -> {
                    1.0f.coerceIn(minZoom, maxZoom)
                }
                ShootingSubjectMode.PORTRAIT -> {
                    if (framingPreset == FramingPreset.HALF_BODY && minZoom < 0.98f) {
                        minZoom.coerceAtLeast(0.75f)
                    } else {
                        1.0f.coerceIn(minZoom, maxZoom)
                    }
                }
            }
            cam.cameraControl.setZoomRatio(targetZoom)
        } catch (_: Throwable) {
        }
    }

    fun applyFlashMode(flashMode: FlashModeOption) {
        currentFlashMode = flashMode
        imageCapture?.flashMode = mapFlashMode(flashMode)
        val cam = activeCamera ?: return
        try {
            if (!currentIsFrontCamera && cam.cameraInfo.hasFlashUnit()) {
                cam.cameraControl.enableTorch(flashMode == FlashModeOption.ON)
            } else if (cam.cameraInfo.hasFlashUnit()) {
                cam.cameraControl.enableTorch(false)
            }
        } catch (_: Throwable) {
        }
    }

    private fun bindUseCases(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        isFrontCamera: Boolean,
        flashMode: FlashModeOption,
        framingPreset: FramingPreset,
        subjectMode: ShootingSubjectMode,
        provider: ProcessCameraProvider
    ) {
        val preferredSelector = if (isFrontCamera) {
            CameraSelector.DEFAULT_FRONT_CAMERA
        } else {
            CameraSelector.DEFAULT_BACK_CAMERA
        }

        val selector = when {
            provider.hasCamera(preferredSelector) -> preferredSelector
            provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> CameraSelector.DEFAULT_BACK_CAMERA
            else -> CameraSelector.DEFAULT_FRONT_CAMERA
        }

        val preview = Preview.Builder()
            .build()
            .also { it.surfaceProvider = previewView.surfaceProvider }

        val capture = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setFlashMode(mapFlashMode(flashMode))
            .build()
        imageCapture = capture

        val analysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
            .also {
                it.setAnalyzer(analysisExecutor) { imageProxy ->
                    analyzeFrame(imageProxy)
                }
            }

        provider.unbindAll()
        activeCamera = provider.bindToLifecycle(lifecycleOwner, selector, preview, capture, analysis)
        applyFlashMode(flashMode)
        applyFramingZoom(framingPreset, subjectMode)
    }

    private fun mapFlashMode(option: FlashModeOption): Int = when (option) {
        FlashModeOption.AUTO -> ImageCapture.FLASH_MODE_AUTO
        FlashModeOption.ON -> ImageCapture.FLASH_MODE_ON
        FlashModeOption.OFF -> ImageCapture.FLASH_MODE_OFF
    }

    @OptIn(ExperimentalGetImage::class)
    private fun analyzeFrame(imageProxy: ImageProxy) {
        if (!isProcessingFrame.compareAndSet(false, true)) {
            imageProxy.close()
            return
        }

        val mediaImage = imageProxy.image
        if (mediaImage == null) {
            isProcessingFrame.set(false)
            imageProxy.close()
            return
        }

        val (avgLuma, sharpness, motionDelta) = computeFrameMetrics(imageProxy)
        val rotation = imageProxy.imageInfo.rotationDegrees
        val uprightWidth = if (rotation == 90 || rotation == 270) imageProxy.height else imageProxy.width
        val uprightHeight = if (rotation == 90 || rotation == 270) imageProxy.width else imageProxy.height
        val w = uprightWidth.coerceAtLeast(1).toFloat()
        val h = uprightHeight.coerceAtLeast(1).toFloat()

        val inputImage = InputImage.fromMediaImage(mediaImage, rotation)
        val mode = currentSubjectMode
        frameCounter++

        when (mode) {
            ShootingSubjectMode.PORTRAIT -> {
                faceDetector.process(inputImage)
                    .addOnSuccessListener { faces ->
                        val normalized = faces.map { face ->
                            val box = face.boundingBox
                            NormalizedFace(
                                left = (box.left / w).coerceIn(0f, 1f),
                                top = (box.top / h).coerceIn(0f, 1f),
                                right = (box.right / w).coerceIn(0f, 1f),
                                bottom = (box.bottom / h).coerceIn(0f, 1f),
                                headEulerAngleX = face.headEulerAngleX,
                                headEulerAngleY = face.headEulerAngleY,
                                headEulerAngleZ = face.headEulerAngleZ,
                                smilingProbability = face.smilingProbability,
                                leftEyeOpenProbability = face.leftEyeOpenProbability,
                                rightEyeOpenProbability = face.rightEyeOpenProbability
                            )
                        }
                        onFrameAnalyzed(FrameAnalysis(normalized, avgLuma, sharpness, motionDelta = motionDelta))
                    }
                    .addOnCompleteListener {
                        isProcessingFrame.set(false)
                        imageProxy.close()
                    }
            }

            ShootingSubjectMode.FOOD, ShootingSubjectMode.OBJECT -> {
                objectDetector.process(inputImage)
                    .addOnSuccessListener { detected ->
                        val objs = detected.map { obj ->
                            val box = obj.boundingBox
                            val topLabel = obj.labels.maxByOrNull { it.confidence }
                            NormalizedObject(
                                left = (box.left / w).coerceIn(0f, 1f),
                                top = (box.top / h).coerceIn(0f, 1f),
                                right = (box.right / w).coerceIn(0f, 1f),
                                bottom = (box.bottom / h).coerceIn(0f, 1f),
                                category = topLabel?.text.orEmpty(),
                                confidence = topLabel?.confidence ?: 0f
                            )
                        }
                        if (frameCounter % 6 == 0) {
                            // Use 1,000-class EfficientNet-Lite2 focused on the primary detected object!
                            val primaryObj = objs.filter { it.area >= 0.02f }.maxByOrNull { it.area }
                            val fineLabels = classifyImageProxyWithEfficientNet(imageProxy, rotation, primaryObj)
                            if (fineLabels.isNotEmpty()) {
                                cachedSceneLabels = fineLabels
                                onFrameAnalyzed(
                                    FrameAnalysis(
                                        faces = emptyList(),
                                        averageLuma = avgLuma,
                                        sharpnessScore = sharpness,
                                        objects = objs,
                                        sceneLabels = cachedSceneLabels,
                                        motionDelta = motionDelta
                                    )
                                )
                                isProcessingFrame.set(false)
                                imageProxy.close()
                            } else {
                                imageLabeler.process(inputImage)
                                    .addOnSuccessListener { labels ->
                                        cachedSceneLabels = labels.map { SceneLabel(it.text, it.confidence) }
                                    }
                                    .addOnCompleteListener {
                                        onFrameAnalyzed(
                                            FrameAnalysis(
                                                faces = emptyList(),
                                                averageLuma = avgLuma,
                                                sharpnessScore = sharpness,
                                                objects = objs,
                                                sceneLabels = cachedSceneLabels,
                                                motionDelta = motionDelta
                                            )
                                        )
                                        isProcessingFrame.set(false)
                                        imageProxy.close()
                                    }
                            }
                        } else {
                            onFrameAnalyzed(
                                FrameAnalysis(
                                    faces = emptyList(),
                                    averageLuma = avgLuma,
                                    sharpnessScore = sharpness,
                                    objects = objs,
                                    sceneLabels = cachedSceneLabels,
                                    motionDelta = motionDelta
                                )
                            )
                            isProcessingFrame.set(false)
                            imageProxy.close()
                        }
                    }
                    .addOnFailureListener {
                        isProcessingFrame.set(false)
                        imageProxy.close()
                    }
            }

            ShootingSubjectMode.LANDSCAPE -> {
                if (frameCounter % 4 == 1) {
                    imageLabeler.process(inputImage)
                        .addOnSuccessListener { labels ->
                            cachedSceneLabels = labels.map { SceneLabel(it.text, it.confidence) }
                        }
                        .addOnCompleteListener {
                            onFrameAnalyzed(
                                FrameAnalysis(
                                    faces = emptyList(),
                                    averageLuma = avgLuma,
                                    sharpnessScore = sharpness,
                                    sceneLabels = cachedSceneLabels,
                                    motionDelta = motionDelta
                                )
                            )
                            isProcessingFrame.set(false)
                            imageProxy.close()
                        }
                } else {
                    onFrameAnalyzed(
                        FrameAnalysis(
                            faces = emptyList(),
                            averageLuma = avgLuma,
                            sharpnessScore = sharpness,
                            sceneLabels = cachedSceneLabels,
                            motionDelta = motionDelta
                        )
                    )
                    isProcessingFrame.set(false)
                    imageProxy.close()
                }
            }
        }
    }

    private fun classifyImageProxyWithEfficientNet(
        imageProxy: ImageProxy,
        rotationDegrees: Int,
        focusObject: NormalizedObject?
    ): List<SceneLabel> {
        if (!offlineObjectClassifier.isAvailable) return emptyList()
        var rawBmp: Bitmap? = null
        var uprightBmp: Bitmap? = null
        return try {
            rawBmp = imageProxy.toBitmap()
            uprightBmp = if (rotationDegrees != 0) {
                val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
                Bitmap.createBitmap(rawBmp, 0, 0, rawBmp.width, rawBmp.height, matrix, false)
            } else {
                rawBmp
            }
            offlineObjectClassifier.classifyBitmap(uprightBmp, focusObject)
        } catch (_: Throwable) {
            emptyList()
        } finally {
            if (uprightBmp != null && uprightBmp !== rawBmp && !uprightBmp.isRecycled) {
                uprightBmp.recycle()
            }
            if (rawBmp != null && !rawBmp.isRecycled) {
                rawBmp.recycle()
            }
        }
    }

    /**
     * Ultra-fast subsampled Y-plane brightness, edge-gradient sharpness & frame-to-frame motion delta (< 0.5ms).
     */
    private fun computeFrameMetrics(imageProxy: ImageProxy): Triple<Float, Float, Float> {
        return try {
            val yPlane = imageProxy.planes[0]
            val buffer = yPlane.buffer
            val rowStride = yPlane.rowStride
            val width = imageProxy.width
            val height = imageProxy.height
            if (width <= 8 || height <= 8) return Triple(120f, 18f, 0f)

            val stepX = (width / 24).coerceAtLeast(4)
            val stepY = (height / 24).coerceAtLeast(4)
            var lumaSum = 0L
            var gradSum = 0L
            var sampleCount = 0
            var gradCount = 0

            // Compact 4x4 grid brightness signature for motion detection during Landscape panning
            val sig = FloatArray(16)
            val sigCounts = IntArray(16)

            val limit = buffer.limit()
            var y = stepY
            while (y < height - stepY) {
                val rowOffset = y * rowStride
                val gy = ((y * 4) / height).coerceIn(0, 3)
                var x = stepX
                while (x < width - stepX) {
                    val idx = rowOffset + x
                    val nextIdx = idx + stepX
                    if (nextIdx < limit) {
                        val p1 = buffer.get(idx).toInt() and 0xFF
                        val p2 = buffer.get(nextIdx).toInt() and 0xFF
                        lumaSum += p1
                        gradSum += abs(p1 - p2)
                        sampleCount++
                        gradCount++
                        val gx = ((x * 4) / width).coerceIn(0, 3)
                        val cell = gy * 4 + gx
                        sig[cell] += p1.toFloat()
                        sigCounts[cell]++
                    }
                    x += stepX
                }
                y += stepY
            }
            val avgLuma = if (sampleCount > 0) lumaSum.toFloat() / sampleCount else 120f
            val sharpness = if (gradCount > 0) gradSum.toFloat() / gradCount else 18f

            for (i in 0 until 16) {
                if (sigCounts[i] > 0) sig[i] /= sigCounts[i].toFloat()
            }
            val prev = prevLumaSignature
            var motionDelta = 0f
            if (prev != null && prev.size == 16) {
                var diffSum = 0f
                for (i in 0 until 16) {
                    diffSum += abs(sig[i] - prev[i])
                }
                motionDelta = diffSum / 16f
            }
            prevLumaSignature = sig

            Triple(avgLuma, sharpness, motionDelta)
        } catch (_: Throwable) {
            Triple(120f, 18f, 0f)
        }
    }

    fun takePhoto(
        autoLevelRollDegrees: Float = 0f,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        val capture = imageCapture
        if (capture == null) {
            onError("กล้องยังไม่พร้อมสำหรับการถ่ายภาพ")
            return
        }

        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "FaceGuide_$timestamp.jpg"

        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(
                    MediaStore.Images.Media.RELATIVE_PATH,
                    "${Environment.DIRECTORY_PICTURES}/FaceGuideCamera"
                )
            }
        }

        val metadata = ImageCapture.Metadata().apply {
            isReversedHorizontal = currentIsFrontCamera
        }

        val outputOptions = ImageCapture.OutputFileOptions.Builder(
            context.contentResolver,
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            contentValues
        )
            .setMetadata(metadata)
            .build()

        val mainExecutor = ContextCompat.getMainExecutor(context)
        capture.takePicture(
            outputOptions,
            mainExecutor,
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    val savedUri = outputFileResults.savedUri
                    if (savedUri != null && shouldApplyAutoLevel(autoLevelRollDegrees)) {
                        analysisExecutor.execute {
                            applyAutoLevelHorizon(savedUri, autoLevelRollDegrees)
                            mainExecutor.execute { onSuccess(fileName) }
                        }
                    } else {
                        onSuccess(fileName)
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    onError("ไม่สามารถบันทึกภาพได้: ${exception.localizedMessage ?: "เกิดข้อผิดพลาด"}")
                }
            }
        )
    }

    /**
     * Silently levels mild accidental phone tilt (2.5°..15.5°) right after capture using
     * exact upright EXIF decoding + zero-black-corner inscribed crop scaling.
     */
    private fun applyAutoLevelHorizon(uri: Uri, phoneRollLeftDeg: Float) {
        var source: Bitmap? = null
        var leveled: Bitmap? = null
        try {
            source = decodeUprightBitmapForAutoLevel(uri, maxDimension = 3072) ?: return
            val w = source.width
            val h = source.height
            if (w < 64 || h < 64) return

            val zoom = computeAutoLevelZoomFactor(w, h, phoneRollLeftDeg)
            leveled = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(leveled)
            val cx = w / 2f
            val cy = h / 2f
            val matrix = Matrix().apply {
                postTranslate(-cx, -cy)
                postRotate(-phoneRollLeftDeg)
                postScale(zoom, zoom)
                postTranslate(cx, cy)
            }
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(source, matrix, paint)

            context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                leveled.compress(Bitmap.CompressFormat.JPEG, 94, out)
            }
        } catch (_: Throwable) {
            // Gracefully keep the original saved JPEG if device memory is constrained
        } finally {
            if (leveled != null && !leveled.isRecycled) leveled.recycle()
            if (source != null && !source.isRecycled) source.recycle()
        }
    }

    private fun decodeUprightBitmapForAutoLevel(uri: Uri, maxDimension: Int): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                val src = ImageDecoder.createSource(context.contentResolver, uri)
                return ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val rawW = info.size.width
                    val rawH = info.size.height
                    val longest = max(rawW, rawH)
                    if (longest > maxDimension && longest > 0) {
                        val scale = maxDimension.toFloat() / longest
                        decoder.setTargetSize(
                            (rawW * scale).toInt().coerceAtLeast(1),
                            (rawH * scale).toInt().coerceAtLeast(1)
                        )
                    }
                }
            } catch (_: Throwable) {
            }
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
        val rawW = bounds.outWidth
        val rawH = bounds.outHeight
        if (rawW <= 0 || rawH <= 0) return null

        var sampleSize = 1
        while (max(rawW / sampleSize, rawH / sampleSize) > maxDimension) {
            sampleSize *= 2
        }
        val decoded = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sampleSize })
        } ?: return null

        val orientation = try {
            context.contentResolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (_: Throwable) {
            ExifInterface.ORIENTATION_NORMAL
        }

        val exifMatrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> exifMatrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> exifMatrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                exifMatrix.setRotate(180f)
                exifMatrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                exifMatrix.setRotate(90f)
                exifMatrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> exifMatrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                exifMatrix.setRotate(-90f)
                exifMatrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> exifMatrix.setRotate(270f)
            else -> return decoded
        }

        val upright = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, exifMatrix, true)
        if (upright != decoded) decoded.recycle()
        return upright
    }

    companion object {
        /**
         * Auto-level kicks in silently for mild hand tilt (2.5°..15.5°).
         * Tiny tilt (< 2.5°) needs no resampling; severe tilt (> 15.5°) is warned live before shutter.
         */
        fun shouldApplyAutoLevel(phoneRollLeftDeg: Float): Boolean {
            val mag = abs(phoneRollLeftDeg)
            return mag in 2.5f..15.5f
        }

        /**
         * Exact minimum zoom factor needed so a canvas rotated by [rollDegrees] has
         * zero black corners while preserving the original aspect ratio.
         */
        fun computeAutoLevelZoomFactor(width: Int, height: Int, rollDegrees: Float): Float {
            if (width <= 0 || height <= 0) return 1f
            val rad = Math.toRadians(abs(rollDegrees).toDouble())
            val c = cos(rad)
            val s = sin(rad)
            val aspect = max(width.toDouble() / height.toDouble(), height.toDouble() / width.toDouble())
            return ((c + aspect * s) * 1.006).toFloat().coerceAtLeast(1f)
        }
    }

    fun release() {
        try {
            activeCamera?.cameraControl?.enableTorch(false)
        } catch (_: Throwable) {
        }
        try {
            cameraProvider?.unbindAll()
        } catch (_: Throwable) {
        }
        try {
            faceDetector.close()
        } catch (_: Throwable) {
        }
        try {
            objectDetector.close()
        } catch (_: Throwable) {
        }
        try {
            imageLabeler.close()
        } catch (_: Throwable) {
        }
        try {
            offlineObjectClassifier.close()
        } catch (_: Throwable) {
        }
        analysisExecutor.shutdown()
    }
}
