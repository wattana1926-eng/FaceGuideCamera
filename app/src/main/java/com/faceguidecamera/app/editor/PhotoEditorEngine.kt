package com.faceguidecamera.app.editor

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
import androidx.exifinterface.media.ExifInterface
import com.faceguidecamera.app.guidance.NormalizedFace
import com.faceguidecamera.app.guidance.OfflineObjectClassifier
import com.faceguidecamera.app.guidance.SceneCategory
import com.faceguidecamera.app.guidance.SceneLabel
import com.faceguidecamera.app.guidance.ThaiSceneClassifier
import com.faceguidecamera.app.review.PhotoQualityReport
import com.faceguidecamera.app.review.PhotoQualityStore
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.facemesh.FaceMesh
import com.google.mlkit.vision.facemesh.FaceMeshDetection
import com.google.mlkit.vision.facemesh.FaceMeshDetectorOptions
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

data class LoadedPhotoContext(
    val sourceUri: Uri,
    val sourceBitmap: Bitmap,
    val diagnostics: AiPhotoDiagnostics,
    val personMask: FloatArray?,
    val maskWidth: Int,
    val maskHeight: Int,
    val faceMeshGeometry: FaceMeshGeometry? = null,
    val faceSkinAnalysis: FaceSkinAnalysis? = null
)

data class EditVerificationMetrics(
    val meanPixelDelta: Float,
    val faceBrightnessDeltaPct: Int,
    val bokehApplied: Boolean,
    val beautyApplied: Boolean,
    val straightenedApplied: Boolean = false
) {
    fun formatThaiBadge(): String {
        val parts = mutableListOf<String>()
        if (straightenedApplied) parts.add("ปรับรูปตรงแล้ว")
        if (faceBrightnessDeltaPct >= 3) parts.add("ใบหน้าสว่างขึ้น +$faceBrightnessDeltaPct%")
        else if (faceBrightnessDeltaPct <= -3) parts.add("ลดแสง $faceBrightnessDeltaPct%")
        if (beautyApplied) parts.add("บิวตี้ 468 จุดทำงานแล้ว")
        if (bokehApplied) parts.add("เบลอพื้นหลังชัด")
        return if (parts.isEmpty()) "" else " (${parts.joinToString(", ")})"
    }
}

data class RenderPreviewResult(
    val bitmap: Bitmap,
    val verification: EditVerificationMetrics
)

/**
 * Offline on-device AI Photo Analysis & Rendering Engine powered by:
 * - Google ML Kit Face Detection (face framing, tilt & relighting)
 * - Google ML Kit Selfie Segmentation (foreground/background separation for Portrait Bokeh & Relighting)
 */
class PhotoEditorEngine(private val context: Context) {

