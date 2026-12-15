package com.example.prototypemodel

import android.animation.Animator
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.example.prototypemodel.aging.AgingModelHandler
import com.example.prototypemodel.aging.FaceAligner
import com.example.prototypemodel.aging.FaceNotFoundException
import com.example.prototypemodel.restore.CodeFormerRestorer
import com.example.prototypemodel.segmentation.SelfieSegmenter
import com.example.prototypemodel.skin.SkinSimulator
import com.example.prototypemodel.skin.SkinType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Generating → Compare screen. Entered straight from face capture: it runs the SAM aging
 * pipeline behind a "Generating" animation, then reveals the Now / +10y comparison.
 * The "Predicted Changes" levels are mock data (see [mockChanges]).
 */
class AnalysisResultActivity : AppCompatActivity() {

    private lateinit var backButton: ImageButton
    private lateinit var titleText: TextView

    private lateinit var generatingState: View
    private lateinit var genProgressBar: ProgressBar
    private lateinit var genPercentText: TextView
    private lateinit var ringPulse1: View
    private lateinit var ringPulse2: View
    private lateinit var centerDot: View

    private lateinit var comparisonState: View
    private lateinit var nowImage: ImageView
    private lateinit var troubleImage: ImageView
    private lateinit var troubleLabel: TextView
    private lateinit var alleviatedImage: ImageView
    private lateinit var futureLoading: ProgressBar
    private lateinit var resetButton: View
    private lateinit var shareButton: View

    // 결과 사진을 확대해서 보여주는 풀스크린 모달.
    private lateinit var imageModal: View
    private lateinit var modalImage: ImageView

    // Skin pipeline selection from SkinOptionsActivity (null = legacy aging-only flow).
    private var skinType: SkinType? = null
    private var currentAge: Float? = null

