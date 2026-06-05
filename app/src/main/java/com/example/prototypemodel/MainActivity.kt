package com.example.prototypemodel

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var startButton: LinearLayout
    private lateinit var heroCard: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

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
