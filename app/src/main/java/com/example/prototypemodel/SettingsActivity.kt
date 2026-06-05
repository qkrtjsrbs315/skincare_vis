package com.example.prototypemodel

import android.os.Bundle
import android.widget.ImageButton
import android.widget.Switch
import androidx.appcompat.app.AppCompatActivity

class SettingsActivity : AppCompatActivity() {

    private lateinit var backButton: ImageButton
    private lateinit var notificationSwitch: Switch
    private lateinit var darkModeSwitch: Switch

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        initializeViews()
        setupListeners()
    }

    private fun initializeViews() {
        backButton = findViewById(R.id.backButton)
        // notificationSwitch, darkModeSwitch 등 다른 UI 요소들 초기화
    }

    private fun setupListeners() {
        backButton.setOnClickListener {
            onBackPressed()
        }
    }
}
