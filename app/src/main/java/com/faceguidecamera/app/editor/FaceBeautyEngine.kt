package com.faceguidecamera.app.editor

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import com.faceguidecamera.app.guidance.NormalizedFace
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class BeautyMode(
    val displayNameThai: String,
    val descriptionThai: String
) {
    OFF("ปิด", "ไม่ใช้โหมดบิวตี้"),
    AI_ADAPTIVE("AI เหมาะกับใบหน้า", "เอไอวิเคราะห์ผิว ใต้ตา และกรอบหน้าแล้วปรับให้เหมาะกับคุณโดยเฉพาะ"),
    NATURAL("ธรรมชาติ", "ผิวเนียนใส เว้นตาและคิ้วคมชัด ลดเงาใต้ตาเบาๆ เหมาะกับทุกคน"),
    RADIANT("สดใส", "ผิวกระจ่างใสอมชมพู ลดรอยคล้ำใต้ตาอย่างชัดเจน"),
    GLAM("จัดเต็ม", "ผิวเนียนใส เก็บกรอบหน้าเรียวเบาๆ และเติมสีปากระเรื่อสุขภาพดี");

    fun next(): BeautyMode = when (this) {
        OFF -> AI_ADAPTIVE
        AI_ADAPTIVE -> NATURAL
        NATURAL -> RADIANT
        RADIANT -> GLAM
        GLAM -> OFF
    }
}

data class Point2D(val x: Float, val y: Float)

data class FaceMeshGeometry(
    val faceOval: List<Point2D>,
    val leftEye: List<Point2D>,
    val rightEye: List<Point2D>,
    val leftBrow: List<Point2D>,
    val rightBrow: List<Point2D>,
    val lipPolygon: List<Point2D>,
    val faceLeft: Float,
    val faceTop: Float,
    val faceRight: Float,
    val faceBottom: Float
) {
    val faceWidth: Float get() = (faceRight - faceLeft).coerceAtLeast(1f)
    val faceHeight: Float get() = (faceBottom - faceTop).coerceAtLeast(1f)
    val centerX: Float get() = (faceLeft + faceRight) * 0.5f
    val centerY: Float get() = (faceTop + faceBottom) * 0.5f
    val aspectRatioWOverH: Float get() = faceWidth / faceHeight
}

data class FaceSkinAnalysis(
    val skinTextureScore: Float,     // higher = more pore/blemish texture
    val cheekLuma: Float,            // 0..255 brightness on cheek skin
    val underEyeShadowDelta: Float,  // cheekLuma - underEyeLuma (> 10 means noticeable dark circles)
    val faceAspectRatio: Float,      // width / height of face oval (~0.70..0.90)
    val lipSaturation: Float         // 0..1 natural lip redness/saturation
)

data class BeautyStrengths(
    val skinSmooth: Int = 0,         // 0..100
    val skinBrighten: Int = 0,       // 0..100
    val underEyeBrighten: Int = 0,   // 0..100
    val faceSlim: Int = 0,           // 0..100
    val lipTint: Int = 0             // 0..100
) {
    fun isEmpty(): Boolean =
        skinSmooth <= 0 && skinBrighten <= 0 && underEyeBrighten <= 0 && faceSlim <= 0 && lipTint <= 0
}

/**
 * Pure, unit-testable Adaptive AI Beauty advisor that tailors beauty strength
 * to each individual person's face geometry, skin texture, under-eye shadows, and lip tone.
 */
object FaceBeautyAdvisor {

