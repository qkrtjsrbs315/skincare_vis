package com.example.prototypemodel

import android.graphics.Bitmap
import android.graphics.Color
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
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.prototypemodel.aging.AgingModelHandler
import com.example.prototypemodel.aging.FaceAligner
import com.example.prototypemodel.aging.FaceNotFoundException
import com.example.prototypemodel.restore.CodeFormerRestorer
import com.example.prototypemodel.segmentation.SelfieSegmenter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.floor

class AgingActivity : AppCompatActivity() {

    private lateinit var inputImage: ImageView
    private lateinit var statusText: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var pickButton: Button
    private lateinit var runButton: Button
    private lateinit var backButton: ImageButton

    // 현재 나이 입력 (절대 나이). target_age = 현재 나이를 10 단위로 스냅(40 미만 올림 / 40 이상 내림).
    private lateinit var selectAgeLabel: TextView
    private lateinit var currentAgeInput: EditText

    // 결과 1장
    private lateinit var outputLabel: TextView
    private lateinit var outputImage: ImageView

    private var sourceBitmap: Bitmap? = null
    private var modelHandler: AgingModelHandler? = null
    // SAM 노화 결과 이미지를 정리(잡티/speckle 제거 + 매끈화)하는 CodeFormer 복원기. 지연 로드 후 재사용.
    private var restorer: CodeFormerRestorer? = null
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
        statusText = findViewById(R.id.statusText)
        progressBar = findViewById(R.id.progressBar)
        pickButton = findViewById(R.id.pickButton)
        runButton = findViewById(R.id.runButton)
        backButton = findViewById(R.id.backButton)
        selectAgeLabel = findViewById(R.id.selectAgeLabel)
        currentAgeInput = findViewById(R.id.currentAgeInput)
        outputLabel = findViewById(R.id.outputLabel)
        outputImage = findViewById(R.id.outputImage)

        backButton.setOnClickListener { finish() }
        pickButton.setOnClickListener { pickImageLauncher.launch("image/*") }
        runButton.setOnClickListener { runAging() }

        // 1-입력 모델(v2~v4)은 나이를 받지 않으므로 현재 나이 입력란을 숨긴다.
        if (!BuildConfig.AGING_ACCEPTS_TARGET_AGE) {
            selectAgeLabel.visibility = View.GONE
            currentAgeInput.visibility = View.GONE
        }

        // 메인 플로우(AnalysisResultActivity)에서 넘어온 경우 촬영한 사진을 바로 사용.
        SkinAnalysisActivity.ImageStore.bitmap?.let { captured ->
            sourceBitmap = captured
            inputImage.setImageBitmap(captured)
            statusText.text = if (modelHandler == null) "모델 로드 중..." else "변환 준비 완료"
        }

        loadModel()
        updateRunButtonState()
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
                statusText.text = if (sourceBitmap == null) "사진을 선택하세요" else "변환 준비 완료"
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

        // 2-입력 모델(v1): 현재 나이 입력 → 10 단위로 스냅해서 target_age 설정.
        //   - 40 미만: 10 단위 올림(ceil)       (예: 23→30, 35→40, 20→20)
        //   - 40~49: 10 단위 내림(floor)        (예: 45→40)
        //   - 50~59: 10 단위 내림 후 -5          (예: 52→45, 50→45)
        //   - 60 이상: 10 단위 내림 후 -15       (예: 62→45, 75→55)
        //   - 10의 배수는 그대로 유지.
        // 1-입력 모델(v2~v4): 나이를 받지 않으므로 null → age() 사용.
        val targetAge: Float? = if (BuildConfig.AGING_ACCEPTS_TARGET_AGE) {
            val currentAge = currentAgeInput.text.toString().trim().toFloatOrNull()
            if (currentAge == null || currentAge !in 0f..100f) {
                Toast.makeText(this, "현재 나이를 0~100 사이로 입력하세요", Toast.LENGTH_SHORT).show()
                return
            }
            val snapped = when {
                currentAge < 40f -> ceil(currentAge / 10f) * 10f
                currentAge < 50f -> floor(currentAge / 10f) * 10f
                currentAge < 60f -> floor(currentAge / 10f) * 10f - 5f
                else -> floor(currentAge / 10f) * 10f - 15f
            }
            snapped.coerceIn(0f, 100f)
        } else {
            null
        }

