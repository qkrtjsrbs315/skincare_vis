package com.example.prototypemodel

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.prototypemodel.aging.AgingModelHandler
import com.example.prototypemodel.aging.FaceAligner
import com.example.prototypemodel.aging.FaceNotFoundException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AgingActivity : AppCompatActivity() {

    private lateinit var inputImage: ImageView
    private lateinit var outputImage: ImageView
    private lateinit var statusText: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var pickButton: Button
    private lateinit var runButton: Button
    private lateinit var backButton: ImageButton

    private var sourceBitmap: Bitmap? = null
    private var modelHandler: AgingModelHandler? = null
    private var modelLoading = false
    private var inferenceRunning = false

    private val pickImageLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri: Uri? ->
        if (uri != null) loadImage(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_aging)

        inputImage = findViewById(R.id.inputImage)
        outputImage = findViewById(R.id.outputImage)
        statusText = findViewById(R.id.statusText)
        progressBar = findViewById(R.id.progressBar)
        pickButton = findViewById(R.id.pickButton)
        runButton = findViewById(R.id.runButton)
        backButton = findViewById(R.id.backButton)

        backButton.setOnClickListener { finish() }
        pickButton.setOnClickListener { pickImageLauncher.launch("image/*") }
        runButton.setOnClickListener { runAging() }

        loadModel()
    }

    private fun loadModel() {
        if (modelHandler != null || modelLoading) return
        modelLoading = true
        statusText.text = "모델 로드 중..."
        progressBar.visibility = View.VISIBLE
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { AgingModelHandler(applicationContext) }
            }
            modelLoading = false
            progressBar.visibility = View.GONE
            result.onSuccess {
                modelHandler = it
                statusText.text = "사진을 선택하세요"
                updateRunButtonState()
            }.onFailure {
                Log.e(TAG, "Model load failed", it)
                statusText.text = "모델 로드 실패: ${it.message}"
                Toast.makeText(this@AgingActivity, "모델 로드 실패", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun loadImage(uri: Uri) {
        lifecycleScope.launch {
            val bmp = withContext(Dispatchers.IO) {
                runCatching { decodeBitmap(uri) }
            }
            bmp.onSuccess {
                sourceBitmap = it
                inputImage.setImageBitmap(it)
                outputImage.setImageBitmap(null)
                statusText.text = if (modelHandler == null) "모델 로드 중..." else "변환 준비 완료"
                updateRunButtonState()
            }.onFailure {
                Log.e(TAG, "Image decode failed", it)
                Toast.makeText(this@AgingActivity, "이미지를 불러오지 못했습니다", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun decodeBitmap(uri: Uri): Bitmap {
        val bmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val src = ImageDecoder.createSource(contentResolver, uri)
            ImageDecoder.decodeBitmap(src) { decoder, _, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.isMutableRequired = false
            }
        } else {
            @Suppress("DEPRECATION")
            MediaStore.Images.Media.getBitmap(contentResolver, uri)
        }
        // Ensure ARGB_8888 — ML Kit & PyTorch helpers expect this config.
        return if (bmp.config == Bitmap.Config.ARGB_8888) bmp
        else bmp.copy(Bitmap.Config.ARGB_8888, false)
    }

    private fun runAging() {
        val src = sourceBitmap ?: return
        val handler = modelHandler ?: return
        if (inferenceRunning) return
        inferenceRunning = true
        setUiBusy(true)
        statusText.text = "얼굴 검출 및 정렬 중..."

        lifecycleScope.launch {
            val result = withContext(Dispatchers.Default) {
                runCatching {
                    // alignFace returns the 256 crop + the FFHQ quad + face-oval, so the aged face
                    // can be composited back onto the original photo.
                    val af = FaceAligner.alignFace(applicationContext, src, AgingModelHandler.INPUT_SIZE)
                    val start = System.currentTimeMillis()
                    val aged = handler.age(af.bitmap)
                    // Pin the generated face's eye/nose/mouth proportions to the input face's, so the
                    // model's geometric drift doesn't change the feature sizes/positions.
                    val matched = FaceAligner.matchFeatureGeometry(applicationContext, aged, af.bitmap)
                    if (matched !== aged) aged.recycle()
                    // Composite the aged face back onto the original photo: upscaled + sharpened,
                    // colour-matched to the input crop, and masked to the face contour with a soft
                    // edge — so the result blends naturally instead of showing a bare square crop.
                    val composite = FaceAligner.pasteBack(
                        original = src,
                        processed = matched,
                        quad = af.quad,
                        colorReference = af.bitmap,
                        faceOval = af.faceOval,
                    )
                    matched.recycle()
                    af.bitmap.recycle()
                    val elapsed = System.currentTimeMillis() - start
                    composite to elapsed
                }
            }
            inferenceRunning = false
            setUiBusy(false)
            result.onSuccess { (bmp, elapsed) ->
                outputImage.setImageBitmap(bmp)
                statusText.text = "완료 · ${elapsed}ms"
            }.onFailure { error ->
                Log.e(TAG, "Aging inference failed", error)
                statusText.text = when (error) {
                    is FaceNotFoundException -> error.message ?: "얼굴을 찾지 못했어요"
                    else -> "분석 실패: ${error.message}"
                }
            }
        }
    }

    private fun setUiBusy(busy: Boolean) {
        progressBar.visibility = if (busy) View.VISIBLE else View.GONE
        pickButton.isEnabled = !busy
        pickButton.alpha = if (busy) 0.5f else 1f
        if (busy) {
            runButton.isEnabled = false
            runButton.alpha = 0.5f
        } else {
            updateRunButtonState()
        }
    }

    private fun updateRunButtonState() {
        val ready = sourceBitmap != null && modelHandler != null && !inferenceRunning
        runButton.isEnabled = ready
        runButton.alpha = if (ready) 1f else 0.5f
    }

    override fun onDestroy() {
        super.onDestroy()
        modelHandler?.close()
        modelHandler = null
    }

    companion object {
        private const val TAG = "AgingActivity"
    }
}
