package com.example.prototypemodel

import android.content.Context
import android.graphics.Bitmap
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel

class YoloV8Detector(
    context: Context,
    modelPath: String = "yolo_face_100m_float16.tflite",
    labelsPath: String = "face_label.txt",
    private val confidenceThreshold: Float = 0.4f,
    private val iouThreshold: Float = 0.45f,
) {
    data class Detection(
        val box: FloatArray,
        val score: Float,
        val classId: Int,
        val label: String,
    )

    private val interpreter: Interpreter
    private val labels: List<String>

    private val inputWidth: Int
    private val inputHeight: Int
    private val numChannels: Int
    private val numElements: Int

    private val inputBuffer: ByteBuffer
    private val outputBuffer: ByteBuffer
    private val pixelCache: IntArray

    init {
        val model = loadModelFile(context, modelPath)
        val options = Interpreter.Options().apply { numThreads = 4 }
        interpreter = Interpreter(model, options)

        labels = context.assets.open(labelsPath).bufferedReader().useLines { seq ->
            seq.map { it.trim() }.filter { it.isNotEmpty() }.toList()
        }

        val inputShape = interpreter.getInputTensor(0).shape()
        val outputShape = interpreter.getOutputTensor(0).shape()
        inputHeight = inputShape[1]
        inputWidth = inputShape[2]
        numChannels = outputShape[1]
        numElements = outputShape[2]

        inputBuffer = ByteBuffer.allocateDirect(4 * inputWidth * inputHeight * 3)
            .order(ByteOrder.nativeOrder())
        outputBuffer = ByteBuffer.allocateDirect(4 * numChannels * numElements)
            .order(ByteOrder.nativeOrder())
        pixelCache = IntArray(inputWidth * inputHeight)
    }

    private fun loadModelFile(context: Context, name: String): MappedByteBuffer {
        val fd = context.assets.openFd(name)
        FileInputStream(fd.fileDescriptor).use { stream ->
            return stream.channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
        }
    }

    fun detect(bitmap: Bitmap): List<Detection> {
        preprocess(bitmap)
        outputBuffer.rewind()
        interpreter.run(inputBuffer, outputBuffer)

        outputBuffer.rewind()
        val raw = FloatArray(numChannels * numElements)
        outputBuffer.asFloatBuffer().get(raw)
        return postprocess(raw)
    }

    private fun preprocess(bitmap: Bitmap) {
        val resized = if (bitmap.width == inputWidth && bitmap.height == inputHeight) {
            bitmap
        } else {
            Bitmap.createScaledBitmap(bitmap, inputWidth, inputHeight, true)
        }

        inputBuffer.rewind()
        resized.getPixels(pixelCache, 0, inputWidth, 0, 0, inputWidth, inputHeight)
        for (pixel in pixelCache) {
            inputBuffer.putFloat(((pixel shr 16) and 0xFF) / 255f)
            inputBuffer.putFloat(((pixel shr 8) and 0xFF) / 255f)
            inputBuffer.putFloat((pixel and 0xFF) / 255f)
        }
    }

    private fun postprocess(raw: FloatArray): List<Detection> {
        val numClasses = numChannels - 4
        val candidates = ArrayList<Detection>()

        for (i in 0 until numElements) {
            var bestScore = 0f
            var bestClass = -1
            for (c in 0 until numClasses) {
                val score = raw[(4 + c) * numElements + i]
                if (score > bestScore) {
                    bestScore = score
                    bestClass = c
                }
            }
            if (bestScore < confidenceThreshold) continue

            val cx = raw[i]
            val cy = raw[numElements + i]
            val w = raw[2 * numElements + i]
            val h = raw[3 * numElements + i]

            val x1 = (cx - w / 2f).coerceIn(0f, 1f)
            val y1 = (cy - h / 2f).coerceIn(0f, 1f)
            val x2 = (cx + w / 2f).coerceIn(0f, 1f)
            val y2 = (cy + h / 2f).coerceIn(0f, 1f)

            candidates.add(
                Detection(
                    box = floatArrayOf(x1, y1, x2, y2),
                    score = bestScore,
                    classId = bestClass,
                    label = labels.getOrElse(bestClass) { "class_$bestClass" },
                ),
            )
        }
        return nms(candidates)
    }

    private fun nms(detections: List<Detection>): List<Detection> {
        val sorted = detections.sortedByDescending { it.score }.toMutableList()
        val kept = ArrayList<Detection>()
        while (sorted.isNotEmpty()) {
            val best = sorted.removeAt(0)
            kept.add(best)
            val it = sorted.iterator()
            while (it.hasNext()) {
                val other = it.next()
                if (other.classId == best.classId && iou(best.box, other.box) > iouThreshold) {
                    it.remove()
                }
            }
        }
        return kept
    }

    private fun iou(a: FloatArray, b: FloatArray): Float {
        val ix1 = maxOf(a[0], b[0])
        val iy1 = maxOf(a[1], b[1])
        val ix2 = minOf(a[2], b[2])
        val iy2 = minOf(a[3], b[3])
        val iw = (ix2 - ix1).coerceAtLeast(0f)
        val ih = (iy2 - iy1).coerceAtLeast(0f)
        val inter = iw * ih
        val areaA = (a[2] - a[0]) * (a[3] - a[1])
        val areaB = (b[2] - b[0]) * (b[3] - b[1])
        val union = areaA + areaB - inter
        return if (union <= 0f) 0f else inter / union
    }

    fun close() {
        interpreter.close()
    }
}