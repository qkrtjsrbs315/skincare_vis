package com.example.prototypemodel

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

class MainActivity : AppCompatActivity() {

    private lateinit var startButton: LinearLayout
    private lateinit var heroCard: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)

        val root = findViewById<View>(R.id.rootLayout)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(v.paddingLeft, bars.top, v.paddingRight, bars.bottom)
            insets
        }

        startButton = findViewById(R.id.startButton)
        heroCard = findViewById(R.id.heroCard)

        startButton.setOnClickListener {
            startActivity(Intent(this, FaceCaptureActivity::class.java))
        }

        heroCard.alpha = 0f
        heroCard.translationY = 40f
        heroCard.animate()
            .alpha(1f)
            .translationY(0f)
            .setStartDelay(120L)
            .setDuration(360)
            .setInterpolator(OvershootInterpolator(0.7f))
            .start()
    }
}
