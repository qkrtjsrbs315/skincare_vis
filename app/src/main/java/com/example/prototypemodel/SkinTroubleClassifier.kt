package com.example.prototypemodel

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import kotlin.math.exp

class SkinTroubleClassifier(private val context: Context) {

    private var interpreter: Interpreter? = null

    private val inputBuffer: ByteBuffer =
        ByteBuffer.allocateDirect(1 * INPUT_HEIGHT * INPUT_WIDTH * 3 * 4).apply {
            order(ByteOrder.nativeOrder())
        }

    private val outputArray = Array(1) { FloatArray(NUM_CLASSES) }
    private val pixelBuffer = IntArray(INPUT_WIDTH * INPUT_HEIGHT)

    var lastDebug: DebugInfo? = null
        private set

    fun load() {
        val model = loadModelFile(MODEL_FILE)
        val options = Interpreter.Options().apply { setNumThreads(4) }
        val interp = Interpreter(model, options)
        interpreter = interp
        logTensorInfo(interp)
    }

    private fun logTensorInfo(interp: Interpreter) {
        val inputCount = interp.inputTensorCount
        val outputCount = interp.outputTensorCount
        Log.d(TAG, "=== Model loaded ===")
        Log.d(TAG, "inputs=$inputCount outputs=$outputCount")

        for (i in 0 until inputCount) {
            val t = interp.getInputTensor(i)
            Log.d(TAG, "  in[$i]  name=${t.name()} shape=${t.shape().toList()} dtype=${t.dataType()}")
        }
        for (i in 0 until outputCount) {
            val t = interp.getOutputTensor(i)
            Log.d(TAG, "  out[$i] name=${t.name()} shape=${t.shape().toList()} dtype=${t.dataType()}")
        }

        val inShape = interp.getInputTensor(0).shape()
        val expected = intArrayOf(1, INPUT_HEIGHT, INPUT_WIDTH, 3)
        if (!inShape.contentEquals(expected)) {
            Log.w(TAG, "INPUT SHAPE MISMATCH: model expects ${inShape.toList()} but our buffer is ${expected.toList()}")
        }
        val outShape = interp.getOutputTensor(0).shape()
        if (outShape.size != 2 || outShape[1] != NUM_CLASSES) {
            Log.w(TAG, "OUTPUT SHAPE MISMATCH: expected [1, $NUM_CLASSES], got ${outShape.toList()}")
        }
    }

    fun classify(bitmap: Bitmap): Result {
        val interp = interpreter ?: throw IllegalStateException("Model not loaded")

        val tPrep = SystemClock.elapsedRealtimeNanos()
        val (resizedW, resizedH, inputStats) = preprocess(bitmap)
        val prepMs = (SystemClock.elapsedRealtimeNanos() - tPrep) / 1_000_000.0

        val tInfer = SystemClock.elapsedRealtimeNanos()
        interp.run(inputBuffer, outputArray)
        val inferMs = (SystemClock.elapsedRealtimeNanos() - tInfer) / 1_000_000.0

        val logits = outputArray[0].copyOf()
        val confidences = softmax(logits)
        val ranked = confidences
            .mapIndexed { i, score -> ClassScore(i, LABELS[i], LABELS_KO[i], score) }
            .sortedByDescending { it.confidence }

        val debug = DebugInfo(
            srcWidth = bitmap.width,
            srcHeight = bitmap.height,
            inputWidth = resizedW,
            inputHeight = resizedH,
            inputMin = inputStats.min,
            inputMax = inputStats.max,
            inputMean = inputStats.mean,
            logits = logits,
            preprocessMs = prepMs,
            inferenceMs = inferMs
        )
        lastDebug = debug
        Log.d(TAG, debug.toString())

        return Result(
            confidences = confidences,
            ranked = ranked,
            top2 = ranked.take(2),
            debug = debug
        )
    }

    private data class InputStats(val min: Float, val max: Float, val mean: Float)

