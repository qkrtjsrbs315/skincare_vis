package com.example.prototypemodel

import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.example.prototypemodel.skin.SkinType
import java.io.File

/**
 * Skin-options screen (between capture and result): collects the user's current age and one of the
 * 6 skin troubles, then hands off to [AnalysisResultActivity] which runs the skin pipeline.
 *
 * Matches the reference "Aging Options" mock, but YEARS-AHEAD is dropped (the pipeline uses the
 * fixed `+5` base) and age is a free-text input as requested.
 */
class SkinOptionsActivity : AppCompatActivity() {

    private lateinit var previewImage: ImageView
    private lateinit var currentAgeInput: EditText
    private lateinit var generateButton: View
    private lateinit var backButton: ImageButton

    private var capturedPath: String? = null
    private var preview: Bitmap? = null
    private var selectedType: SkinType? = null

    /** chip view id → skin type. */
    private val chipTypes = linkedMapOf(
        R.id.chipMoisture to SkinType.MOISTURE_ELASTICITY,
        R.id.chipWrinkle to SkinType.WRINKLE,
        R.id.chipMelanin to SkinType.MELANIN,
        R.id.chipSebum to SkinType.SEBUM,
        R.id.chipSensitivity to SkinType.SENSITIVITY,
        R.id.chipPore to SkinType.PORE_ACNE,
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_skin_options)

        val root = findViewById<View>(R.id.rootLayout)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(v.paddingLeft, bars.top, v.paddingRight, bars.bottom)
            insets
        }

        previewImage = findViewById(R.id.previewImage)
        currentAgeInput = findViewById(R.id.currentAgeInput)
        generateButton = findViewById(R.id.generateButton)
        backButton = findViewById(R.id.backButton)

        backButton.setOnClickListener { finish() }

        capturedPath = intent.getStringExtra(FaceCaptureActivity.EXTRA_CAPTURED_PATH)
        loadPreview()

        for ((id, type) in chipTypes) {
            findViewById<TextView>(id).setOnClickListener { selectChip(id, type) }
        }
        // Default selection mirrors the reference mock (Wrinkle highlighted).
        selectChip(R.id.chipWrinkle, SkinType.WRINKLE)

        generateButton.setOnClickListener { onGenerate() }
    }

    private fun loadPreview() {
        val path = capturedPath
        val bmp = if (path != null) ImageLoader.loadFromFile(File(path)) else SkinAnalysisActivity.ImageStore.bitmap
        if (bmp == null) {
            Toast.makeText(this, "사진을 불러오지 못했습니다. 다시 촬영해주세요.", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        preview = bmp
        previewImage.setImageBitmap(bmp)
    }

    private fun selectChip(selectedId: Int, type: SkinType) {
        selectedType = type
        for (id in chipTypes.keys) {
            findViewById<TextView>(id).isSelected = (id == selectedId)
        }
    }

    private fun onGenerate() {
        val age = currentAgeInput.text.toString().trim().toFloatOrNull()
        if (age == null || age !in 0f..100f) {
            Toast.makeText(this, "현재 나이를 0~100 사이로 입력하세요", Toast.LENGTH_SHORT).show()
            return
        }
        val type = selectedType
        if (type == null) {
            Toast.makeText(this, "피부 고민을 하나 선택하세요", Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(this, AnalysisResultActivity::class.java).apply {
            capturedPath?.let { putExtra(FaceCaptureActivity.EXTRA_CAPTURED_PATH, it) }
            putExtra(AnalysisResultActivity.EXTRA_SKIN_TYPE, type.id)
            putExtra(AnalysisResultActivity.EXTRA_CURRENT_AGE, age)
        }
        startActivity(intent)
        finish()
    }
}