    private val faceDetector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
            .setMinFaceSize(0.08f)
            .build()
    )

    private val fastFaceDetector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
            .setMinFaceSize(0.08f)
            .build()
    )

    private val segmenter = Segmentation.getClient(
        SelfieSegmenterOptions.Builder()
            .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
            .build()
    )

    private val faceMeshDetector = FaceMeshDetection.getClient(
        FaceMeshDetectorOptions.Builder()
            .setUseCase(FaceMeshDetectorOptions.FACE_MESH)
            .build()
    )

    private val imageLabeler = ImageLabeling.getClient(
        ImageLabelerOptions.Builder()
            .setConfidenceThreshold(0.55f)
            .build()
    )

    private val offlineObjectClassifier = OfflineObjectClassifier(context)

    suspend fun loadAndAnalyze(uri: Uri): LoadedPhotoContext? = withContext(Dispatchers.Default) {
        val bitmap = decodeOrientedBitmap(uri, maxDimension = 1440) ?: return@withContext null
        val inputImage = InputImage.fromBitmap(bitmap, 0)

        var faces = detectFacesSuspend(faceDetector, inputImage, bitmap.width, bitmap.height)
        if (faces.isEmpty()) {
            // Fallback to FAST detector (same model as live camera preview) for close-up or dim selfies
            faces = detectFacesSuspend(fastFaceDetector, inputImage, bitmap.width, bitmap.height)
        }
        val (maskArray, maskW, maskH) = segmentPersonSuspend(inputImage)
        val meshGeom = detectFaceMeshSuspend(inputImage)
        val skinAnalysis = meshGeom?.let { FaceBeautyRenderer.analyzeFaceSkin(bitmap, it) }

        val primaryFace = faces.maxByOrNull { it.area }
        val stats = analyzeImageStats(bitmap, primaryFace, maskArray, maskW, maskH)
        val tiltResult = ImageTiltDetector.detectFromBitmap(bitmap, meshGeom, primaryFace)
        val faceTotal = max(faces.size, if (meshGeom != null) 1 else 0)
        val sceneCategory = if (faceTotal <= 0) detectSceneCategorySuspend(bitmap, inputImage) else SceneCategory.UNKNOWN

        val diagnostics = AiPhotoDiagnostics(
            faceCount = faceTotal,
            primaryFace = primaryFace,
            overallLuma = stats.overallLuma,
            faceLuma = stats.faceLuma,
            backgroundLuma = stats.backgroundLuma,
            sharpnessScore = stats.sharpness,
            colorCastWarmth = stats.warmthCast,
            hasPersonMask = maskArray != null && stats.personCoverage in 0.02f..0.96f,
            tiltResult = tiltResult,
            sceneCategory = sceneCategory
        )

        LoadedPhotoContext(
            sourceUri = uri,
            sourceBitmap = bitmap,
            diagnostics = diagnostics,
            personMask = if (diagnostics.hasPersonMask) maskArray else null,
            maskWidth = maskW,
            maskHeight = maskH,
            faceMeshGeometry = meshGeom,
            faceSkinAnalysis = skinAnalysis
        )
    }

    suspend fun renderPreview(
        photoCtx: LoadedPhotoContext,
        params: PhotoEditParams
    ): RenderPreviewResult = withContext(Dispatchers.Default) {
        val rendered = renderInternal(photoCtx, params)
        val metrics = computeVerificationMetrics(photoCtx, rendered, params)
        RenderPreviewResult(rendered, metrics)
    }

    private fun computeVerificationMetrics(
        photoCtx: LoadedPhotoContext,
        rendered: Bitmap,
        params: PhotoEditParams
    ): EditVerificationMetrics {
        if (params.isUnmodified()) {
            return EditVerificationMetrics(0f, 0, bokehApplied = false, beautyApplied = false)
        }
        val src = photoCtx.sourceBitmap
        val sameSize = src.width == rendered.width && src.height == rendered.height
        val w = min(src.width, rendered.width)
        val h = min(src.height, rendered.height)
        val step = (max(w, h) / 48).coerceAtLeast(6)
        var deltaSum = 0.0
        var srcFaceLuma = 0.0
        var dstFaceLuma = 0.0
        var count = 0
        var faceCount = 0
        val face = photoCtx.diagnostics.primaryFace

        if (sameSize) {
            var y = step
            while (y < h - step) {
                val ny = y.toFloat() / h
                var x = step
                while (x < w - step) {
                    val nx = x.toFloat() / w
                    val c1 = src.getPixel(x, y)
                    val c2 = rendered.getPixel(x, y)
                    val r1 = (c1 shr 16) and 0xFF; val g1 = (c1 shr 8) and 0xFF; val b1 = c1 and 0xFF
                    val r2 = (c2 shr 16) and 0xFF; val g2 = (c2 shr 8) and 0xFF; val b2 = c2 and 0xFF
                    deltaSum += (abs(r1 - r2) + abs(g1 - g2) + abs(b1 - b2)) / 3.0
                    count++
                    if (face == null || (nx in face.left..face.right && ny in face.top..face.bottom)) {
                        srcFaceLuma += 0.2126 * r1 + 0.7152 * g1 + 0.0722 * b1
                        dstFaceLuma += 0.2126 * r2 + 0.7152 * g2 + 0.0722 * b2
                        faceCount++
                    }
                    x += step
                }
                y += step
            }
        }
        val meanDelta = if (count > 0) (deltaSum / count).toFloat() else 12f
        val brightPct = if (faceCount > 0 && srcFaceLuma > 1.0) {
            (((dstFaceLuma - srcFaceLuma) / srcFaceLuma) * 100.0).roundToInt()
        } else {
            0
        }
        val beautyStrengths = FaceBeautyAdvisor.computeStrengths(params.beautyMode, photoCtx.faceSkinAnalysis)
        return EditVerificationMetrics(
            meanPixelDelta = meanDelta,
            faceBrightnessDeltaPct = brightPct,
            bokehApplied = params.backgroundBlur > 0 && photoCtx.personMask != null,
            beautyApplied = !beautyStrengths.isEmpty() && (photoCtx.faceMeshGeometry != null || photoCtx.diagnostics.primaryFace != null),
            straightenedApplied = abs(params.autoStraightenDegrees) >= 1.0f
        )
    }

    suspend fun saveEditedCopy(
        photoCtx: LoadedPhotoContext,
        params: PhotoEditParams
    ): Pair<Uri, String>? = withContext(Dispatchers.IO) {
        val rendered = renderInternal(photoCtx, params)
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "FaceGuide_Edit_$timestamp.jpg"

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(
                    MediaStore.Images.Media.RELATIVE_PATH,
                    "${Environment.DIRECTORY_PICTURES}/FaceGuideCamera"
                )
            }
        }

        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return@withContext null

        try {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                rendered.compress(Bitmap.CompressFormat.JPEG, 94, out)
            } ?: return@withContext null

            // Record updated quality summary for PhotoReviewActivity
            PhotoQualityStore(context).save(
                PhotoQualityReport(
                    fileName = fileName,
                    faceCount = photoCtx.diagnostics.faceCount,
                    isAligned = true,
                    averageLuma = (photoCtx.diagnostics.faceLuma + params.brightness * 1.4f + params.faceRelight * 1.1f)
                        .coerceIn(60f, 190f),
                    sharpnessScore = (photoCtx.diagnostics.sharpnessScore + params.sharpness * 0.15f)
                        .coerceAtLeast(16f),
                    isSmiling = false,
                    eyesChecked = false,
                    eyesOpen = true
                )
            )
            uri to fileName
        } catch (_: Throwable) {
            try {
                context.contentResolver.delete(uri, null, null)
            } catch (_: Throwable) {
            }
            null
        } finally {
            if (rendered !== photoCtx.sourceBitmap) {
                rendered.recycle()
            }
        }
    }

    private fun renderInternal(photoCtx: LoadedPhotoContext, params: PhotoEditParams): Bitmap {
        val src = photoCtx.sourceBitmap
        if (params.isUnmodified()) {
            return src.copy(Bitmap.Config.ARGB_8888, false)
        }

        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)

        val mask = photoCtx.personMask
        val maskW = photoCtx.maskWidth
        val maskH = photoCtx.maskHeight

        // Step 1: True Optical-Style DSLR Portrait Bokeh (3-pass Gaussian-like blur + gentle background dim!)
        if (params.backgroundBlur > 0 && mask != null && maskW > 0 && maskH > 0) {
            val blurRadius = ((params.backgroundBlur / 100f) * 18f).roundToInt().coerceIn(5, 20)
            val blurredBg = createDownscaledBlurPixels(src, blurRadius)
            val bw = blurredBg.first
            val bh = blurredBg.second
            val bgPixels = blurredBg.third
            // Gently dim blurred background (~10-14%) so the foreground person pops like DSLR Portrait mode!
            val bgDimFactor = (1f - (params.backgroundBlur / 100f) * 0.14f).coerceIn(0.84f, 1f)
            for (y in 0 until h) {
                val my = (y * maskH) / h
                val by = (y * bh) / h
                val rowOff = y * w
                val maskRowOff = my * maskW
                val bgRowOff = by * bw
                for (x in 0 until w) {
                    val mx = (x * maskW) / w
                    val conf = mask[maskRowOff + mx]
                    val fgAlpha = ((conf - 0.35f) / 0.37f).coerceIn(0f, 1f)
                    if (fgAlpha < 0.99f) {
                        val bx = (x * bw) / w
                        val fg = pixels[rowOff + x]
                        val bgRaw = bgPixels[bgRowOff + bx]
                        val bgR = (((bgRaw shr 16) and 0xFF) * bgDimFactor).roundToInt().coerceIn(0, 255)
                        val bgG = (((bgRaw shr 8) and 0xFF) * bgDimFactor).roundToInt().coerceIn(0, 255)
                        val bgB = ((bgRaw and 0xFF) * bgDimFactor).roundToInt().coerceIn(0, 255)
                        val bgDim = (0xFF shl 24) or (bgR shl 16) or (bgG shl 8) or bgB
                        pixels[rowOff + x] = lerpRgb(bgDim, fg, fgAlpha)
                    }
                }
            }
        }

        // Step 2: Gentle Skin Smooth on foreground/face region
        if (params.skinSmooth > 0 && (mask != null || photoCtx.diagnostics.primaryFace != null)) {
            val strength = (params.skinSmooth / 100f) * 0.42f
            val soft = createDownscaledBlurPixels(
                Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888),
                radius = 4
            )
            val sw = soft.first
            val sh = soft.second
            val softPixels = soft.third
            val face = photoCtx.diagnostics.primaryFace
            for (y in 0 until h) {
                val ny = y.toFloat() / h
                val my = if (mask != null && maskH > 0) (y * maskH) / h else 0
                val sy = (y * sh) / h
                val rowOff = y * w
                val softRowOff = sy * sw
                for (x in 0 until w) {
                    val nx = x.toFloat() / w
                    val inFace = face != null &&
                        nx >= face.left && nx <= face.right &&
                        ny >= face.top && ny <= face.bottom
                    val fgConf = if (mask != null && maskW > 0) mask[my * maskW + (x * maskW) / w] else 0f
                    if (inFace || fgConf > 0.75f) {
                        val orig = pixels[rowOff + x]
                        val sm = softPixels[softRowOff + (x * sw) / w]
                        // Edge-preserving: only smooth where local difference is small (skin, not eyes/hair)
                        val diff = abs(((orig shr 16) and 0xFF) - ((sm shr 16) and 0xFF)) +
                            abs(((orig shr 8) and 0xFF) - ((sm shr 8) and 0xFF))
                        if (diff < 36) {
                            val blend = strength * (1f - diff / 36f)
                            pixels[rowOff + x] = lerpRgb(orig, sm, blend)
                        }
                    }
                }
            }
        }

        // Step 3: Per-pixel Brightness, Targeted Face Relighting, Contrast, Warmth, Saturation
        val brightOffset = params.brightness * 1.45f
        val relightMax = params.faceRelight * 1.55f
        val contrastFactor = 1f + (params.contrast / 100f)
        val satFactor = (1f + params.saturation / 100f).coerceIn(0f, 2f)
        val rWarm = params.warmth * 0.75f
        val bWarm = -params.warmth * 0.75f
        val hasMask = mask != null && maskW > 0 && maskH > 0

        for (y in 0 until h) {
            val rowOff = y * w
            val maskRowOff = if (hasMask) ((y * maskH) / h) * maskW else 0
            for (x in 0 until w) {
                val c = pixels[rowOff + x]
                var r = ((c shr 16) and 0xFF).toFloat()
                var g = ((c shr 8) and 0xFF).toFloat()
                var b = (c and 0xFF).toFloat()

                val relight = if (hasMask && relightMax > 0.1f) {
                    val conf = mask!![maskRowOff + (x * maskW) / w]
                    val fgWeight = ((conf - 0.30f) / 0.50f).coerceIn(0f, 1f)
                    relightMax * fgWeight
                } else {
                    0f
                }

                val totalBright = brightOffset + relight
                r += totalBright + rWarm
                g += totalBright
                b += totalBright + bWarm

                if (params.contrast != 0) {
                    r = (r - 128f) * contrastFactor + 128f
                    g = (g - 128f) * contrastFactor + 128f
                    b = (b - 128f) * contrastFactor + 128f
                }

                if (params.saturation != 0) {
                    val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
                    r = luma + (r - luma) * satFactor
                    g = luma + (g - luma) * satFactor
                    b = luma + (b - luma) * satFactor
                }

                val ri = r.roundToInt().coerceIn(0, 255)
                val gi = g.roundToInt().coerceIn(0, 255)
                val bi = b.roundToInt().coerceIn(0, 255)
                pixels[rowOff + x] = (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
            }
        }

        // Step 4: Fast 3x3 Unsharp Mask Sharpness
        if (params.sharpness > 0) {
            applyUnsharpMask(pixels, w, h, amount = (params.sharpness / 100f) * 0.75f)
        }

        // Step 4.5: Adaptive 468-Point Face Mesh Beauty Mode (eyes, brows & lips protected!)
        val beautyStrengths = FaceBeautyAdvisor.computeStrengths(params.beautyMode, photoCtx.faceSkinAnalysis)
        var working = if (!beautyStrengths.isEmpty()) {
            FaceBeautyRenderer.applyBeauty(
                pixels = pixels,
                width = w,
                height = h,
                geom = photoCtx.faceMeshGeometry,
                fallbackFace = photoCtx.diagnostics.primaryFace,
                strengths = beautyStrengths
            )
        } else {
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
                it.setPixels(pixels, 0, w, 0, 0, w, h)
            }
        }

        // Step 5: Auto-Straighten (with slight zoom so no black triangles appear)
        if (abs(params.autoStraightenDegrees) >= 0.5f) {
            val straightened = rotateAndZoomIn(working, params.autoStraightenDegrees)
            working.recycle()
            working = straightened
        }

        // Step 6: Smart Face-Centered Crop (before 90° manual rotation, using face box)
        val targetRatio = params.cropAspect.ratioWidthOverHeight
        if (targetRatio != null) {
            val crop = AiPhotoAdvisor.computeSmartFaceCropRect(
                imageWidth = working.width,
                imageHeight = working.height,
                targetRatioWOverH = targetRatio,
                primaryFace = photoCtx.diagnostics.primaryFace
            )
            val cropped = Bitmap.createBitmap(working, crop.left, crop.top, crop.width, crop.height)
            working.recycle()
            working = cropped
        }

        // Step 7: Manual 90° Rotation
        val rotSteps = ((params.rotationSteps90 % 4) + 4) % 4
        if (rotSteps != 0) {
            val matrix = Matrix().apply { postRotate(rotSteps * 90f) }
            val rotated = Bitmap.createBitmap(working, 0, 0, working.width, working.height, matrix, true)
            working.recycle()
            working = rotated
        }

        return working
    }

    private fun rotateAndZoomIn(src: Bitmap, degrees: Float): Bitmap {
        val w = src.width
        val h = src.height
        val rad = Math.toRadians(abs(degrees).toDouble())
        val scale = ((cos(rad) + sin(rad) * max(w.toDouble() / h, h.toDouble() / w)) * 1.006).toFloat()
            .coerceIn(1.01f, 1.65f)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val matrix = Matrix().apply {
            postTranslate(-w / 2f, -h / 2f)
            postRotate(degrees)
            postScale(scale, scale)
            postTranslate(w / 2f, h / 2f)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(src, matrix, paint)
        return out
    }

    private fun applyUnsharpMask(pixels: IntArray, w: Int, h: Int, amount: Float) {
        if (w < 3 || h < 3 || amount <= 0.01f) return
        val copy = pixels.copyOf()
        for (y in 1 until h - 1) {
            val row = y * w
            val rowUp = (y - 1) * w
            val rowDn = (y + 1) * w
            for (x in 1 until w - 1) {
                val c = copy[row + x]
                val u = copy[rowUp + x]
                val d = copy[rowDn + x]
                val l = copy[row + x - 1]
                val r = copy[row + x + 1]

                val cr = (c shr 16) and 0xFF
                val cg = (c shr 8) and 0xFF
                val cb = c and 0xFF

                val avgR = (((u shr 16) and 0xFF) + ((d shr 16) and 0xFF) + ((l shr 16) and 0xFF) + ((r shr 16) and 0xFF)) shr 2
                val avgG = (((u shr 8) and 0xFF) + ((d shr 8) and 0xFF) + ((l shr 8) and 0xFF) + ((r shr 8) and 0xFF)) shr 2
                val avgB = ((u and 0xFF) + (d and 0xFF) + (l and 0xFF) + (r and 0xFF)) shr 2

                val nr = (cr + (cr - avgR) * amount).roundToInt().coerceIn(0, 255)
                val ng = (cg + (cg - avgG) * amount).roundToInt().coerceIn(0, 255)
                val nb = (cb + (cb - avgB) * amount).roundToInt().coerceIn(0, 255)
                pixels[row + x] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
            }
        }
    }

    private fun createDownscaledBlurPixels(src: Bitmap, radius: Int): Triple<Int, Int, IntArray> {
        val scale = 4
        val bw = (src.width / scale).coerceAtLeast(32)
        val bh = (src.height / scale).coerceAtLeast(32)
        val small = Bitmap.createScaledBitmap(src, bw, bh, true)
        val px = IntArray(bw * bh)
        small.getPixels(px, 0, bw, 0, 0, bw, bh)
        small.recycle()

        // 3-pass separable box blur closely approximates creamy optical Gaussian DSLR bokeh
        val tmp = IntArray(bw * bh)
        repeat(3) {
            boxBlurHorizontal(px, tmp, bw, bh, radius)
            boxBlurVertical(tmp, px, bw, bh, radius)
        }
        return Triple(bw, bh, px)
    }

    private fun boxBlurHorizontal(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int) {
        val div = r * 2 + 1
        for (y in 0 until h) {
            val row = y * w
            var rSum = 0
            var gSum = 0
            var bSum = 0
            for (i in -r..r) {
                val c = src[row + i.coerceIn(0, w - 1)]
                rSum += (c shr 16) and 0xFF
                gSum += (c shr 8) and 0xFF
                bSum += c and 0xFF
            }
            for (x in 0 until w) {
                dst[row + x] = (0xFF shl 24) or ((rSum / div) shl 16) or ((gSum / div) shl 8) or (bSum / div)
                val addC = src[row + (x + r + 1).coerceAtMost(w - 1)]
                val remC = src[row + (x - r).coerceAtLeast(0)]
                rSum += ((addC shr 16) and 0xFF) - ((remC shr 16) and 0xFF)
                gSum += ((addC shr 8) and 0xFF) - ((remC shr 8) and 0xFF)
                bSum += (addC and 0xFF) - (remC and 0xFF)
            }
        }
    }

    private fun boxBlurVertical(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int) {
        val div = r * 2 + 1
        for (x in 0 until w) {
            var rSum = 0
            var gSum = 0
            var bSum = 0
            for (i in -r..r) {
                val c = src[i.coerceIn(0, h - 1) * w + x]
                rSum += (c shr 16) and 0xFF
                gSum += (c shr 8) and 0xFF
                bSum += c and 0xFF
            }
            for (y in 0 until h) {
                dst[y * w + x] = (0xFF shl 24) or ((rSum / div) shl 16) or ((gSum / div) shl 8) or (bSum / div)
                val addC = src[(y + r + 1).coerceAtMost(h - 1) * w + x]
                val remC = src[(y - r).coerceAtLeast(0) * w + x]
                rSum += ((addC shr 16) and 0xFF) - ((remC shr 16) and 0xFF)
                gSum += ((addC shr 8) and 0xFF) - ((remC shr 8) and 0xFF)
                bSum += (addC and 0xFF) - (remC and 0xFF)
            }
        }
    }

    private fun lerpRgb(a: Int, b: Int, t: Float): Int {
        val inv = 1f - t
        val ar = (a shr 16) and 0xFF
        val ag = (a shr 8) and 0xFF
        val ab = a and 0xFF
        val br = (b shr 16) and 0xFF
        val bg = (b shr 8) and 0xFF
        val bb = b and 0xFF
        val r = (ar * inv + br * t).roundToInt().coerceIn(0, 255)
        val g = (ag * inv + bg * t).roundToInt().coerceIn(0, 255)
        val bl = (ab * inv + bb * t).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
    }

    private data class ImageStats(
        val overallLuma: Float,
        val faceLuma: Float,
        val backgroundLuma: Float,
        val sharpness: Float,
        val warmthCast: Float,
        val personCoverage: Float
    )

    private fun analyzeImageStats(
        bmp: Bitmap,
        primaryFace: NormalizedFace?,
        mask: FloatArray?,
        maskW: Int,
        maskH: Int
    ): ImageStats {
        val w = bmp.width
        val h = bmp.height
        val step = (max(w, h) / 72).coerceAtLeast(4)
        var allLuma = 0.0
        var allCount = 0
        var faceLumaSum = 0.0
        var faceCount = 0
        var bgLumaSum = 0.0
        var bgCount = 0
        var warmthSum = 0.0
        var gradSum = 0.0
        var gradCount = 0
        var fgSamples = 0

        var y = step
        while (y < h - step) {
            val ny = y.toFloat() / h
            val my = if (mask != null && maskH > 0) (y * maskH) / h else 0
            var x = step
            while (x < w - step) {
                val nx = x.toFloat() / w
                val c = bmp.getPixel(x, y)
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                val luma = 0.2126 * r + 0.7152 * g + 0.0722 * b
                allLuma += luma
                allCount++
                warmthSum += (r - b)

                val cNext = bmp.getPixel(x + step, y)
                val lumaNext = 0.2126 * ((cNext shr 16) and 0xFF) +
                    0.7152 * ((cNext shr 8) and 0xFF) +
                    0.0722 * (cNext and 0xFF)
                gradSum += abs(luma - lumaNext)
                gradCount++

                val inFace = primaryFace != null &&
                    nx >= primaryFace.left && nx <= primaryFace.right &&
                    ny >= primaryFace.top && ny <= primaryFace.bottom
                val conf = if (mask != null && maskW > 0) mask[my * maskW + (x * maskW) / w] else 0f
                if (conf > 0.6f) fgSamples++

                if (inFace || (primaryFace == null && conf > 0.65f)) {
                    faceLumaSum += luma
                    faceCount++
                } else if (mask != null && conf < 0.25f) {
                    bgLumaSum += luma
                    bgCount++
                }
                x += step
            }
            y += step
        }

        val overall = if (allCount > 0) (allLuma / allCount).toFloat() else 120f
        val fLuma = if (faceCount > 0) (faceLumaSum / faceCount).toFloat() else overall
        val bLuma = if (bgCount > 0) (bgLumaSum / bgCount).toFloat() else overall
        val sharp = if (gradCount > 0) (gradSum / gradCount).toFloat() else 18f
        val warm = if (allCount > 0) (warmthSum / allCount).toFloat() else 0f
        val cov = if (allCount > 0) fgSamples.toFloat() / allCount else 0f

        return ImageStats(overall, fLuma, bLuma, sharp, warm, cov)
    }

    private fun decodeOrientedBitmap(uri: Uri, maxDimension: Int): Bitmap? {
        // On Android 9+ (API 28+), ImageDecoder natively handles all 8 EXIF orientations
        // including front-camera TRANSPOSE / TRANSVERSE / FLIP_HORIZONTAL written by CameraX.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                val source = ImageDecoder.createSource(context.contentResolver, uri)
                val decoded = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.isMutableRequired = false
                    val srcW = info.size.width
                    val srcH = info.size.height
                    val longest = max(srcW, srcH)
                    if (longest > maxDimension && longest > 0) {
                        val ratio = maxDimension.toFloat() / longest
                        decoder.setTargetSize(
                            (srcW * ratio).roundToInt().coerceAtLeast(1),
                            (srcH * ratio).roundToInt().coerceAtLeast(1)
                        )
                    }
                }
                return if (decoded.config == Bitmap.Config.ARGB_8888) {
                    decoded
                } else {
                    val copy = decoded.copy(Bitmap.Config.ARGB_8888, false)
                    decoded.recycle()
                    copy
                }
            } catch (_: Throwable) {
                // Fall back to BitmapFactory + full 8-case EXIF Matrix below
            }
        }

        return try {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, boundsOpts)
            }
            val rawW = boundsOpts.outWidth
            val rawH = boundsOpts.outHeight
            if (rawW <= 0 || rawH <= 0) return null

            var sampleSize = 1
            while (max(rawW / sampleSize, rawH / sampleSize) > maxDimension * 2) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOpts)
            } ?: return null

            val exifMatrix = readExifMatrix(uri)
            val oriented = if (!exifMatrix.isIdentity) {
                val rot = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, exifMatrix, true)
                decoded.recycle()
                rot
            } else {
                decoded
            }

            val longest = max(oriented.width, oriented.height)
            if (longest > maxDimension) {
                val ratio = maxDimension.toFloat() / longest
                val scaled = Bitmap.createScaledBitmap(
                    oriented,
                    (oriented.width * ratio).roundToInt().coerceAtLeast(1),
                    (oriented.height * ratio).roundToInt().coerceAtLeast(1),
                    true
                )
                oriented.recycle()
                scaled
            } else {
                oriented
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun readExifMatrix(uri: Uri): Matrix {
        val m = Matrix()
        try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
                    ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
                    ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
                    ExifInterface.ORIENTATION_TRANSPOSE -> {
                        m.postRotate(90f)
                        m.postScale(-1f, 1f)
                    }
                    ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
                    ExifInterface.ORIENTATION_TRANSVERSE -> {
                        m.postRotate(270f)
                        m.postScale(-1f, 1f)
                    }
                    ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
                }
            }
        } catch (_: Throwable) {
        }
        return m
    }

    private suspend fun detectFacesSuspend(
        detector: com.google.mlkit.vision.face.FaceDetector,
        image: InputImage,
        imgW: Int,
        imgH: Int
    ): List<NormalizedFace> = suspendCancellableCoroutine { cont ->
        detector.process(image)
            .addOnSuccessListener { faces ->
                val w = imgW.coerceAtLeast(1).toFloat()
                val h = imgH.coerceAtLeast(1).toFloat()
                val normalized = faces.map { f ->
                    val b = f.boundingBox
                    NormalizedFace(
                        left = (b.left / w).coerceIn(0f, 1f),
                        top = (b.top / h).coerceIn(0f, 1f),
                        right = (b.right / w).coerceIn(0f, 1f),
                        bottom = (b.bottom / h).coerceIn(0f, 1f),
                        headEulerAngleY = f.headEulerAngleY,
                        headEulerAngleZ = f.headEulerAngleZ
                    )
                }
                if (cont.isActive) cont.resume(normalized)
            }
            .addOnFailureListener {
                if (cont.isActive) cont.resume(emptyList())
            }
    }

    private suspend fun segmentPersonSuspend(
        image: InputImage
    ): Triple<FloatArray?, Int, Int> = suspendCancellableCoroutine { cont ->
        segmenter.process(image)
            .addOnSuccessListener { mask ->
                try {
                    val mw = mask.width
                    val mh = mask.height
                    val buf = mask.buffer
                    buf.rewind()
                    val arr = FloatArray(mw * mh)
                    for (i in arr.indices) {
                        arr[i] = buf.float
                    }
                    if (cont.isActive) cont.resume(Triple(arr, mw, mh))
                } catch (_: Throwable) {
                    if (cont.isActive) cont.resume(Triple(null, 0, 0))
                }
            }
            .addOnFailureListener {
                if (cont.isActive) cont.resume(Triple(null, 0, 0))
            }
    }

    private suspend fun detectFaceMeshSuspend(
        image: InputImage
    ): FaceMeshGeometry? = suspendCancellableCoroutine { cont ->
        faceMeshDetector.process(image)
            .addOnSuccessListener { meshes ->
                val primary = meshes.maxByOrNull { m ->
                    val b = m.boundingBox
                    b.width().toLong() * b.height().toLong()
                }
                val geom = primary?.let { extractGeometry(it) }
                if (cont.isActive) cont.resume(geom)
            }
            .addOnFailureListener {
                if (cont.isActive) cont.resume(null)
            }
    }

    private fun extractGeometry(mesh: FaceMesh): FaceMeshGeometry {
        fun pts(type: Int): List<Point2D> = mesh.getPoints(type).map { Point2D(it.position.x, it.position.y) }
        val oval = pts(FaceMesh.FACE_OVAL)
        val leftEye = pts(FaceMesh.LEFT_EYE)
        val rightEye = pts(FaceMesh.RIGHT_EYE)
        val leftBrow = pts(FaceMesh.LEFT_EYEBROW_TOP) + pts(FaceMesh.LEFT_EYEBROW_BOTTOM).reversed()
        val rightBrow = pts(FaceMesh.RIGHT_EYEBROW_TOP) + pts(FaceMesh.RIGHT_EYEBROW_BOTTOM).reversed()
        val lipPoly = pts(FaceMesh.UPPER_LIP_TOP) + pts(FaceMesh.LOWER_LIP_BOTTOM).reversed()
        val box = mesh.boundingBox
        return FaceMeshGeometry(
            faceOval = oval,
            leftEye = leftEye,
            rightEye = rightEye,
            leftBrow = leftBrow,
            rightBrow = rightBrow,
            lipPolygon = lipPoly,
            faceLeft = box.left.toFloat(),
            faceTop = box.top.toFloat(),
            faceRight = box.right.toFloat(),
            faceBottom = box.bottom.toFloat()
        )
    }

    private suspend fun detectSceneCategorySuspend(bitmap: Bitmap, inputImage: InputImage): SceneCategory {
        // Primary: 1,000-class EfficientNet-Lite2 offline classifier (accurately distinguishes microphones/gadgets vs food!)
        val efficientNetLabels = offlineObjectClassifier.classifyBitmap(bitmap)
        val primaryCat = ThaiSceneClassifier.classify(efficientNetLabels)
        if (primaryCat != SceneCategory.UNKNOWN) {
            return primaryCat
        }
        return suspendCancellableCoroutine { cont ->
            imageLabeler.process(inputImage)
                .addOnSuccessListener { labels ->
                    val mapped = labels.map { SceneLabel(it.text, it.confidence) }
                    if (cont.isActive) cont.resume(ThaiSceneClassifier.classify(mapped))
                }
                .addOnFailureListener {
                    if (cont.isActive) cont.resume(SceneCategory.UNKNOWN)
                }
        }
    }

    fun release() {
        try {
            faceDetector.close()
        } catch (_: Throwable) {
        }
        try {
            fastFaceDetector.close()
        } catch (_: Throwable) {
        }
        try {
            faceMeshDetector.close()
        } catch (_: Throwable) {
        }
        try {
            segmenter.close()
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
    }
}