    private fun preprocess(bitmap: Bitmap): Triple<Int, Int, InputStats> {
        val resized = resizeWithCenterCrop(bitmap, INPUT_WIDTH, INPUT_HEIGHT)

        inputBuffer.rewind()
        resized.getPixels(pixelBuffer, 0, INPUT_WIDTH, 0, 0, INPUT_WIDTH, INPUT_HEIGHT)

        var min = Float.POSITIVE_INFINITY
        var max = Float.NEGATIVE_INFINITY
        var sum = 0.0

        for (px in pixelBuffer) {
            val r = ((px shr 16) and 0xFF) / 255.0f
            val g = ((px shr 8) and 0xFF) / 255.0f
            val b = (px and 0xFF) / 255.0f

            val nr = (r - MEAN[0]) / STD[0]
            val ng = (g - MEAN[1]) / STD[1]
            val nb = (b - MEAN[2]) / STD[2]

            inputBuffer.putFloat(nr)
            inputBuffer.putFloat(ng)
            inputBuffer.putFloat(nb)

            if (nr < min) min = nr; if (nr > max) max = nr; sum += nr
            if (ng < min) min = ng; if (ng > max) max = ng; sum += ng
            if (nb < min) min = nb; if (nb > max) max = nb; sum += nb
        }

        val totalValues = pixelBuffer.size * 3L
        val mean = (sum / totalValues).toFloat()
        return Triple(resized.width, resized.height, InputStats(min, max, mean))
    }

    private fun resizeWithCenterCrop(src: Bitmap, targetW: Int, targetH: Int): Bitmap {
        if (src.width == targetW && src.height == targetH) return src

        val srcRatio = src.width.toFloat() / src.height
        val dstRatio = targetW.toFloat() / targetH

        val cropW: Int
        val cropH: Int
        val cropX: Int
        val cropY: Int
        if (srcRatio > dstRatio) {
            cropH = src.height
            cropW = (src.height * dstRatio).toInt()
            cropX = (src.width - cropW) / 2
            cropY = 0
        } else {
            cropW = src.width
            cropH = (src.width / dstRatio).toInt()
            cropX = 0
            cropY = (src.height - cropH) / 2
        }

        val cropped = Bitmap.createBitmap(src, cropX, cropY, cropW, cropH)
        val scaled = Bitmap.createScaledBitmap(cropped, targetW, targetH, true)
        if (cropped != src && cropped != scaled) cropped.recycle()
        return scaled
    }

    private fun softmax(logits: FloatArray): FloatArray {
        val maxLogit = logits.maxOrNull() ?: 0f
        val expValues = FloatArray(logits.size) { exp((logits[it] - maxLogit).toDouble()).toFloat() }
        val sum = expValues.sum()
        return FloatArray(logits.size) { expValues[it] / sum }
    }

    private fun loadModelFile(name: String): MappedByteBuffer {
        val fd = context.assets.openFd(name)
        FileInputStream(fd.fileDescriptor).use { stream ->
            return stream.channel.map(
                FileChannel.MapMode.READ_ONLY,
                fd.startOffset,
                fd.declaredLength
            )
        }
    }

    fun close() {
        interpreter?.close()
        interpreter = null
    }

    data class ClassScore(
        val classId: Int,
        val label: String,
        val labelKo: String,
        val confidence: Float
    )

    data class DebugInfo(
        val srcWidth: Int,
        val srcHeight: Int,
        val inputWidth: Int,
        val inputHeight: Int,
        val inputMin: Float,
        val inputMax: Float,
        val inputMean: Float,
        val logits: FloatArray,
        val preprocessMs: Double,
        val inferenceMs: Double
    ) {
        override fun toString(): String = buildString {
            append("DebugInfo(")
            append("src=${srcWidth}x${srcHeight}, ")
            append("input=${inputWidth}x${inputHeight}, ")
            append("inputRange=[%.3f, %.3f] mean=%.3f, ".format(inputMin, inputMax, inputMean))
            append("logits=[${logits.joinToString { "%.4f".format(it) }}], ")
            append("prep=%.1fms, infer=%.1fms".format(preprocessMs, inferenceMs))
            append(")")
        }
    }

    data class Result(
        val confidences: FloatArray,
        val ranked: List<ClassScore>,
        val top2: List<ClassScore>,
        val debug: DebugInfo
    )

    companion object {
        private const val TAG = "SkinClassifier"
        const val MODEL_FILE = "skin_trouble_classifier_float16.tflite"
        const val INPUT_WIDTH = 480
        const val INPUT_HEIGHT = 640
        const val NUM_CLASSES = 5

        val LABELS = arrayOf("pores", "pigmentation", "wrinkles", "acne", "melasma")
        val LABELS_KO = arrayOf("모공", "색소침착", "주름", "여드름", "기미")

        private val MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
        private val STD = floatArrayOf(0.229f, 0.224f, 0.225f)
    }
}
