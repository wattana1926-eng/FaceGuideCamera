package com.faceguidecamera.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import com.faceguidecamera.app.settings.ShootingSubjectMode
import kotlin.math.abs

class FaceGuideOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var normalizedFaceBoxes: List<RectF> = emptyList()
    private var isAligned: Boolean = false
    private var holdProgress: Float = 0f
    private var countdownNumber: Int? = null
    private var targetCenterY: Float = 0.37f
    private var subjectMode: ShootingSubjectMode = ShootingSubjectMode.PORTRAIT
    private var horizonRollDeg: Float = 0f

    private val guideOvalPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
        pathEffect = DashPathEffect(floatArrayOf(20f, 14f), 0f)
        color = Color.parseColor("#CCFFFFFF")
    }

    private val alignedOvalPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 10f
        color = Color.parseColor("#00E676")
    }

    private val progressArcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 12f
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#FFD600")
    }

    private val faceBoxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f
        color = Color.parseColor("#FFE082")
    }

    private val countdownTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFD600")
        textSize = 140f
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
        setShadowLayer(12f, 0f, 4f, Color.BLACK)
    }

    private val targetRect = RectF()
    private val drawFaceRect = RectF()

    fun updateOverlay(
        faceBoxes: List<RectF>,
        aligned: Boolean,
        progress: Float,
        countdown: Int? = null,
        guideCenterY: Float = 0.37f,
        mode: ShootingSubjectMode = ShootingSubjectMode.PORTRAIT,
        horizonRollDegrees: Float = 0f
    ) {
        normalizedFaceBoxes = faceBoxes
        isAligned = aligned
        holdProgress = progress.coerceIn(0f, 1f)
        countdownNumber = countdown
        targetCenterY = guideCenterY
        subjectMode = mode
        horizonRollDeg = horizonRollDegrees
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val cx = w * 0.5f

        when (subjectMode) {
            ShootingSubjectMode.LANDSCAPE -> {
                val cy = h * 0.5f
                val lineHalf = w * 0.36f
                // Reference level horizon line (dashed white)
                canvas.drawLine(cx - lineHalf, cy, cx + lineHalf, cy, guideOvalPaint)
                // Live spirit-level horizon line tilted by current phone roll
                canvas.save()
                canvas.rotate(-horizonRollDeg.coerceIn(-35f, 35f), cx, cy)
                val levelPaint = if (isAligned || abs(horizonRollDeg) <= 6f) alignedOvalPaint else faceBoxPaint
                canvas.drawLine(cx - lineHalf * 0.85f, cy, cx + lineHalf * 0.85f, cy, levelPaint)
                canvas.drawCircle(cx, cy, 18f, levelPaint)
                canvas.restore()

                val count = countdownNumber
                if (isAligned && count != null) {
                    canvas.drawText(count.toString(), cx, cy + 160f, countdownTextPaint)
                }
                return
            }

            ShootingSubjectMode.FOOD, ShootingSubjectMode.OBJECT -> {
                val boxSize = minOf(w, h) * 0.62f
                val cy = h * 0.5f
                targetRect.set(cx - boxSize / 2f, cy - boxSize / 2f, cx + boxSize / 2f, cy + boxSize / 2f)
                canvas.drawRoundRect(targetRect, 36f, 36f, if (isAligned) alignedOvalPaint else guideOvalPaint)

                if (isAligned && holdProgress > 0f) {
                    canvas.drawArc(targetRect, -90f, 360f * holdProgress, false, progressArcPaint)
                }

                faceBoxPaint.color = if (isAligned) Color.parseColor("#00E676") else Color.parseColor("#FFE082")
                for (box in normalizedFaceBoxes) {
                    drawFaceRect.set(box.left * w, box.top * h, box.right * w, box.bottom * h)
                    canvas.drawRoundRect(drawFaceRect, 18f, 18f, faceBoxPaint)
                }

                val count = countdownNumber
                if (isAligned && count != null) {
                    canvas.drawText(count.toString(), cx, cy + 48f, countdownTextPaint)
                }
                return
            }

            ShootingSubjectMode.PORTRAIT -> {
                val isGroup = normalizedFaceBoxes.size >= 2
                val ovalW = if (isGroup) w * 0.80f else w * 0.50f
                val ovalH = if (isGroup) h * 0.62f else ovalW * 1.28f
                val cy = if (isGroup) h * 0.46f else h * targetCenterY
                targetRect.set(cx - ovalW / 2f, cy - ovalH / 2f, cx + ovalW / 2f, cy + ovalH / 2f)

                if (isGroup) {
                    canvas.drawRoundRect(targetRect, 48f, 48f, if (isAligned) alignedOvalPaint else guideOvalPaint)
                } else {
                    canvas.drawOval(targetRect, if (isAligned) alignedOvalPaint else guideOvalPaint)
                }

                if (isAligned && holdProgress > 0f) {
                    canvas.drawArc(targetRect, -90f, 360f * holdProgress, false, progressArcPaint)
                }

                faceBoxPaint.color = if (isAligned) Color.parseColor("#00E676") else Color.parseColor("#FFE082")
                for (box in normalizedFaceBoxes) {
                    drawFaceRect.set(box.left * w, box.top * h, box.right * w, box.bottom * h)
                    canvas.drawRoundRect(drawFaceRect, 18f, 18f, faceBoxPaint)
                }

                val count = countdownNumber
                if (isAligned && count != null) {
                    canvas.drawText(count.toString(), cx, cy + 48f, countdownTextPaint)
                }
            }
        }
    }
}
