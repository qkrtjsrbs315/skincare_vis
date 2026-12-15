package com.example.prototypemodel

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

class FaceGuideOverlay @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    /** Guide fit state: null = no face detected (neutral), true = inside guide (green), false = off (red). */
    private var faceFit: Boolean? = null

    private val ovalPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f
        pathEffect = DashPathEffect(floatArrayOf(18f, 14f), 0f)
    }

    private val bracketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
        strokeCap = Paint.Cap.ROUND
    }

    private val crossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
    }

    private val ovalRect = RectF()
    private val path = Path()

    /**
     * Feeds the detected face's bounding box (normalized [0,1] to the camera frame, upright) so the
     * overlay can colour the guide. Pass null when no face is detected. The fit test is done in
     * normalized space against the same oval fractions used for drawing; a generous tolerance
     * absorbs the small preview crop/aspect mismatch (exact pixel mapping isn't needed for a guide).
     */
    fun setFaceBox(box: RectF?) {
        val newState: Boolean? = if (box == null) null else isInsideGuide(box)
        if (newState != faceFit) {
            faceFit = newState
            postInvalidate()
        }
    }

    /** True only when a face is currently detected and fits the guide (the guide is green). */
    fun isFaceFitting(): Boolean = faceFit == true

    private fun isInsideGuide(box: RectF): Boolean {
        val ovalL = OVAL_CX - OVAL_HALF_W
        val ovalR = OVAL_CX + OVAL_HALF_W
        val ovalT = OVAL_CY - OVAL_HALF_H
        val ovalB = OVAL_CY + OVAL_HALF_H

        val withinBounds = box.left >= ovalL - TOLERANCE &&
            box.right <= ovalR + TOLERANCE &&
            box.top >= ovalT - TOLERANCE &&
            box.bottom <= ovalB + TOLERANCE
        // Reject too-small (far) faces so "fit" means the face actually fills the guide.
        val bigEnough = box.width() >= (OVAL_HALF_W * 2f) * MIN_FILL &&
            box.height() >= (OVAL_HALF_H * 2f) * MIN_FILL
        return withinBounds && bigEnough
    }

    private fun colorForState(): Int = when (faceFit) {
        true -> COLOR_FIT
        false -> COLOR_MISFIT
        null -> COLOR_NEUTRAL
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val w = width.toFloat()
        val h = height.toFloat()

        val color = colorForState()
        ovalPaint.color = color
        bracketPaint.color = color
        // Cross stays subtle: same hue, lower alpha.
        crossPaint.color = (color and 0x00FFFFFF) or (0x88 shl 24)

        val ovalW = w * (OVAL_HALF_W * 2f)
        val ovalH = h * (OVAL_HALF_H * 2f)
        val cx = w * OVAL_CX
        val cy = h * OVAL_CY
        ovalRect.set(cx - ovalW / 2f, cy - ovalH / 2f, cx + ovalW / 2f, cy + ovalH / 2f)

        path.reset()
        path.addOval(ovalRect, Path.Direction.CW)
        canvas.drawPath(path, ovalPaint)

        canvas.drawLine(ovalRect.left, cy, ovalRect.right, cy, crossPaint)
        canvas.drawLine(cx, ovalRect.top, cx, ovalRect.bottom, crossPaint)

        val bracketLen = w * 0.08f
        val margin = w * 0.06f
        val topY = h * 0.10f
        val bottomY = h * 0.86f

        canvas.drawLine(margin, topY, margin + bracketLen, topY, bracketPaint)
        canvas.drawLine(margin, topY, margin, topY + bracketLen, bracketPaint)

        canvas.drawLine(w - margin, topY, w - margin - bracketLen, topY, bracketPaint)
        canvas.drawLine(w - margin, topY, w - margin, topY + bracketLen, bracketPaint)

        canvas.drawLine(margin, bottomY, margin + bracketLen, bottomY, bracketPaint)
        canvas.drawLine(margin, bottomY, margin, bottomY - bracketLen, bracketPaint)

        canvas.drawLine(w - margin, bottomY, w - margin - bracketLen, bottomY, bracketPaint)
        canvas.drawLine(w - margin, bottomY, w - margin, bottomY - bracketLen, bracketPaint)
    }

    companion object {
        // Guide oval geometry as fractions of the view (must match the drawing math below).
        // Narrower + taller than before for a more elongated, face-shaped ellipse.
        // Shrunk (~78%) so the target face is smaller in frame, prompting the user to shoot from
        // further away — this reduces the close-up perspective distortion of selfies.
        private const val OVAL_CX = 0.5f
        private const val OVAL_CY = 0.46f
        private const val OVAL_HALF_W = 0.21f // half of 0.42
        private const val OVAL_HALF_H = 0.26f // half of 0.52

        // Fit tolerances in normalized units.
        private const val TOLERANCE = 0.10f
        private const val MIN_FILL = 0.45f

        private val COLOR_NEUTRAL = Color.parseColor("#B8E6D9")
        private val COLOR_FIT = Color.parseColor("#00E676")
        private val COLOR_MISFIT = Color.parseColor("#FF5252")
    }
}
