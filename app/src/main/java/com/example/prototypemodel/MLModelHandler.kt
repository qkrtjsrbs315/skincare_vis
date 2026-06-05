package com.example.prototypemodel

import android.content.Context
import android.graphics.Bitmap
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel

class MLModelHandler(private val context: Context) {

    private var tfliteInterpreter: Interpreter? = null

    private val inputSize = 224
    private val outputArray = Array(1) { FloatArray(10) }

    // 🔥 ByteBuffer 재사용 (성능 개선)
    private val inputBuffer: ByteBuffer =
        ByteBuffer.allocateDirect(4 * inputSize * inputSize * 3).apply {
            order(ByteOrder.nativeOrder())
        }

    fun loadModel(modelName: String) {
        try {
            val model = loadModelFile(modelName)

            val options = Interpreter.Options()

            // ✅ CPU만 사용 (가장 안정적)
            options.setNumThreads(4)

            tfliteInterpreter = Interpreter(model, options)

        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun loadModelFile(modelName: String): MappedByteBuffer {
        val fileDescriptor = context.assets.openFd("models/$modelName")
        val inputStream = FileInputStream(fileDescriptor.fileDescriptor)
        val fileChannel = inputStream.channel

        return fileChannel.map(
            FileChannel.MapMode.READ_ONLY,
            fileDescriptor.startOffset,
            fileDescriptor.declaredLength
        )
    }

    private fun preprocessImage(bitmap: Bitmap): ByteBuffer {
        val resizedBitmap = Bitmap.createScaledBitmap(
            bitmap,
            inputSize,
            inputSize,
            true
        )

        inputBuffer.rewind()

        val intValues = IntArray(inputSize * inputSize)
        resizedBitmap.getPixels(intValues, 0, inputSize, 0, 0, inputSize, inputSize)

        for (pixel in intValues) {
            inputBuffer.putFloat(((pixel shr 16) and 0xFF) / 255f)
            inputBuffer.putFloat(((pixel shr 8) and 0xFF) / 255f)
            inputBuffer.putFloat((pixel and 0xFF) / 255f)
        }

        return inputBuffer
    }

    fun analyzeImage(bitmap: Bitmap): FloatArray {
        val interpreter = tfliteInterpreter
            ?: throw IllegalStateException("Model is not loaded")

        val input = preprocessImage(bitmap)
        interpreter.run(input, outputArray)

        return outputArray[0]
    }

    fun interpretResults(results: FloatArray): SkinAnalysisResult {
        return SkinAnalysisResult(
            oiliness = results[0] * 100,
            moisture = results[1] * 100,
            sensitivity = results[2],
            textureScore = results[3] * 100,
            acneRisk = results[4]
        )
    }

    fun close() {
        tfliteInterpreter?.close()
    }

    data class SkinAnalysisResult(
        val oiliness: Float = 0f,
        val moisture: Float = 0f,
        val sensitivity: Float = 0f,
        val textureScore: Float = 0f,
        val acneRisk: Float = 0f
    )
}