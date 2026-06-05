package com.example.prototypemodel

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.util.AttributeSet
import android.view.View

class BoundingBoxOverlay @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private var detections: List<YoloV8Detector.Detection> = emptyList()

    private val boxPaint = Paint().apply {
        color = Color.parseColor("#00E676")
        style = Paint.Style.STROKE
        strokeWidth = 6f
    }

    private val textBgPaint = Paint().apply {
        color = Color.parseColor("#00E676")
        style = Paint.Style.FILL
    }

    private val textPaint = Paint().apply {
        color = Color.BLACK
        textSize = 38f
        isAntiAlias = true
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }

    fun setDetections(items: List<YoloV8Detector.Detection>) {
        detections = items
        postInvalidate()
    }

    fun clear() {
        detections = emptyList()
        postInvalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (detections.isEmpty()) return

        val w = width.toFloat()
        val h = height.toFloat()
        val textBounds = Rect()

        for (d in detections) {
            val left = d.box[0] * w
            val top = d.box[1] * h
            val right = d.box[2] * w
            val bottom = d.box[3] * h

            canvas.drawRect(left, top, right, bottom, boxPaint)

            val label = "${d.label} ${(d.score * 100).toInt()}%"
            textPaint.getTextBounds(label, 0, label.length, textBounds)
            val padding = 8f
            val textTop = (top - textBounds.height() - padding * 2).coerceAtLeast(0f)
            canvas.drawRect(
                left,
                textTop,
                left + textBounds.width() + padding * 2,
                textTop + textBounds.height() + padding * 2,
                textBgPaint,
            )
            canvas.drawText(
                label,
                left + padding,
                textTop + textBounds.height() + padding,
                textPaint,
            )
        }
    }
}