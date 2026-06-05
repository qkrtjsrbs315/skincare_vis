package com.example.prototypemodel

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Bundle
import android.util.Log
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class ObjectDetectionActivity : AppCompatActivity() {

    private lateinit var previewView: PreviewView
    private lateinit var overlay: BoundingBoxOverlay
    private lateinit var inferenceText: TextView
    private lateinit var backButton: ImageButton

    private var detector: YoloV8Detector? = null
    private lateinit var cameraExecutor: ExecutorService

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) startCamera()
        else {
            Toast.makeText(this, "Camera permission required", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_object_detection)

        previewView = findViewById(R.id.cameraPreview)
        overlay = findViewById(R.id.overlay)
        inferenceText = findViewById(R.id.inferenceText)
        backButton = findViewById(R.id.backButton)

        backButton.setOnClickListener { finish() }

        cameraExecutor = Executors.newSingleThreadExecutor()
        cameraExecutor.execute {
            try {
                detector = YoloV8Detector(applicationContext)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to load detector", e)
                runOnUiThread {
                    Toast.makeText(this, "Model load failed: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED
        ) {
            startCamera()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun startCamera() {
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            val provider = providerFuture.get()

            val preview = Preview.Builder().build().also {
                it.surfaceProvider = previewView.surfaceProvider
            }

            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also {
                    it.setAnalyzer(cameraExecutor) { proxy -> analyzeFrame(proxy) }
                }

            try {
                provider.unbindAll()
                provider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    analysis,
                )
            } catch (e: Exception) {
                Log.e(TAG, "Use case binding failed", e)
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun analyzeFrame(proxy: ImageProxy) {
        val det = detector
        if (det == null) {
            proxy.close()
            return
        }
        try {
            val bitmap = proxy.toRotatedBitmap() ?: return
            val start = System.currentTimeMillis()
            val results = det.detect(bitmap)
            val elapsed = System.currentTimeMillis() - start

            runOnUiThread {
                overlay.setDetections(results)
                inferenceText.text = "${elapsed}ms · ${results.size} obj"
            }
        } catch (e: Exception) {
            Log.e(TAG, "Inference error", e)
        } finally {
            proxy.close()
        }
    }

    private fun ImageProxy.toRotatedBitmap(): Bitmap? {
        val src = toBitmap()
        val rotation = imageInfo.rotationDegrees
        if (rotation == 0) return src
        val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor.shutdown()
        detector?.close()
    }

    companion object {
        private const val TAG = "ObjectDetection"
    }
}