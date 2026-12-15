package com.example.prototypemodel.restore

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import org.pytorch.IValue
import org.pytorch.LiteModuleLoader
import org.pytorch.Module
import org.pytorch.Tensor

/**
 * CodeFormer blind-face-restoration runner (`codeformer_app_fp16.ptl`).
 *
 * Restores/cleans a 512x512 aligned face: removes blemishes/redness and smooths skin while keeping
 * identity — used here to produce the "skin trouble alleviated" variant of an aged face.
 *
 * PyTorch Android Lite 2.1.0 only exposes float32 tensors on the Java side (no half `fromBlob`/read),
 * so inputs/outputs are float32 regardless of the model's `_fp16` weights. The exact exported
 * signature isn't known up front, so [restore] probes the two input conventions once and caches
 * whichever works: single input `forward(img)` vs `forward(img, fidelity_weight)`. If neither
 * succeeds, [restore] throws and the caller falls back (e.g. reusing the un-restored face).
 *
 * Construction does file I/O + JNI init — call from a background dispatcher. Reuse one instance and
 * [close] it. Loads from APK assets via mmap (requires `noCompress("ptl")`).
 */
class CodeFormerRestorer(context: Context, modelAsset: String = DEFAULT_ASSET) {

    private val module: Module = LiteModuleLoader.loadModuleFromAsset(context.assets, modelAsset)
        .also { Log.i(TAG, "CodeFormer module loaded ($modelAsset)") }

    private enum class Variant { ONE_INPUT, TWO_INPUT }
    private var variant: Variant? = null

    /** Restores [face] (any square face bitmap; resized to 512). Returns a new 512x512 bitmap. */
    fun restore(face: Bitmap): Bitmap {
        val in512 = if (face.width == SIZE && face.height == SIZE) face
        else Bitmap.createScaledBitmap(face, SIZE, SIZE, true)

        val out = try {
            val output = runForward(in512)
            tensorToBitmap(output)
        } finally {
            if (in512 !== face) in512.recycle()
        }
        return out
    }

    private fun runForward(face: Bitmap): Tensor {
        // Use the cached variant if we already found one; otherwise probe in order.
        val order = variant?.let { listOf(it) } ?: Variant.entries.toList()
        var last: Throwable? = null
        for (v in order) {
            try {
                val result = forwardWith(face, v)
                if (variant == null) {
                    variant = v
                    Log.i(TAG, "CodeFormer using input variant=$v")
                }
                return result
            } catch (t: Throwable) {
                last = t
                Log.w(TAG, "CodeFormer variant $v failed: ${t.javaClass.simpleName}: ${t.message}")
            }
        }
        throw RuntimeException("CodeFormer forward failed for all input variants", last)
    }

    private fun forwardWith(face: Bitmap, v: Variant): Tensor {
        val out = when (v) {
            Variant.ONE_INPUT -> module.forward(IValue.from(toFloatTensor(face)))
            Variant.TWO_INPUT -> module.forward(IValue.from(toFloatTensor(face)), IValue.from(fidelityFp32()))
        }
        return pickImageTensor(out)
    }

    // ---- input tensors ([-1,1], NCHW RGB) ----

    private fun toFloatTensor(b: Bitmap): Tensor {
        val px = IntArray(SIZE * SIZE)
        b.getPixels(px, 0, SIZE, 0, 0, SIZE, SIZE)
        val plane = SIZE * SIZE
        val arr = FloatArray(3 * plane)
        for (i in 0 until plane) {
            val p = px[i]
            arr[i] = ((p shr 16 and 0xFF) / 127.5f - 1f)
            arr[plane + i] = ((p shr 8 and 0xFF) / 127.5f - 1f)
            arr[2 * plane + i] = ((p and 0xFF) / 127.5f - 1f)
        }
        return Tensor.fromBlob(arr, longArrayOf(1, 3, SIZE.toLong(), SIZE.toLong()))
    }

    private fun fidelityFp32(): Tensor =
        Tensor.fromBlob(floatArrayOf(FIDELITY), longArrayOf(1))

    // ---- output ----

    private fun pickImageTensor(value: IValue): Tensor {
        if (value.isTensor) return value.toTensor()
        val items: Array<IValue> = when {
            value.isTuple -> value.toTuple()
            value.isList -> value.toList()
            else -> error("Unsupported CodeFormer output type")
        }
        return items.firstOrNull { it.isTensor && it.toTensor().shape().size == 4 }?.toTensor()
            ?: error("No 4D image tensor in CodeFormer output")
    }

    private fun tensorToBitmap(t: Tensor): Bitmap {
        val shape = t.shape()
        val data = floatData(t)
        val dims = shape.drop(1).map { it.toInt() }
        require(dims.size == 3) { "Expected 4D output, got ${shape.joinToString(",")}" }
        val channelFirst = dims[0] == 3
        val h: Int; val w: Int
        if (channelFirst) { h = dims[1]; w = dims[2] } else { h = dims[0]; w = dims[1] }
        val plane = h * w
        val pixels = IntArray(plane)
        if (channelFirst) {
            for (i in 0 until plane) {
                val r = ((data[i] + 1f) * 127.5f).toInt().coerceIn(0, 255)
                val g = ((data[plane + i] + 1f) * 127.5f).toInt().coerceIn(0, 255)
                val b = ((data[2 * plane + i] + 1f) * 127.5f).toInt().coerceIn(0, 255)
                pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        } else {
            for (i in 0 until plane) {
                val base = i * 3
                val r = ((data[base] + 1f) * 127.5f).toInt().coerceIn(0, 255)
                val g = ((data[base + 1] + 1f) * 127.5f).toInt().coerceIn(0, 255)
                val b = ((data[base + 2] + 1f) * 127.5f).toInt().coerceIn(0, 255)
                pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.setPixels(pixels, 0, w, 0, 0, w, h)
        return bmp
    }

    /** Output is always float32 on Android Lite 2.1.0 (no half read support). */
    private fun floatData(t: Tensor): FloatArray = t.dataAsFloatArray

    fun close() {
        try { module.destroy() } catch (_: Exception) {}
    }

    companion object {
        const val DEFAULT_ASSET = "codeformer_app_fp16.ptl"
        const val SIZE = 512
        /** CodeFormer fidelity weight (0=quality, 1=identity); only used by the 2-input variant. */
        private const val FIDELITY = 0.7f
        private const val TAG = "CodeFormer"
    }
}