    fun computeStrengths(mode: BeautyMode, analysis: FaceSkinAnalysis?): BeautyStrengths = when (mode) {
        BeautyMode.OFF -> BeautyStrengths()
        BeautyMode.NATURAL -> BeautyStrengths(
            skinSmooth = 54,
            skinBrighten = 34,
            underEyeBrighten = 42,
            faceSlim = 0,
            lipTint = 0
        )
        BeautyMode.RADIANT -> BeautyStrengths(
            skinSmooth = 70,
            skinBrighten = 52,
            underEyeBrighten = 62,
            faceSlim = 22,
            lipTint = 24
        )
        BeautyMode.GLAM -> BeautyStrengths(
            skinSmooth = 84,
            skinBrighten = 64,
            underEyeBrighten = 74,
            faceSlim = 48,
            lipTint = 50
        )
        BeautyMode.AI_ADAPTIVE -> {
            if (analysis == null) {
                BeautyStrengths(skinSmooth = 62, skinBrighten = 40, underEyeBrighten = 48, faceSlim = 12, lipTint = 18)
            } else {
                // Noticeable, studio-grade adaptive tuning tailored to this face (never plastic)
                val smooth = when {
                    analysis.skinTextureScore > 15f -> 78
                    analysis.skinTextureScore > 9f -> 66
                    else -> 54
                }
                val brighten = when {
                    analysis.cheekLuma < 100f -> 56
                    analysis.cheekLuma < 145f -> 44
                    analysis.cheekLuma < 185f -> 34
                    else -> 22
                }
                val underEye = when {
                    analysis.underEyeShadowDelta > 20f -> 72
                    analysis.underEyeShadowDelta > 10f -> 54
                    analysis.underEyeShadowDelta > 4f -> 40
                    else -> 28
                }
                val slim = when {
                    analysis.faceAspectRatio > 0.84f -> 40
                    analysis.faceAspectRatio > 0.77f -> 24
                    else -> 0
                }
                val lip = when {
                    analysis.lipSaturation < 0.18f -> 38
                    analysis.lipSaturation < 0.28f -> 24
                    analysis.lipSaturation < 0.31f -> 12
                    else -> 0
                }
                BeautyStrengths(
                    skinSmooth = smooth,
                    skinBrighten = brighten,
                    underEyeBrighten = underEye,
                    faceSlim = slim,
                    lipTint = lip
                )
            }
        }
    }
}

/**
 * On-device offline Face Mesh Beauty Renderer:
 * - Edge-preserving skin smoothing strictly on face skin (eyes, brows & lips 100% protected!)
 * - Targeted face brightening & healthy warm glow
 * - Under-eye dark-circle brightening using eye contour coordinates
 * - Natural rosy lip tint using Face Mesh lip polygon
 * - Subtle V-line jaw slimming via smooth Canvas.drawBitmapMesh() warp
 */
object FaceBeautyRenderer {

    fun analyzeFaceSkin(bitmap: Bitmap, geom: FaceMeshGeometry): FaceSkinAnalysis {
        val w = bitmap.width
        val h = bitmap.height
        val leftCheekX = (geom.faceLeft + geom.faceWidth * 0.28f).roundToInt().coerceIn(2, w - 3)
        val rightCheekX = (geom.faceLeft + geom.faceWidth * 0.72f).roundToInt().coerceIn(2, w - 3)
        val cheekY = (geom.faceTop + geom.faceHeight * 0.56f).roundToInt().coerceIn(2, h - 3)
        val patchR = (geom.faceWidth * 0.08f).roundToInt().coerceIn(4, 24)

        var cheekLumaSum = 0.0
        var textureSum = 0.0
        var cheekCount = 0

        for (cx in listOf(leftCheekX, rightCheekX)) {
            for (dy in -patchR..patchR step 2) {
                val py = (cheekY + dy).coerceIn(1, h - 2)
                for (dx in -patchR..patchR step 2) {
                    val px = (cx + dx).coerceIn(1, w - 2)
                    val l1 = pixelLuma(bitmap.getPixel(px, py))
                    val l2 = pixelLuma(bitmap.getPixel(px + 1, py))
                    cheekLumaSum += l1
                    textureSum += abs(l1 - l2)
                    cheekCount++
                }
            }
        }
        val cheekLuma = if (cheekCount > 0) (cheekLumaSum / cheekCount).toFloat() else 125f
        val textureScore = if (cheekCount > 0) ((textureSum / cheekCount) * 3.0).toFloat() else 12f

        // Sample directly beneath left and right eyes
        val underEyeCenters = listOfNotNull(
            underEyeCenter(geom.leftEye, geom.faceHeight),
            underEyeCenter(geom.rightEye, geom.faceHeight)
        )
        var ueSum = 0.0
        var ueCount = 0
        for (pt in underEyeCenters) {
            val ux = pt.x.roundToInt().coerceIn(2, w - 3)
            val uy = pt.y.roundToInt().coerceIn(2, h - 3)
            for (dy in -4..4 step 2) {
                for (dx in -6..6 step 2) {
                    ueSum += pixelLuma(bitmap.getPixel((ux + dx).coerceIn(0, w - 1), (uy + dy).coerceIn(0, h - 1)))
                    ueCount++
                }
            }
        }
        val underEyeLuma = if (ueCount > 0) (ueSum / ueCount).toFloat() else cheekLuma
        val underEyeDelta = (cheekLuma - underEyeLuma).coerceAtLeast(0f)

        // Sample natural lip saturation
        var satSum = 0.0
        var satCount = 0
        if (geom.lipPolygon.size >= 4) {
            val lx = geom.lipPolygon.map { it.x }.average().toFloat()
            val ly = geom.lipPolygon.map { it.y }.average().toFloat()
            val lrx = (geom.faceWidth * 0.09f).roundToInt().coerceIn(3, 18)
            val lry = (geom.faceHeight * 0.025f).roundToInt().coerceIn(2, 8)
            for (dy in -lry..lry step 2) {
                for (dx in -lrx..lrx step 2) {
                    val c = bitmap.getPixel((lx + dx).roundToInt().coerceIn(0, w - 1), (ly + dy).roundToInt().coerceIn(0, h - 1))
                    val r = ((c shr 16) and 0xFF) / 255f
                    val g = ((c shr 8) and 0xFF) / 255f
                    val b = (c and 0xFF) / 255f
                    val maxC = max(r, max(g, b))
                    val minC = min(r, min(g, b))
                    val sat = if (maxC > 0.01f) (maxC - minC) / maxC else 0f
                    satSum += sat
                    satCount++
                }
            }
        }
        val lipSat = if (satCount > 0) (satSum / satCount).toFloat() else 0.25f

        return FaceSkinAnalysis(
            skinTextureScore = textureScore,
            cheekLuma = cheekLuma,
            underEyeShadowDelta = underEyeDelta,
            faceAspectRatio = geom.aspectRatioWOverH,
            lipSaturation = lipSat
        )
    }