    // Aged face WITH the selected trouble; shared image.
    private var troubleBitmap: Bitmap? = null
    // Same aging, trouble alleviated (CodeFormer restored).
    private var alleviatedBitmap: Bitmap? = null
    private var agingDone = false
    private var shownComparison = false
    private val animators = mutableListOf<Animator>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_analysis_result)

        applySystemBarPadding(findViewById(R.id.rootLayout))

        backButton = findViewById(R.id.backButton)
        titleText = findViewById(R.id.titleText)

        generatingState = findViewById(R.id.generatingState)
        genProgressBar = findViewById(R.id.genProgressBar)
        genPercentText = findViewById(R.id.genPercentText)
        ringPulse1 = findViewById(R.id.ringPulse1)
        ringPulse2 = findViewById(R.id.ringPulse2)
        centerDot = findViewById(R.id.centerDot)

        comparisonState = findViewById(R.id.comparisonState)
        nowImage = findViewById(R.id.nowImage)
        troubleImage = findViewById(R.id.troubleImage)
        troubleLabel = findViewById(R.id.troubleLabel)
        alleviatedImage = findViewById(R.id.alleviatedImage)
        futureLoading = findViewById(R.id.futureLoading)
        resetButton = findViewById(R.id.resetButton)
        shareButton = findViewById(R.id.shareButton)
        imageModal = findViewById(R.id.imageModal)
        modalImage = findViewById(R.id.modalImage)

        backButton.setOnClickListener { onBackPressedDispatcher.onBackPressed() }
        resetButton.setOnClickListener { resetDiagnosis() }
        shareButton.setOnClickListener { shareFuture() }

        // 각 결과 사진을 탭하면 모달로 확대, 모달을 탭하면 닫힌다.
        nowImage.setOnClickListener { openModal(nowImage) }
        troubleImage.setOnClickListener { openModal(troubleImage) }
        alleviatedImage.setOnClickListener { openModal(alleviatedImage) }
        imageModal.setOnClickListener { closeModal() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // 모달이 열려 있으면 먼저 닫고, 아니면 진단을 리셋한다.
                if (imageModal.visibility == View.VISIBLE) closeModal() else resetDiagnosis()
            }
        })

        val source = resolveSource()
        if (source == null) {
            Toast.makeText(this, "원본 이미지를 찾을 수 없어요", Toast.LENGTH_SHORT).show()
            resetDiagnosis()
            return
        }
        nowImage.setImageBitmap(source)

        // SkinOptionsActivity 에서 선택한 피부 6종 + 현재 나이를 받아 스킨 파이프라인을 실행한다.
        skinType = SkinType.fromId(intent.getStringExtra(EXTRA_SKIN_TYPE))
        val ageExtra = intent.getFloatExtra(EXTRA_CURRENT_AGE, -1f)
        currentAge = if (ageExtra >= 0f) ageExtra else null

        val st = skinType
        when {
            st != null -> {
                // 좌측 슬롯: Moisture 선택 시 "노화만"을 보여주므로 라벨도 노화로 둔다.
                troubleLabel.text = if (st == SkinType.MOISTURE_ELASTICITY) "노화" else "노화 · ${st.label}"
                beginGeneration(source, currentAge)
            }
            // 스킨 선택 없이 들어온 경우(레거시): 기존 노화-only 플로우 유지.
            BuildConfig.AGING_ACCEPTS_TARGET_AGE -> promptCurrentAge { age ->
                currentAge = age
                beginGeneration(source, (age + YEARS_AHEAD).coerceIn(0f, 100f))
            }
            else -> beginGeneration(source, null)
        }
    }

    /** Generating 애니메이션 시작 + aging 파이프라인 실행. */
    private fun beginGeneration(source: Bitmap, targetAge: Float?) {
        showGenerating()
        startPulseAnimation()
        startFakeProgress()
        startAgingPipeline(source, targetAge)
    }

    /**
     * 현재 나이를 입력받는 다이얼로그. 유효한 값(0~100)을 받으면 [onAge] 를 호출한다.
     * 취소하면 촬영 화면으로 돌아간다.
     */
    private fun promptCurrentAge(onAge: (Float) -> Unit) {
        val input = android.widget.EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            hint = "예: 30"
            setText("30")
        }
        val pad = (24 * resources.displayMetrics.density).toInt()
        val container = android.widget.FrameLayout(this).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("현재 나이 입력")
            .setMessage("입력하신 나이를 기준으로 생성합니다.")
            .setView(container)
            .setCancelable(false)
            .setPositiveButton("생성") { _, _ ->
                val age = input.text.toString().trim().toFloatOrNull()
                if (age == null || age !in 0f..100f) {
                    Toast.makeText(this, "현재 나이를 0~100 사이로 입력하세요", Toast.LENGTH_SHORT).show()
                    promptCurrentAge(onAge)
                } else {
                    onAge(age)
                }
            }
            .setNegativeButton("취소") { _, _ -> resetDiagnosis() }
            .show()
    }

    /** Load the captured bitmap from the intent path (and cache it in ImageStore for reuse). */
    private fun resolveSource(): Bitmap? {
        val path = intent.getStringExtra(FaceCaptureActivity.EXTRA_CAPTURED_PATH)
        if (path != null) {
            ImageLoader.loadFromFile(File(path))?.let {
                SkinAnalysisActivity.ImageStore.bitmap = it
                return it
            }
        }
        return SkinAnalysisActivity.ImageStore.bitmap
    }

    /** Pad the root by the system bar insets so nothing is clipped top/bottom on any device. */
    private fun applySystemBarPadding(root: View) {
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(v.paddingLeft, bars.top, v.paddingRight, bars.bottom)
            insets
        }
    }

    private fun showGenerating() {
        titleText.text = "Generating"
        generatingState.visibility = View.VISIBLE
        comparisonState.visibility = View.GONE
    }

    private fun showComparison() {
        if (shownComparison) return
        shownComparison = true
        titleText.text = "Now vs Future"
        stopAnimations()
        generatingState.visibility = View.GONE
        comparisonState.visibility = View.VISIBLE
        futureLoading.visibility = View.GONE
    }

    // ---------------------------------------------------------------------------------------------
    // Generating animation
    // ---------------------------------------------------------------------------------------------

    private fun startPulseAnimation() {
        animators += ringPulse(ringPulse1, 0L)
        animators += ringPulse(ringPulse2, 900L)

        val dot = ObjectAnimator.ofPropertyValuesHolder(
            centerDot,
            PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.12f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.12f),
        ).apply {
            duration = 900
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = AccelerateDecelerateInterpolator()
            start()
        }
        animators += dot
    }

    private fun ringPulse(view: View, startDelay: Long): Animator =
        ObjectAnimator.ofPropertyValuesHolder(
            view,
            PropertyValuesHolder.ofFloat(View.SCALE_X, 0.7f, 1.9f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.7f, 1.9f),
            PropertyValuesHolder.ofFloat(View.ALPHA, 0.9f, 0f),
        ).apply {
            duration = 1800
            this.startDelay = startDelay
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            start()
        }

    /** Cosmetic progress that climbs to 90% while the pipeline runs; [completeProgress] tops it off. */
    private fun startFakeProgress() {
        val anim = ValueAnimator.ofInt(0, 90).apply {
            duration = 6000
            interpolator = LinearInterpolator()
            addUpdateListener {
                val p = it.animatedValue as Int
                genProgressBar.progress = p
                genPercentText.text = "$p% — ${stageFor(p)}"
            }
            start()
        }
        animators += anim
    }

    private fun stageFor(p: Int): String = when {
        p < 30 -> "Detecting face"
        p < 60 -> "Aligning features"
        else -> "Rendering facial structure"
    }

    private fun completeProgress() {
        // Cancel the slow climb and run to 100% before flipping to the comparison.
        animators.filterIsInstance<ValueAnimator>()
            .firstOrNull { it.isRunning && (it.animatedValue as? Int)?.let { v -> v <= 90 } == true }
            ?.cancel()
        val from = genProgressBar.progress
        ObjectAnimator.ofInt(genProgressBar, "progress", from, 100).apply {
            duration = 450
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { genPercentText.text = "${genProgressBar.progress}% — Finalizing" }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) = showComparison()
            })
            start()
        }
    }

    private fun stopAnimations() {
        animators.forEach { it.cancel() }
        animators.clear()
    }

    // ---------------------------------------------------------------------------------------------
    // Aging pipeline (align → SAM age → pasteBack onto the original photo)
    // ---------------------------------------------------------------------------------------------

    private fun startAgingPipeline(source: Bitmap, targetAge: Float?) {
        lifecycleScope.launch {
            val aligned = withContext(Dispatchers.Default) {
                runCatching { FaceAligner.alignFace(applicationContext, source, AgingModelHandler.INPUT_SIZE) }
            }
            val alignedFace = aligned.getOrElse { e -> onAgingFailed(e); return@launch }

            val handler = withContext(Dispatchers.IO) {
                runCatching { AgingModelHandler(applicationContext) }
            }
            val agingHandler = handler.getOrElse { e -> onAgingFailed(e); return@launch }

            val composited = withContext(Dispatchers.Default) {
                runCatching {
                    val st = skinType
                    val age = currentAge
                    // 1) 노화만 적용한 기준 얼굴. 좌측(트러블/노화만)·우측(완화) 슬롯의 공통 베이스.
                    val baseAged = when {
                        st != null && age != null -> SkinSimulator.ageBase(agingHandler, alignedFace.bitmap, age)
                        targetAge != null -> agingHandler.ageAt(alignedFace.bitmap, targetAge)
                        else -> agingHandler.age(alignedFace.bitmap)
                    }
                    // 2) 좌측(트러블) 슬롯: Moisture 선택 시 "노화만"(베이스 그대로)을 보여주고, 그 외
                    //    트러블은 노화 위에 적용(색/텍스처는 절차적, 주름은 추가 노화). 레거시는 건너뜀.
                    val troubleAged = when {
                        st == null || age == null -> null
                        st == SkinType.MOISTURE_ELASTICITY -> null
                        else -> SkinSimulator.applyTrouble(
                            applicationContext, agingHandler, baseAged, alignedFace.bitmap, age, st,
                        )
                    }
                    // 3) 우측(완화) 슬롯: 노화 + Moisture + CodeFormer. 단, 완화 후처리 강도를
                    //    ALLEVIATION_STRENGTH 로 낮춰(노화 베이스 쪽으로 블렌드) 과하지 않게 한다.
                    //    스킨 선택이 없으면(레거시) Moisture 없이 베이스를 그대로 사용한다.
                    val moisturized = if (st != null && age != null)
                        SkinSimulator.moisturize(applicationContext, baseAged) else baseAged
                    val restoredBase = runCatching {
                        val restorer = CodeFormerRestorer(applicationContext)
                        try { restorer.restore(moisturized) } finally { restorer.close() }
                    }.onFailure { Log.w(TAG, "CodeFormer restore failed; using moisturized base", it) }.getOrNull()
                    // 완화 후처리(Moisture+CodeFormer) 결과를 노화 베이스와 블렌드해 강도를 낮춘다.
                    val alleviatedFace = blendFaces(baseAged, restoredBase ?: moisturized, ALLEVIATION_STRENGTH)

                    // 두 결과 모두 원본 사진 위에 합성한 뒤 배경을 흰색으로 치환한다(사람=얼굴/머리/몸/옷
                    // 유지). 색상/텍스처 계열 트러블(주름·Moisture 제외)은 이미 톤 보정 후 의도한 색을
                    // 입혔으므로 트러블 버전의 pasteBack 색 매칭은 생략한다(매칭 시 효과 상쇄). 그 외
                    // (노화만/주름/완화)는 모델 톤 드리프트를 원본 크롭 매칭으로 잡는다.
                    val troubleSrc = troubleAged ?: baseAged
                    val tintedTrouble = st != null && !st.isAging && st != SkinType.MOISTURE_ELASTICITY
                    val troubleRef = if (tintedTrouble) null else alignedFace.bitmap
                    val segmenter = SelfieSegmenter(applicationContext)
                    try {
                        val troubleComp = compositeOntoOriginal(source, troubleSrc, alignedFace, troubleRef, segmenter)
                        val alleviatedComp = compositeOntoOriginal(
                            source, alleviatedFace, alignedFace, alignedFace.bitmap, segmenter,
                        )
                        troubleComp to alleviatedComp
                    } finally {
                        segmenter.close()
                        // 같은 비트맵을 두 번 recycle 하지 않도록 식별자 기준으로 중복 제거(moisturized 가
                        // baseAged 와 동일 참조일 수 있음 — 레거시/랜드마크 실패 시).
                        listOfNotNull(baseAged, troubleAged, moisturized, restoredBase, alleviatedFace)
                            .distinct()
                            .forEach { it.recycle() }
                    }
                }
            }
            agingHandler.close()
            val (troubleComp, alleviatedComp) = composited.getOrElse { e -> onAgingFailed(e); return@launch }

            troubleBitmap = troubleComp
            troubleImage.setImageBitmap(troubleComp)
            alleviatedBitmap = alleviatedComp
            alleviatedImage.setImageBitmap(alleviatedComp)
            agingDone = true
            completeProgress()
        }
    }

    /**
     * 정렬-사각 처리 결과 [processed] 를 원본 사진 위에 pasteBack 한 뒤 [segmenter] 로 배경을 흰색으로
     * 치환해 반환한다. [processed] 는 재활용하지 않으므로 호출자가 두 번 합성에 재사용할 수 있다.
     */
    /**
     * Alpha-blends [processed] over [base] by [strength] (0 = base only, 1 = full processed), used to
     * dial down the alleviation post-processing (Moisture + CodeFormer) toward the plain aged base.
     * Returns a NEW bitmap the size of [base]; inputs are left untouched. [processed] is resized if
     * its size differs.
     */
    private fun blendFaces(base: Bitmap, processed: Bitmap, strength: Float): Bitmap {
        val w = base.width
        val h = base.height
        val p = if (processed.width == w && processed.height == h) processed
        else Bitmap.createScaledBitmap(processed, w, h, true)
        val bp = IntArray(w * h)
        val pp = IntArray(w * h)
        base.getPixels(bp, 0, w, 0, 0, w, h)
        p.getPixels(pp, 0, w, 0, 0, w, h)
        val s = strength.coerceIn(0f, 1f)
        for (i in bp.indices) {
            val b = bp[i]; val q = pp[i]
            val br = (b shr 16) and 0xFF; val bg = (b shr 8) and 0xFF; val bb = b and 0xFF
            val pr = (q shr 16) and 0xFF; val pg = (q shr 8) and 0xFF; val pbb = q and 0xFF
            val nr = (br + (pr - br) * s + 0.5f).toInt().coerceIn(0, 255)
            val ng = (bg + (pg - bg) * s + 0.5f).toInt().coerceIn(0, 255)
            val nb = (bb + (pbb - bb) * s + 0.5f).toInt().coerceIn(0, 255)
            bp[i] = (b and 0xFF000000.toInt()) or (nr shl 16) or (ng shl 8) or nb
        }
        if (p !== processed) p.recycle()
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(bp, 0, w, 0, 0, w, h)
        return out
    }

    private fun compositeOntoOriginal(
        source: Bitmap,
        processed: Bitmap,
        alignedFace: FaceAligner.AlignedFace,
        colorReference: Bitmap?,
        segmenter: SelfieSegmenter,
    ): Bitmap {
        val pasted = FaceAligner.pasteBack(
            original = source,
            processed = processed,
            quad = alignedFace.quad,
            colorReference = colorReference,
            faceOval = alignedFace.faceOval,
        )
        val onWhite = segmenter.keepCategories(pasted, segmenter.personCategories, Color.WHITE)
        if (onWhite !== pasted) pasted.recycle()
        return onWhite
    }

    private fun onAgingFailed(e: Throwable) {
        Log.e(TAG, "aging pipeline failed", e)
        val msg = when (e) {
            is FaceNotFoundException -> "얼굴을 찾지 못했어요"
            else -> "노화 예측에 실패했어요"
        }
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        // Still reveal the comparison so the user can retry; the future card keeps its placeholder.
        completeProgress()
    }

    // ---------------------------------------------------------------------------------------------
    // Actions
    // ---------------------------------------------------------------------------------------------

    // ---------------------------------------------------------------------------------------------
    // Fullscreen image modal
    // ---------------------------------------------------------------------------------------------

    /** 탭한 결과 사진을 풀스크린 모달로 확대해서 보여준다. drawable 을 공유하므로 비트맵 복사는 없다. */
    private fun openModal(src: ImageView) {
        val drawable = src.drawable ?: return
        modalImage.setImageDrawable(drawable)
        imageModal.alpha = 0f
        imageModal.visibility = View.VISIBLE
        imageModal.animate().alpha(1f).setDuration(180).setListener(null)
    }

    /** 모달을 닫고 공유 중인 drawable 참조를 해제한다(비트맵 recycle 충돌 방지). */
    private fun closeModal() {
        imageModal.animate().alpha(0f).setDuration(150)
            .withEndAction {
                imageModal.visibility = View.GONE
                modalImage.setImageDrawable(null)
            }
    }

    private fun shareFuture() {
        val bmp = alleviatedBitmap ?: troubleBitmap ?: SkinAnalysisActivity.ImageStore.bitmap
        if (bmp == null) {
            Toast.makeText(this, "공유할 이미지가 아직 없어요", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val dir = File(cacheDir, "images").apply { mkdirs() }
            val file = File(dir, "aging_share.jpg")
            FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val share = Intent(Intent.ACTION_SEND).apply {
                type = "image/jpeg"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(share, "Share"))
        } catch (e: Exception) {
            Log.e(TAG, "share failed", e)
            Toast.makeText(this, "공유 실패: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun resetDiagnosis() {
        troubleImage.setImageBitmap(null)
        alleviatedImage.setImageBitmap(null)
        nowImage.setImageBitmap(null)
        SkinAnalysisActivity.ImageStore.bitmap = null
        val intent = Intent(this, FaceCaptureActivity::class.java)
        intent.flags = Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK
        startActivity(intent)
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        stopAnimations()
        troubleImage.setImageBitmap(null)
        alleviatedImage.setImageBitmap(null)
        troubleBitmap?.recycle()
        troubleBitmap = null
        alleviatedBitmap?.recycle()
        alleviatedBitmap = null
    }

    companion object {
        private const val TAG = "AnalysisResult"

        /**
         * 완화(우측) 슬롯 후처리 강도. 1 = Moisture+CodeFormer 완전 적용, 0 = 노화 베이스 그대로.
         * 값을 낮출수록 완화 효과가 약해진다(과한 매끈함/미화 방지).
         */
        private const val ALLEVIATION_STRENGTH = 0.4f

        /** 현재 나이에 더할 연수. 입력 나이 + 3 = "3년 후" target_age. (레거시 노화-only 경로) */
        private const val YEARS_AHEAD = 3f

        /** SkinOptionsActivity 에서 전달하는 선택 피부 타입 id([SkinType.id]). */
        const val EXTRA_SKIN_TYPE = "extra_skin_type"

        /** SkinOptionsActivity 에서 전달하는 사용자의 현재 나이(절대값, 0~100). */
        const val EXTRA_CURRENT_AGE = "extra_current_age"
    }
}
