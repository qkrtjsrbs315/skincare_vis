package com.example.prototypemodel

import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.prototypemodel.segmentation.SelfieSegmenter
import java.io.File

class SkinAnalysisActivity : AppCompatActivity() {

    private lateinit var imagePreview: ImageView
    private lateinit var analyzeButton: View
    private lateinit var backButton: ImageButton

    private var classifier: SkinTroubleClassifier? = null
    private var segmenter: SelfieSegmenter? = null
    private var selectedBitmap: Bitmap? = null

    object ImageStore {
        var bitmap: Bitmap? = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_skin_analysis)

        imagePreview = findViewById(R.id.imagePreview)
        analyzeButton = findViewById(R.id.analyzeButton)
        backButton = findViewById(R.id.backButton)

        backButton.setOnClickListener { finish() }
        analyzeButton.setOnClickListener { onAnalyzeClicked() }

        classifier = SkinTroubleClassifier(this).also {
            try {
                it.load()
            } catch (e: Exception) {
                Log.e(TAG, "model load failed", e)
                Toast.makeText(this, "모델 로드 실패: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }

        // MediaPipe 셀피 멀티클래스 세그멘터 — 분석 입력 전처리에서 얼굴 영역만 남길 때 사용.
        // 모델 에셋이 없으면 내부적으로 graceful fallback(마스킹 생략)된다.
        segmenter = SelfieSegmenter(this)

        val path = intent.getStringExtra(FaceCaptureActivity.EXTRA_CAPTURED_PATH)
        if (path == null) {
            launchFaceCapture()
        } else {
            loadCapturedImage(path)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        classifier?.close()
        classifier = null
        segmenter?.close()
        segmenter = null
    }

    private fun launchFaceCapture() {
        startActivity(Intent(this, FaceCaptureActivity::class.java))
        finish()
    }

    private fun loadCapturedImage(path: String) {
        val bitmap = ImageLoader.loadFromFile(File(path))
        if (bitmap == null) {
            Toast.makeText(this, "촬영 이미지를 불러오지 못했습니다", Toast.LENGTH_SHORT).show()
            launchFaceCapture()
            return
        }
        selectedBitmap = bitmap
        imagePreview.setImageBitmap(bitmap)
    }

    private fun onAnalyzeClicked() {
        val bitmap = selectedBitmap
        if (bitmap == null) {
            Toast.makeText(this, "사진이 없습니다. 다시 촬영해주세요.", Toast.LENGTH_SHORT).show()
            launchFaceCapture()
            return
        }
        val classifier = this.classifier
        if (classifier == null) {
            Toast.makeText(this, "모델이 준비되지 않았습니다", Toast.LENGTH_SHORT).show()
            return
        }

        try {
            // 전처리: 세그멘테이션으로 배경/머리/옷을 제거하고 얼굴 피부 영역만 남겨 분류기에 입력한다.
            // 세그멘터 모델이 없으면 maskFace()가 원본을 그대로 반환한다.
            val classifierInput = segmenter?.maskFace(bitmap) ?: bitmap
            if (classifierInput !== bitmap) {
                imagePreview.setImageBitmap(classifierInput)
            }
            val result = classifier.classify(classifierInput)
            // 노화(aging) 파이프라인은 얼굴 정렬을 위해 전체 얼굴이 필요하므로 원본을 넘긴다.
            ImageStore.bitmap = bitmap
            startActivity(
                Intent(this, AnalysisResultActivity::class.java).apply {
                    putExtra("analysisType", "skin_trouble")
                    putExtra("confidences", result.confidences)
                    putExtra("logits", result.debug.logits)
                }
            )
        } catch (e: Exception) {
            Log.e(TAG, "inference failed", e)
            Toast.makeText(this, "분석 실패: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        private const val TAG = "SkinAnalysis"
    }
}