    fun applyBeauty(
        pixels: IntArray,
        width: Int,
        height: Int,
        geom: FaceMeshGeometry?,
        fallbackFace: NormalizedFace?,
        strengths: BeautyStrengths
    ): Bitmap {
        if (!strengths.isEmpty()) {
            val maskScale = 2
            val mw = (width / maskScale).coerceAtLeast(32)
            val mh = (height / maskScale).coerceAtLeast(32)

            val skinMaskAlpha = buildSkinMask(mw, mh, width, height, geom, fallbackFace)
            val underEyeAlpha = if (strengths.underEyeBrighten > 0 && geom != null) {
                buildUnderEyeMask(mw, mh, width, height, geom)
            } else {
                null
            }
            val lipAlpha = if (strengths.lipTint > 0 && geom != null && geom.lipPolygon.size >= 4) {
                buildLipMask(mw, mh, width, height, geom)
            } else {
                null
            }

            // Prepare edge-preserving smooth reference only if skinSmooth > 0
            val softPixels = if (strengths.skinSmooth > 0) {
                createSoftSkinPixels(pixels, width, height)
            } else {
                null
            }

            val smoothStrength = (strengths.skinSmooth / 100f) * 0.86f
            val brightenGain = (strengths.skinBrighten / 100f) * 44f
            val rosyWarm = (strengths.skinBrighten / 100f) * 7.5f
            val underEyeGain = (strengths.underEyeBrighten / 100f) * 46f
            val lipAmount = (strengths.lipTint / 100f) * 0.52f

            for (y in 0 until height) {
                val my = ((y * mh) / height).coerceIn(0, mh - 1)
                val rowOff = y * width
                val maskRowOff = my * mw
                for (x in 0 until width) {
                    val mx = ((x * mw) / width).coerceIn(0, mw - 1)
                    val mIdx = maskRowOff + mx
                    val sAlpha = skinMaskAlpha[mIdx]
                    val ueAlpha = underEyeAlpha?.get(mIdx) ?: 0f
                    val lAlpha = lipAlpha?.get(mIdx) ?: 0f

                    if (sAlpha <= 0.01f && ueAlpha <= 0.01f && lAlpha <= 0.01f) continue

                    val orig = pixels[rowOff + x]
                    var r = ((orig shr 16) and 0xFF).toFloat()
                    var g = ((orig shr 8) and 0xFF).toFloat()
                    var b = (orig and 0xFF).toFloat()

                    // 1. Edge-preserving skin smoothing strictly on face skin (eyes/brows/lips excluded!)
                    if (sAlpha > 0.01f && softPixels != null) {
                        val sw = softPixels.first
                        val sh = softPixels.second
                        val sp = softPixels.third
                        val sc = sp[((y * sh) / height).coerceIn(0, sh - 1) * sw + ((x * sw) / width).coerceIn(0, sw - 1)]
                        val sr = ((sc shr 16) and 0xFF).toFloat()
                        val sg = ((sc shr 8) and 0xFF).toFloat()
                        val sb = (sc and 0xFF).toFloat()

                        val edgeDiff = abs(r - sr) + abs(g - sg) + abs(b - sb)
                        if (edgeDiff < 96f) {
                            val edgeWeight = 1f - (edgeDiff / 96f)
                            val blend = (smoothStrength * sAlpha * edgeWeight).coerceIn(0f, 0.88f)
                            r += (sr - r) * blend
                            g += (sg - g) * blend
                            b += (sb - b) * blend
                        }
                    }

                    // 2. Targeted skin brightening & healthy rosy glow
                    if (sAlpha > 0.01f && brightenGain > 0.1f) {
                        // Gentle highlight protection so bright skin doesn't clip to white
                        val headRoom = ((250f - (0.3f * r + 0.6f * g + 0.1f * b)) / 180f).coerceIn(0.25f, 1f)
                        val lift = brightenGain * sAlpha * headRoom
                        r += lift + rosyWarm * sAlpha
                        g += lift
                        b += lift + (rosyWarm * 0.35f * sAlpha)
                    }

                    // 3. Targeted under-eye dark circle brightening
                    if (ueAlpha > 0.01f && underEyeGain > 0.1f) {
                        val lift = underEyeGain * ueAlpha
                        r += lift * 1.05f
                        g += lift * 0.98f
                        b += lift * 0.92f
                    }

                    // 4. Natural healthy rosy lip tint (preserves lip highlights & shadows)
                    if (lAlpha > 0.01f && lipAmount > 0.01f) {
                        val blend = (lipAmount * lAlpha).coerceIn(0f, 0.54f)
                        val luma = 0.299f * r + 0.587f * g + 0.114f * b
                        val targetR = (luma * 1.35f + 32f).coerceIn(0f, 255f)
                        val targetG = (luma * 0.72f + 4f).coerceIn(0f, 255f)
                        val targetB = (luma * 0.76f + 8f).coerceIn(0f, 255f)
                        r += (targetR - r) * blend
                        g += (targetG - g) * blend
                        b += (targetB - b) * blend
                    }

                    pixels[rowOff + x] = (0xFF shl 24) or
                        (r.roundToInt().coerceIn(0, 255) shl 16) or
                        (g.roundToInt().coerceIn(0, 255) shl 8) or
                        b.roundToInt().coerceIn(0, 255)
                }
            }
        }

        val outBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        outBitmap.setPixels(pixels, 0, width, 0, 0, width, height)

        // 5. Optional subtle natural V-line jaw slimming via Canvas.drawBitmapMesh()
        if (strengths.faceSlim > 0 && geom != null) {
            val slimmed = applySubtleJawSlimWarp(outBitmap, geom, strengths.faceSlim)
            outBitmap.recycle()
            return slimmed
        }
        return outBitmap
    }

