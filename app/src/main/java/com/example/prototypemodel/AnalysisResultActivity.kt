package com.example.prototypemodel

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.prototypemodel.aging.AgingModelHandler
import com.example.prototypemodel.aging.FaceAligner
import com.example.prototypemodel.aging.FaceNotFoundException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.exp

class AnalysisResultActivity : AppCompatActivity() {

    private lateinit var backButton: ImageButton
    private lateinit var resultTitleText: TextView

    private lateinit var hexamapState: View
    private lateinit var radarChart: RadarChartView
    private lateinit var topClassText: TextView
    private lateinit var confidenceBars: List<ProgressBar>
    private lateinit var confidenceBarPcts: List<TextView>

    private lateinit var comparisonState: View
    private lateinit var resultImagePreview: ImageView
    private lateinit var futureImagePreview: ImageView
    private lateinit var futureLoadingLayer: View
    private lateinit var futurePlaceholder: TextView
    private lateinit var ageStatusText: TextView

    private lateinit var nextPill: View
    private lateinit var resetPill: View
    private lateinit var resultPill: View
    private lateinit var resultPillText: TextView

    private var currentConfidences: FloatArray = FloatArray(0)
    private var currentSeverities: FloatArray = FloatArray(0)
    private var futureBitmap: Bitmap? = null
    private var agingDone = false
    private var agingFailed = false
    private var showingComparison = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_analysis_result)

        backButton = findViewById(R.id.backButton)
        resultTitleText = findViewById(R.id.resultTitleText)

        hexamapState = findViewById(R.id.hexamapState)
        radarChart = findViewById(R.id.radarChart)
        topClassText = findViewById(R.id.topClassText)

        confidenceBars = listOf(
            findViewById(R.id.confBar0),
            findViewById(R.id.confBar1),
            findViewById(R.id.confBar2),
            findViewById(R.id.confBar3),
            findViewById(R.id.confBar4),
        )
        confidenceBarPcts = listOf(
            findViewById(R.id.confPct0),
            findViewById(R.id.confPct1),
            findViewById(R.id.confPct2),
            findViewById(R.id.confPct3),
            findViewById(R.id.confPct4),
        )
        val barLabels = listOf<TextView>(
            findViewById(R.id.confLabel0),
            findViewById(R.id.confLabel1),
            findViewById(R.id.confLabel2),
            findViewById(R.id.confLabel3),
            findViewById(R.id.confLabel4),
        )
        SkinTroubleClassifier.LABELS_KO.forEachIndexed { i, name -> barLabels[i].text = name }

        comparisonState = findViewById(R.id.comparisonState)
        resultImagePreview = findViewById(R.id.resultImagePreview)
        futureImagePreview = findViewById(R.id.futureImagePreview)
        futureLoadingLayer = findViewById(R.id.futureLoadingLayer)
        futurePlaceholder = findViewById(R.id.futurePlaceholder)
        ageStatusText = findViewById(R.id.ageStatusText)

        nextPill = findViewById(R.id.nextPill)
        resetPill = findViewById(R.id.resetPill)
        resultPill = findViewById(R.id.resultPill)
        resultPillText = findViewById(R.id.resultPillText)

        radarChart.setLabels(SkinTroubleClassifier.LABELS_KO.toList())

        // Default: level 1 for every axis until real confidences arrive.
        radarChart.setSeries(
            listOf(
                radarChart.seriesFromLevels(
                    IntArray(SkinTroubleClassifier.NUM_CLASSES) { 1 },
                    Color.parseColor("#33F48FB1"),
                    Color.parseColor("#F48FB1"),
                    "Default"
                )
            )
        )
        updateConfidenceBars(FloatArray(SkinTroubleClassifier.NUM_CLASSES))

        backButton.setOnClickListener { onBackPressedDispatcher.onBackPressed() }
        nextPill.setOnClickListener { showComparison() }
        resetPill.setOnClickListener { resetDiagnosis() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (showingComparison) showHexamap() else resetDiagnosis()
            }
        })

        SkinAnalysisActivity.ImageStore.bitmap?.let { resultImagePreview.setImageBitmap(it) }
        bindResults()
        showHexamap()
        startAgingPipeline()
    }

    private fun bindResults() {
        val confidences = intent.getFloatArrayExtra("confidences")
        val logits = intent.getFloatArrayExtra("logits")
        if (confidences == null || confidences.size != SkinTroubleClassifier.NUM_CLASSES) {
            resultPillText.text = "결과"
            topClassText.text = "분석 결과를 불러오지 못했어요 (기본값 Lv.1)"
            // Keep the default level-1 series already set in onCreate().
            return
        }
        currentConfidences = confidences
        // Independent per-class severity: sigmoid of logits if available, otherwise
        // fall back to softmax confidences (which collapses to one dominant axis).
        currentSeverities = if (logits != null && logits.size == SkinTroubleClassifier.NUM_CLASSES) {
            FloatArray(logits.size) { sigmoid(logits[it]) }
        } else {
            confidences.copyOf()
        }
        drawRadar()
        updateTopClassText()
        updateResultPill()
    }

    private fun drawRadar() {
        if (currentSeverities.isEmpty()) return
        val levels = radarChart.confidencesToLevels(currentSeverities)
        val series = radarChart.seriesFromLevels(
            levels = levels,
            fillColor = Color.parseColor("#33F48FB1"),
            strokeColor = Color.parseColor("#F48FB1"),
            label = "Current"
        )
        radarChart.setSeries(listOf(series))
        radarChart.setVertexConfidences(currentSeverities)
        updateConfidenceBars(currentSeverities)
    }

    private fun updateConfidenceBars(values: FloatArray) {
        for (i in confidenceBars.indices) {
            val v = values.getOrNull(i)?.coerceIn(0f, 1f) ?: 0f
            val pct = (v * 100f).toInt()
            confidenceBars[i].progress = pct
            confidenceBarPcts[i].text = String.format(Locale.US, "%d%%", pct)
        }
    }

    private fun updateTopClassText() {
        if (currentSeverities.isEmpty()) return
        val topIdx = currentSeverities.indices.maxByOrNull { currentSeverities[it] } ?: return
        val level = radarChart.confidencesToLevels(currentSeverities)[topIdx]
        val label = SkinTroubleClassifier.LABELS_KO[topIdx]
        topClassText.text = String.format(Locale.US, "가장 두드러진 트러블: %s · Lv.%d", label, level)
    }

    private fun updateResultPill() {
        if (currentSeverities.isEmpty()) return
        val topIdx = currentSeverities.indices.maxByOrNull { currentSeverities[it] } ?: return
        val level = radarChart.confidencesToLevels(currentSeverities)[topIdx]
        val label = SkinTroubleClassifier.LABELS_KO[topIdx]
        resultPillText.text = String.format(Locale.US, "%s Lv.%d", label, level)
    }

    private fun sigmoid(x: Float): Float = (1.0 / (1.0 + exp(-x.toDouble()))).toFloat()

    private fun showHexamap() {
        showingComparison = false
        resultTitleText.text = "피부 상태 지도"
        hexamapState.visibility = View.VISIBLE
        comparisonState.visibility = View.GONE
        nextPill.visibility = View.VISIBLE
        resetPill.visibility = View.GONE
    }

    private fun showComparison() {
        showingComparison = true
        resultTitleText.text = "현재 vs 10년 후"
        hexamapState.visibility = View.GONE
        comparisonState.visibility = View.VISIBLE
        nextPill.visibility = View.GONE
        resetPill.visibility = View.VISIBLE

        when {
            agingDone -> {
                futureLoadingLayer.visibility = View.GONE
                ageStatusText.text = "10년 후 예측 완료"
            }
            agingFailed -> {
                futureLoadingLayer.visibility = View.VISIBLE
            }
            else -> {
                futureLoadingLayer.visibility = View.VISIBLE
                ageStatusText.text = "10년 후 모습을 예측하고 있어요"
            }
        }
    }

    private fun startAgingPipeline() {
        val source = SkinAnalysisActivity.ImageStore.bitmap
        if (source == null) {
            agingFailed = true
            futurePlaceholder.text = "원본 이미지를 찾을 수 없어요"
            ageStatusText.text = ""
            return
        }
        futurePlaceholder.text = "얼굴 정렬 중..."

        lifecycleScope.launch {
            val aligned = withContext(Dispatchers.Default) {
                runCatching { FaceAligner.alignFace(applicationContext, source, AgingModelHandler.INPUT_SIZE) }
            }
            val alignedFace = aligned.getOrElse { e ->
                onAgingFailed(e); return@launch
            }
            futurePlaceholder.text = "모델 로딩 중..."

            val handler = withContext(Dispatchers.IO) {
                runCatching { AgingModelHandler(applicationContext) }
            }
            val agingHandler = handler.getOrElse { e ->
                onAgingFailed(e); return@launch
            }

            futurePlaceholder.text = "10년 후 이미지 생성 중..."
            // 1) SAM 추론 → 정렬된 정사각형 얼굴(512x512). 2) 정렬 역변환으로 원본 위에 합성해
            //    얼굴 비율/크기/위치와 배경이 입력 이미지와 일치하는 최종 이미지를 만든다.
            val composited = withContext(Dispatchers.Default) {
                runCatching {
                    val aged = agingHandler.age(alignedFace.bitmap)
                    // alignedFace.bitmap(원본 정렬 크롭)을 컬러 레퍼런스로 넘겨 SAM 특유의 피부톤·
                    // 밝기 드리프트를 원본에 맞춰 보정 → 페더 경계의 얼굴 잔상이 사라진다.
                    val pasted = FaceAligner.pasteBack(
                        original = source,
                        processed = aged,
                        quad = alignedFace.quad,
                        colorReference = alignedFace.bitmap,
                        faceOval = alignedFace.faceOval,
                    )
                    aged.recycle()
                    pasted
                }
            }
            agingHandler.close()
            val resultBitmap = composited.getOrElse { e ->
                onAgingFailed(e); return@launch
            }

            futureBitmap = resultBitmap
            futureImagePreview.setImageBitmap(resultBitmap)
            agingDone = true
            if (showingComparison) {
                futureLoadingLayer.visibility = View.GONE
                ageStatusText.text = "10년 후 예측 완료"
            }
        }
    }

    private fun onAgingFailed(e: Throwable) {
        Log.e(TAG, "aging pipeline failed", e)
        agingFailed = true
        futurePlaceholder.text = when (e) {
            is FaceNotFoundException -> "얼굴을 찾지 못했어요"
            else -> "예측 실패"
        }
        if (showingComparison) {
            ageStatusText.text = e.message ?: ""
            Toast.makeText(this, "10년 후 예측에 실패했어요", Toast.LENGTH_SHORT).show()
        }
    }

    private fun resetDiagnosis() {
        // Clear ImageView refs before recycling so the exit transition can't
        // draw a recycled bitmap and crash. Actual recycle happens in onDestroy.
        futureImagePreview.setImageBitmap(null)
        resultImagePreview.setImageBitmap(null)
        SkinAnalysisActivity.ImageStore.bitmap = null
        val intent = Intent(this, FaceCaptureActivity::class.java)
        intent.flags = Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK
        startActivity(intent)
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        futureImagePreview.setImageBitmap(null)
        futureBitmap?.recycle()
        futureBitmap = null
    }

    companion object {
        private const val TAG = "AnalysisResult"
    }
}
