package com.example.prototypemodel

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.ImageButton
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.example.prototypemodel.aging.FaceAligner
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class FaceCaptureActivity : AppCompatActivity() {

    private lateinit var previewView: PreviewView
    private lateinit var captureButton: ImageButton
    private lateinit var galleryButton: ImageButton
    private lateinit var flashButton: ImageButton
    private lateinit var predictiveSwitch: SwitchCompat
    private lateinit var faceGuideOverlay: FaceGuideOverlay

    private var imageCapture: ImageCapture? = null
    private var flashOn = false
    private lateinit var cameraExecutor: ExecutorService

    @SuppressLint("MissingInflatedId")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_face_capture)

        val root = findViewById<View>(R.id.rootLayout)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(v.paddingLeft, bars.top, v.paddingRight, bars.bottom)
            insets
        }

        previewView = findViewById(R.id.cameraPreview)
        captureButton = findViewById(R.id.captureButton)
        galleryButton = findViewById(R.id.galleryButton)
        flashButton = findViewById(R.id.flashButton)
        faceGuideOverlay = findViewById(R.id.faceGuideOverlay)

        cameraExecutor = Executors.newSingleThreadExecutor()

        captureButton.setOnClickListener { takePhoto() }
        galleryButton.setOnClickListener { openGallery() }
        flashButton.setOnClickListener { toggleFlash() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                finish()
            }
        })

        if (hasCameraPermission()) {
            startCamera()
        } else {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.CAMERA),
                CAMERA_PERMISSION_REQ
            )
        }
    }

    private fun hasCameraPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == CAMERA_PERMISSION_REQ &&
            grantResults.isNotEmpty() &&
            grantResults[0] == PackageManager.PERMISSION_GRANTED
        ) {
            startCamera()
        } else {
            Toast.makeText(this, "카메라 권한이 필요합니다", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    private fun startCamera() {
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            val provider = providerFuture.get()
            val preview = Preview.Builder().build().also {
                it.surfaceProvider = previewView.surfaceProvider
            }
            imageCapture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .setFlashMode(if (flashOn) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF)
                .build()

            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also { it.setAnalyzer(cameraExecutor) { proxy -> analyzeFaceFit(proxy) } }

            val selector = CameraSelector.DEFAULT_FRONT_CAMERA
            try {
                provider.unbindAll()
                provider.bindToLifecycle(this, selector, preview, imageCapture, analysis)
            } catch (e: Exception) {
                Log.e(TAG, "bind failed", e)
                Toast.makeText(this, "카메라 시작 실패: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    /**
     * Per-frame face detection that drives the [FaceGuideOverlay] colour (green when the face fits
     * the guide, red otherwise). Runs on [cameraExecutor]; throttled by KEEP_ONLY_LATEST. The frame
     * is rotated upright and downscaled before detection to keep it cheap.
     */
    private fun analyzeFaceFit(proxy: ImageProxy) {
        try {
            val raw = proxy.toBitmap()
            val rotation = proxy.imageInfo.rotationDegrees
            val upright = if (rotation == 0) {
                raw
            } else {
                val m = Matrix().apply { postRotate(rotation.toFloat()) }
                Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
                    .also { if (it != raw) raw.recycle() }
            }

            val longest = maxOf(upright.width, upright.height)
            val scale = if (longest > GUIDE_DETECT_SIZE) GUIDE_DETECT_SIZE.toFloat() / longest else 1f
            val small = if (scale < 1f) {
                Bitmap.createScaledBitmap(
                    upright,
                    (upright.width * scale).toInt().coerceAtLeast(1),
                    (upright.height * scale).toInt().coerceAtLeast(1),
                    true,
                )
            } else {
                upright
            }

            val box = FaceAligner.detectFaceBoundsNormalized(applicationContext, small)

            if (small != upright) small.recycle()
            upright.recycle()

            runOnUiThread { faceGuideOverlay.setFaceBox(box) }
        } catch (e: Exception) {
            Log.e(TAG, "guide analysis failed", e)
        } finally {
            proxy.close()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::cameraExecutor.isInitialized) cameraExecutor.shutdown()
    }

    private fun toggleFlash() {
        flashOn = !flashOn
        imageCapture?.flashMode =
            if (flashOn) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
        Toast.makeText(
            this,
            if (flashOn) "플래시 ON" else "플래시 OFF",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun takePhoto() {
        val capture = imageCapture ?: return
        if (!faceGuideOverlay.isFaceFitting()) {
            Toast.makeText(
                this,
                "얼굴이 가이드라인 안에 들어오도록 카메라 위치를 조정해주세요",
                Toast.LENGTH_SHORT,
            ).show()
            return
        }
        captureButton.isEnabled = false

        capture.takePicture(
            ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    try {
                        val bitmap = imageProxyToBitmap(image)
                        val file = saveBitmapToCache(bitmap)
                        bitmap.recycle()
                        startActivity(
                            Intent(this@FaceCaptureActivity, SkinOptionsActivity::class.java)
                                .putExtra(EXTRA_CAPTURED_PATH, file.absolutePath)
                        )
                        finish()
                    } catch (e: Exception) {
                        Log.e(TAG, "save failed", e)
                        Toast.makeText(
                            this@FaceCaptureActivity,
                            "사진 저장 실패: ${e.message}",
                            Toast.LENGTH_LONG
                        ).show()
                        captureButton.isEnabled = true
                    } finally {
                        image.close()
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    Log.e(TAG, "capture failed", exception)
                    Toast.makeText(
                        this@FaceCaptureActivity,
                        "촬영 실패: ${exception.message}",
                        Toast.LENGTH_LONG
                    ).show()
                    captureButton.isEnabled = true
                }
            }
        )
    }

    private fun imageProxyToBitmap(image: ImageProxy): Bitmap {
        val buffer = image.planes[0].buffer
        val bytes = ByteArray(buffer.remaining()).also { buffer.get(it) }
        val raw = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        val rotation = image.imageInfo.rotationDegrees
        // Mirror horizontally to match PreviewView's auto-mirrored front camera —
        // otherwise the captured face appears left/right inverted vs the preview.
        val matrix = Matrix().apply {
            postRotate(rotation.toFloat())
            postScale(-1f, 1f)
        }
        return Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
            .also { if (it != raw) raw.recycle() }
    }

    private fun saveBitmapToCache(bitmap: Bitmap): File {
        val file = File(cacheDir, "face_capture_${System.currentTimeMillis()}.jpg")
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        return file
    }

    private fun openGallery() {
        val intent = Intent(Intent.ACTION_PICK).apply { type = "image/*" }
        startActivityForResult(intent, GALLERY_REQUEST)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == GALLERY_REQUEST && resultCode == Activity.RESULT_OK) {
            val uri = data?.data ?: return
            val bitmap = ImageLoader.loadFromUri(contentResolver, uri) ?: run {
                Toast.makeText(this, "이미지를 불러오지 못했습니다", Toast.LENGTH_SHORT).show()
                return
            }
            val file = saveBitmapToCache(bitmap)
            bitmap.recycle()
            startActivity(
                Intent(this, SkinOptionsActivity::class.java)
                    .putExtra(EXTRA_CAPTURED_PATH, file.absolutePath)
            )
            finish()
        }
    }

    companion object {
        private const val TAG = "FaceCapture"
        private const val CAMERA_PERMISSION_REQ = 301
        private const val GALLERY_REQUEST = 302
        private const val GUIDE_DETECT_SIZE = 320 // downscaled longest side for live face detection
        const val EXTRA_CAPTURED_PATH = "extra_captured_path"
    }
}