    private fun buildSkinMask(
        mw: Int,
        mh: Int,
        fullW: Int,
        fullH: Int,
        geom: FaceMeshGeometry?,
        fallbackFace: NormalizedFace?
    ): FloatArray {
        val maskBmp = Bitmap.createBitmap(mw, mh, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(maskBmp)
        val sx = mw.toFloat() / fullW
        val sy = mh.toFloat() / fullH

        val addPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
            maskFilter = BlurMaskFilter((mw * 0.025f).coerceIn(4f, 16f), BlurMaskFilter.Blur.NORMAL)
        }

        if (geom != null && geom.faceOval.size >= 6) {
            canvas.drawPath(pointsToPath(geom.faceOval, sx, sy), addPaint)

            // Punch out eyes, eyebrows, and lips so they stay 100% razor-sharp!
            val clearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
                style = Paint.Style.FILL_AND_STROKE
                strokeWidth = (geom.faceWidth * sx * 0.055f).coerceIn(3f, 12f)
                maskFilter = BlurMaskFilter((mw * 0.012f).coerceIn(2f, 8f), BlurMaskFilter.Blur.NORMAL)
            }
            if (geom.leftEye.size >= 4) canvas.drawPath(pointsToPath(geom.leftEye, sx, sy), clearPaint)
            if (geom.rightEye.size >= 4) canvas.drawPath(pointsToPath(geom.rightEye, sx, sy), clearPaint)
            if (geom.leftBrow.size >= 3) canvas.drawPath(pointsToPath(geom.leftBrow, sx, sy), clearPaint)
            if (geom.rightBrow.size >= 3) canvas.drawPath(pointsToPath(geom.rightBrow, sx, sy), clearPaint)
            if (geom.lipPolygon.size >= 4) canvas.drawPath(pointsToPath(geom.lipPolygon, sx, sy), clearPaint)
        } else if (fallbackFace != null) {
            val rect = RectF(
                fallbackFace.left * mw,
                fallbackFace.top * mh,
                fallbackFace.right * mw,
                fallbackFace.bottom * mh
            )
            canvas.drawOval(rect, addPaint)
        }