        inferenceRunning = true
        setUiBusy(true)
        outputImage.setImageBitmap(null)
        outputLabel.text = if (targetAge != null) "${targetAge.toInt()}세" else "결과"
        statusText.text = "얼굴 검출 및 정렬 중..."

        lifecycleScope.launch {
            val start = System.currentTimeMillis()
            val result = runCatching {
                withContext(Dispatchers.Default) {
                    // alignFace: 256 크롭 + FFHQ quad + face-oval → 노화 얼굴을 원본 사진에 합성 가능.
                    val af = FaceAligner.alignFace(applicationContext, src, AgingModelHandler.INPUT_SIZE)
                    val segmenter = SelfieSegmenter(applicationContext)
                    try {
                        // SAM 노화 추론: 입력은 원본 정렬 크롭을 그대로 사용(전처리 정규화 없음).
                        val raw = if (targetAge != null) handler.ageAt(af.bitmap, targetAge)
                        else handler.age(af.bitmap)
                        // 노화 결과(SAM 출력)에 CodeFormer 적용: 잡티/speckle 정리 + 매끈화(신원 유지).
                        // 실패 시 raw 그대로. compositeAged 가 넘겨받은 비트맵을 소비/recycle 한다.
                        val aged = restoreAged(raw)
                        if (aged !== raw) raw.recycle()
                        compositeAged(src, aged, af, segmenter)
                    } finally {
                        segmenter.close()
                        af.bitmap.recycle()
                    }
                }
            }
            inferenceRunning = false
            setUiBusy(false)
            val elapsed = System.currentTimeMillis() - start
            result.onSuccess { composite ->
                outputImage.setImageBitmap(composite)
                statusText.text = "완료 · ${elapsed / 1000}s"
            }.onFailure { error ->
                Log.e(TAG, "Aging inference failed", error)
                statusText.text = when (error) {
                    is FaceNotFoundException -> error.message ?: "얼굴을 찾지 못했어요"
                    else -> "분석 실패: ${error.message}"
                }
            }
        }
    }

    /**
     * 모델 raw 출력(512x512 정렬 얼굴)을 원본 사진 위에 자연스럽게 합성한다.
     * matchFeatureGeometry(눈/코/입 비율 고정) → pasteBack(업스케일·색보정·페더 마스크)
     * → SelfieSegmenter(배경 흰색).
     */
    private fun compositeAged(
        src: Bitmap,
        agedRaw: Bitmap,
        af: FaceAligner.AlignedFace,
        segmenter: SelfieSegmenter,
    ): Bitmap {
        val matched = FaceAligner.matchFeatureGeometry(applicationContext, agedRaw, af.bitmap)
        if (matched !== agedRaw) agedRaw.recycle()
        val composite = FaceAligner.pasteBack(
            original = src,
            processed = matched,
            quad = af.quad,
            colorReference = af.bitmap,
            faceOval = af.faceOval,
        )
        matched.recycle()
        val onWhite = segmenter.keepCategories(composite, segmenter.personCategories, Color.WHITE)
        if (onWhite !== composite) composite.recycle()
        return onWhite
    }

    /**
     * SAM 노화 결과 [aged] (512 정렬 얼굴)에 CodeFormer 복원을 적용해 잡티/speckle을 정리하고
     * 피부를 매끈하게 만든다(신원 유지). 복원기 로드/추론이 실패하면 [aged] 를 그대로 반환한다
     * (호출자가 반환값 != aged 일 때만 raw 를 recycle 하도록 규약).
     * 반드시 백그라운드 디스패처에서 호출할 것(모델 I/O + JNI).
     */
    private fun restoreAged(aged: Bitmap): Bitmap {
        val r = getRestorer() ?: return aged
        return runCatching { r.restore(aged) }
            .getOrElse {
                Log.w(TAG, "CodeFormer restore 실패 — 원본 노화 결과 사용", it)
                aged
            }
    }

    /** CodeFormer 복원기를 지연 로드해 캐시한다. 로드 실패 시 null(정규화 건너뜀). */
    private fun getRestorer(): CodeFormerRestorer? {
        restorer?.let { return it }
        return runCatching { CodeFormerRestorer(applicationContext) }
            .onFailure { Log.e(TAG, "CodeFormer 로드 실패 — 입력 정규화를 건너뜁니다", it) }
            .getOrNull()
            ?.also { restorer = it }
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
        restorer?.close()
        restorer = null
    }

    companion object {
        private const val TAG = "AgingActivity"
    }
}
