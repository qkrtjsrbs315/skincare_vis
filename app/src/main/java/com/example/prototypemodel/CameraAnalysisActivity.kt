package com.example.prototypemodel

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.prototypemodel.MLModelHandler

/**
 * 모델을 실제로 사용하는 Activity
 */
class CameraAnalysisActivity : AppCompatActivity() {

    private var modelHandler: MLModelHandler? = null
    private lateinit var cameraPreview: ImageView
    private lateinit var resultText: TextView
    private lateinit var loadingBar: ProgressBar
    private lateinit var backButton: ImageButton
    private var analysisType: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_camera_analysis)

        initializeViews()
        initializeModel()
        setupListeners()

        analysisType = intent.getStringExtra("analysisType")
    }

    private fun initializeViews() {
        cameraPreview = findViewById(R.id.cameraPreview)
        resultText = findViewById(R.id.resultText)
        loadingBar = findViewById(R.id.loadingBar)
        backButton = findViewById(R.id.backButton)
    }

    private fun initializeModel() {
        modelHandler = MLModelHandler(this)
        
        val modelName = "skin_analysis_model.tflite"
        modelHandler?.loadModel(modelName)
        
        Toast.makeText(this, "모델 로드 완료", Toast.LENGTH_SHORT).show()
    }

    private fun setupListeners() {
        backButton.setOnClickListener {
            onBackPressed()
        }
    }

    /**
     * 카메라에서 캡처한 이미지 분석
     */
    fun analyzeImage(bitmap: Bitmap) {
        loadingBar.visibility = android.view.View.VISIBLE
        
        Thread {
            try {
                val results = modelHandler?.analyzeImage(bitmap)
                    ?: throw Exception("Model handler is null")
                
                val analysisResult = modelHandler!!.interpretResults(results)
                
                runOnUiThread {
                    displayResults(analysisResult)
                    loadingBar.visibility = android.view.View.GONE
                }
                
            } catch (e: Exception) {
                e.printStackTrace()
                runOnUiThread {
                    Toast.makeText(
                        this@CameraAnalysisActivity,
                        "분석 실패: ${e.message}",
                        Toast.LENGTH_SHORT
                    ).show()
                    loadingBar.visibility = android.view.View.GONE
                }
            }
        }.start()
    }

    /**
     * 분석 결과 화면에 표시
     */
    private fun displayResults(result: MLModelHandler.SkinAnalysisResult) {
        val resultBuilder = StringBuilder().apply {
            append("=== 피부 분석 결과 ===\n\n")
            append("💧 수분도: ${String.format("%.1f%%", result.moisture)}\n")
            append("💡 유분도: ${String.format("%.1f%%", result.oiliness)}\n")
            append("🔍 피부결 점수: ${String.format("%.1f", result.textureScore)}\n")
            append("⚠️ 민감도: ${String.format("%.0f%%", result.sensitivity * 100)}\n")
            append("🚨 여드름 위험도: ${String.format("%.0f%%", result.acneRisk * 100)}\n\n")
            
            val skinType = determineSkinType(result)
            append("📊 피부 타입: $skinType")
        }
        
        resultText.text = resultBuilder.toString()
    }

    /**
     * 분석 결과로부터 피부 타입 판정
     */
    private fun determineSkinType(result: MLModelHandler.SkinAnalysisResult): String {
        return when {
            result.moisture > 60 && result.oiliness > 40 -> "복합성 피부"
            result.oiliness > 60 -> "지성 피부"
            result.moisture < 40 -> "건성 피부"
            result.moisture > 60 && result.oiliness < 40 -> "중성/민감성 피부"
            else -> "정상 피부"
        }
    }

    /**
     * 레거시 카메라 API로 이미지 캡처할 때
     * 사진을 저장한 후 이 메서드 호출
     */
    fun onPhotoCaptured(imageData: ByteArray) {
        val bitmap = BitmapFactory.decodeByteArray(imageData, 0, imageData.size)
        cameraPreview.setImageBitmap(bitmap)
        analyzeImage(bitmap)
    }

    override fun onDestroy() {
        super.onDestroy()
        modelHandler?.close()
    }
}
