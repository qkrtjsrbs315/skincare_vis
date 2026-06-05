package com.example.prototypemodel

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class RadarChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    data class Series(
        val values: FloatArray,
        val fillColor: Int,
        val strokeColor: Int,
        val label: String
    )

    private var labels: List<String> = emptyList()
    private var series: List<Series> = emptyList()

    /** Number of confidence levels / rings. */
    private val levelCount = 5

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.4f
        color = Color.parseColor("#F1C3CE")
    }
    private val spokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f
        color = Color.parseColor("#F5D6DC")
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2A2A2A")
        textAlign = Paint.Align.CENTER
        textSize = 30f
        isFakeBoldText = true
    }
    private val levelLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#C2185B")
        textAlign = Paint.Align.CENTER
        textSize = 20f
        isFakeBoldText = true
    }
    private val vertexLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFFFFF")
        textAlign = Paint.Align.CENTER
        textSize = 22f
        isFakeBoldText = true
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }
    private val vertexPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val vertexPctPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#C2185B")
        textAlign = Paint.Align.CENTER
        textSize = 24f
        isFakeBoldText = true
    }
    private val vertexPctBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#F2FFFFFF")
    }

    private val path = Path()
    private var rawConfidences: FloatArray? = null

    fun setLabels(labels: List<String>) {
        this.labels = labels
        invalidate()
    }

    fun setSeries(seriesList: List<Series>) {
        this.series = seriesList
        invalidate()
    }

    /** Per-axis raw probability (0..1), used to draw "%" labels at each vertex. */
    fun setVertexConfidences(confidences: FloatArray?) {
        rawConfidences = confidences?.copyOf()
        invalidate()
    }

    /**
     * Discretize raw confidences (0..1) into [1..levelCount] using ceil per
     * 1/levelCount band (e.g. 0..0.2 → 1, 0.2001..0.4 → 2, ..., 0.8001..1.0 → 5).
     * Default to level 1 for values <= 0.
     */
    fun confidencesToLevels(confidences: FloatArray): IntArray {
        return IntArray(confidences.size) { i ->
            val v = confidences[i].coerceIn(0f, 1f)
            val raw = ceil(v.toDouble() * levelCount).toInt()
            raw.coerceIn(1, levelCount)
        }
    }

    /**
     * Build a Series from level values (1..levelCount). Each level maps to
     * level/levelCount on the chart radius.
     */
    fun seriesFromLevels(levels: IntArray, fillColor: Int, strokeColor: Int, label: String): Series {
        val values = FloatArray(levels.size) { i ->
            (levels[i].coerceIn(1, levelCount).toFloat()) / levelCount.toFloat()
        }
        return Series(values, fillColor, strokeColor, label)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val n = labels.size
        if (n < 3) return

        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h / 2f
        // Reserve outer space for axis labels and the per-vertex % chips.
        val radius = min(w, h) / 2f - 110f

        val angles = FloatArray(n) { i ->
            (-Math.PI / 2f + 2f * Math.PI * i / n).toFloat()
        }

        // Concentric polygons, one per level.
        for (r in 1..levelCount) {
            val rr = radius * (r.toFloat() / levelCount)
            path.reset()
            for (i in 0 until n) {
                val px = cx + rr * cos(angles[i])
                val py = cy + rr * sin(angles[i])
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            path.close()
            canvas.drawPath(path, gridPaint)
        }

        // Spokes.
        for (i in 0 until n) {
            val px = cx + radius * cos(angles[i])
            val py = cy + radius * sin(angles[i])
            canvas.drawLine(cx, cy, px, py, spokePaint)
        }

        // Level numbers on the top spoke (1..5).
        val topAngle = angles[0]
        for (r in 1..levelCount) {
            val rr = radius * (r.toFloat() / levelCount)
            val px = cx + rr * cos(topAngle) + 14f
            val py = cy + rr * sin(topAngle) -
                    (levelLabelPaint.descent() + levelLabelPaint.ascent()) / 2f
            canvas.drawText(r.toString(), px, py, levelLabelPaint)
        }

        // Series polygons.
        for (s in series) {
            require(s.values.size == n) { "Series size mismatch: ${s.values.size} vs $n" }
            path.reset()
            for (i in 0 until n) {
                val v = s.values[i].coerceIn(0f, 1f)
                val rr = radius * v
                val px = cx + rr * cos(angles[i])
                val py = cy + rr * sin(angles[i])
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            path.close()
            fillPaint.color = s.fillColor
            canvas.drawPath(path, fillPaint)
            strokePaint.color = s.strokeColor
            canvas.drawPath(path, strokePaint)

            // Vertex chips with level number inside.
            vertexPaint.color = s.strokeColor
            for (i in 0 until n) {
                val v = s.values[i].coerceIn(0f, 1f)
                val rr = radius * v
                val px = cx + rr * cos(angles[i])
                val py = cy + rr * sin(angles[i])
                canvas.drawCircle(px, py, 16f, vertexPaint)
                val levelNum = (v * levelCount).toInt().coerceIn(1, levelCount)
                val ty = py - (vertexLabelPaint.descent() + vertexLabelPaint.ascent()) / 2f
                canvas.drawText(levelNum.toString(), px, ty, vertexLabelPaint)
            }
        }

        // Axis labels around the perimeter.
        val labelRadius = radius + 36f
        for (i in 0 until n) {
            val px = cx + labelRadius * cos(angles[i])
            val py = cy + labelRadius * sin(angles[i]) -
                    (labelPaint.descent() + labelPaint.ascent()) / 2f
            canvas.drawText(labels[i], px, py, labelPaint)
        }

        // Per-vertex probability % labels (only when we have raw confidences).
        val confs = rawConfidences
        if (confs != null && confs.size == n) {
            val pctRadius = radius + 78f
            for (i in 0 until n) {
                val pct = (confs[i].coerceIn(0f, 1f) * 100f).toInt()
                val text = "$pct%"
                val px = cx + pctRadius * cos(angles[i])
                val py = cy + pctRadius * sin(angles[i]) -
                        (vertexPctPaint.descent() + vertexPctPaint.ascent()) / 2f
                val halfW = vertexPctPaint.measureText(text) / 2f + 8f
                val halfH = (vertexPctPaint.textSize) / 2f + 6f
                canvas.drawRoundRect(
                    px - halfW, py - halfH - vertexPctPaint.textSize * 0.25f,
                    px + halfW, py + halfH - vertexPctPaint.textSize * 0.25f,
                    halfH, halfH, vertexPctBgPaint
                )
                canvas.drawText(text, px, py, vertexPctPaint)
            }
        }
    }
}