        return extractAlphaChannel(maskBmp)
    }

    private fun buildUnderEyeMask(
        mw: Int,
        mh: Int,
        fullW: Int,
        fullH: Int,
        geom: FaceMeshGeometry
    ): FloatArray {
        val maskBmp = Bitmap.createBitmap(mw, mh, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(maskBmp)
        val sx = mw.toFloat() / fullW
        val sy = mh.toFloat() / fullH
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
            maskFilter = BlurMaskFilter((geom.faceWidth * sx * 0.06f).coerceIn(4f, 14f), BlurMaskFilter.Blur.NORMAL)
        }

        for (eye in listOf(geom.leftEye, geom.rightEye)) {
            val center = underEyeCenter(eye, geom.faceHeight) ?: continue
            val eyeW = (eye.maxOf { it.x } - eye.minOf { it.x }).coerceAtLeast(geom.faceWidth * 0.14f)
            val rx = eyeW * 0.55f * sx
            val ry = geom.faceHeight * 0.032f * sy
            val cx = center.x * sx
            val cy = center.y * sy
            canvas.drawOval(RectF(cx - rx, cy - ry, cx + rx, cy + ry), paint)
        }
        return extractAlphaChannel(maskBmp)
    }

    private fun buildLipMask(
        mw: Int,
        mh: Int,
        fullW: Int,
        fullH: Int,
        geom: FaceMeshGeometry
    ): FloatArray {
        val maskBmp = Bitmap.createBitmap(mw, mh, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(maskBmp)
        val sx = mw.toFloat() / fullW
        val sy = mh.toFloat() / fullH
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
            maskFilter = BlurMaskFilter((geom.faceWidth * sx * 0.02f).coerceIn(2f, 6f), BlurMaskFilter.Blur.NORMAL)
        }
        canvas.drawPath(pointsToPath(geom.lipPolygon, sx, sy), paint)
        return extractAlphaChannel(maskBmp)
    }

    private fun applySubtleJawSlimWarp(src: Bitmap, geom: FaceMeshGeometry, strength: Int): Bitmap {
        val w = src.width
        val h = src.height
        val meshW = 16
        val meshH = 16
        val verts = FloatArray((meshW + 1) * (meshH + 1) * 2)

        // Natural studio jaw slimming (max 6.2% of face width — visibly cleaner contour without distortion)
        val maxPullPx = geom.faceWidth * ((strength / 100f) * 0.062f)
        val jawY = geom.faceTop + geom.faceHeight * 0.72f
        val leftJawX = geom.faceLeft + geom.faceWidth * 0.08f
        val rightJawX = geom.faceRight - geom.faceWidth * 0.08f
        val radius = (geom.faceWidth * 0.42f).coerceAtLeast(30f)

        var idx = 0
        for (row in 0..meshH) {
            val y = (row.toFloat() / meshH) * h
            for (col in 0..meshW) {
                val x = (col.toFloat() / meshW) * w
                var nx = x
                // Only warp inner grid vertices so image border stays locked tightly
                if (col in 1 until meshW && row in 1 until meshH) {
                    val dLeft = hypot((x - leftJawX).toDouble(), (y - jawY).toDouble()).toFloat()
                    if (dLeft < radius) {
                        val falloff = exp(-2.8 * (dLeft / radius) * (dLeft / radius)).toFloat()
                        nx += maxPullPx * falloff
                    }
                    val dRight = hypot((x - rightJawX).toDouble(), (y - jawY).toDouble()).toFloat()
                    if (dRight < radius) {
                        val falloff = exp(-2.8 * (dRight / radius) * (dRight / radius)).toFloat()
                        nx -= maxPullPx * falloff
                    }
                }
                verts[idx++] = nx
                verts[idx++] = y
            }
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawBitmapMesh(src, meshW, meshH, verts, 0, null, 0, null)
        return out
    }

    private fun createSoftSkinPixels(pixels: IntArray, w: Int, h: Int): Triple<Int, Int, IntArray> {
        val sw = (w / 2).coerceAtLeast(64)
        val sh = (h / 2).coerceAtLeast(64)
        val srcBmp = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        val small = Bitmap.createScaledBitmap(srcBmp, sw, sh, true)
        srcBmp.recycle()
        val px = IntArray(sw * sh)
        small.getPixels(px, 0, sw, 0, 0, sw, sh)
        small.recycle()

        val tmp = IntArray(sw * sh)
        val r = 6
        val div = r * 2 + 1
        repeat(3) {
            for (y in 0 until sh) {
                val row = y * sw
                var rs = 0; var gs = 0; var bs = 0
                for (i in -r..r) {
                    val c = px[row + i.coerceIn(0, sw - 1)]
                    rs += (c shr 16) and 0xFF; gs += (c shr 8) and 0xFF; bs += c and 0xFF
                }
                for (x in 0 until sw) {
                    tmp[row + x] = (0xFF shl 24) or ((rs / div) shl 16) or ((gs / div) shl 8) or (bs / div)
                    val a = px[row + (x + r + 1).coerceAtMost(sw - 1)]
                    val rem = px[row + (x - r).coerceAtLeast(0)]
                    rs += ((a shr 16) and 0xFF) - ((rem shr 16) and 0xFF)
                    gs += ((a shr 8) and 0xFF) - ((rem shr 8) and 0xFF)
                    bs += (a and 0xFF) - (rem and 0xFF)
                }
            }
            for (x in 0 until sw) {
                var rs = 0; var gs = 0; var bs = 0
                for (i in -r..r) {
                    val c = tmp[i.coerceIn(0, sh - 1) * sw + x]
                    rs += (c shr 16) and 0xFF; gs += (c shr 8) and 0xFF; bs += c and 0xFF
                }
                for (y in 0 until sh) {
                    px[y * sw + x] = (0xFF shl 24) or ((rs / div) shl 16) or ((gs / div) shl 8) or (bs / div)
                    val a = tmp[(y + r + 1).coerceAtMost(sh - 1) * sw + x]
                    val rem = tmp[(y - r).coerceAtLeast(0) * sw + x]
                    rs += ((a shr 16) and 0xFF) - ((rem shr 16) and 0xFF)
                    gs += ((a shr 8) and 0xFF) - ((rem shr 8) and 0xFF)
                    bs += (a and 0xFF) - (rem and 0xFF)
                }
            }
        }
        return Triple(sw, sh, px)
    }

    private fun pointsToPath(points: List<Point2D>, sx: Float, sy: Float): Path {
        val path = Path()
        if (points.isEmpty()) return path
        path.moveTo(points[0].x * sx, points[0].y * sy)
        for (i in 1 until points.size) {
            path.lineTo(points[i].x * sx, points[i].y * sy)
        }
        path.close()
        return path
    }

    private fun extractAlphaChannel(bmp: Bitmap): FloatArray {
        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        bmp.recycle()
        return FloatArray(px.size) { i -> ((px[i] ushr 24) and 0xFF) / 255f }
    }

    private fun underEyeCenter(eyePoints: List<Point2D>, faceHeight: Float): Point2D? {
        if (eyePoints.size < 4) return null
        val cx = eyePoints.map { it.x }.average().toFloat()
        val bottomY = eyePoints.maxOf { it.y }
        return Point2D(cx, bottomY + faceHeight * 0.048f)
    }

    private fun pixelLuma(c: Int): Double {
        val r = (c shr 16) and 0xFF
        val g = (c shr 8) and 0xFF
        val b = c and 0xFF
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }
}
