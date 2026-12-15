package com.example.prototypemodel.aging

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import com.example.prototypemodel.BuildConfig
import org.pytorch.IValue
import org.pytorch.LiteModuleLoader
import org.pytorch.Module
import org.pytorch.Tensor
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * SAM Aging on-device runner.
 *
 * Loads `aging.ptl` (sam_aging_cpu_fp32.ptl) directly from the APK assets via mmap
 * (requires `noCompress 'ptl'`), so no large filesDir copy is needed.
 * Runs a 256x256 RGB Bitmap through the lite-interpreter module and returns a 512x512 RGB Bitmap.
 *
 * Construction performs file I/O and JNI module init — call from a background dispatcher
 * (`Dispatchers.IO`). Reuse one instance and call [close] when finished.
 *
 * @param modelAsset PTL 파일명. 플레이버별 BuildConfig.AGING_MODEL_ASSET 기본값 사용.
 * @param acceptsTargetAge 모델이 `forward(x, target_age)` 2-입력 시그니처인지 여부.
 *   `sam_aging_multi.ptl` 처럼 나이값을 받는 모델은 true. 기본값은 플레이버의
 *   BuildConfig.AGING_ACCEPTS_TARGET_AGE 를 따른다(v1=true, 나머지=false).
 */
class AgingModelHandler(
    context: Context,
    modelAsset: String = BuildConfig.AGING_MODEL_ASSET,
    val acceptsTargetAge: Boolean = BuildConfig.AGING_ACCEPTS_TARGET_AGE,
) {

    private val module: Module = run {
        verifyZipShape(context.assets, modelAsset)
        try {
            val start = System.currentTimeMillis()
            val m = LiteModuleLoader.loadModuleFromAsset(context.assets, modelAsset)
            val loadTime = System.currentTimeMillis() - start
            Log.i(TAG, "Module loaded in ${loadTime} ms (${loadTime / 1000.0f}s) " +
                    "acceptsTargetAge=$acceptsTargetAge")
            m
        } catch (t: Throwable) {
            Log.e(
                TAG,
                "loadModuleFromAsset failed (abi=${Build.SUPPORTED_ABIS.firstOrNull()}): " +
                        "${t.javaClass.simpleName}: ${t.message}",
                t,
            )
            throw t
        }
    }

    /**
     * 얼굴 aging 추론(나이 미지정 폴백 경로).
     *
     * 2-입력 모델(`acceptsTargetAge=true`)은 두 번째 입력이 절대 target age 이므로
     * 현재 나이를 모르는 이 경로에서는 [DEFAULT_TARGET_AGE] 를 넣는다.
     * 현재 나이를 알 때는 `ageAt(aligned256, currentAge + 3)` 를 사용하라.
     * 1-입력 모델은 노화량이 모델에 고정돼 있다.
     *
     * @param aligned256 256x256 정렬된 얼굴 이미지
     * @return 512x512 노화 변환된 이미지
     * @throws IllegalArgumentException 입력 크기가 256x256이 아닌 경우
     * @throws RuntimeException 추론 실패 시
     */
    fun age(aligned256: Bitmap): Bitmap {
        require(aligned256.width == INPUT_SIZE && aligned256.height == INPUT_SIZE) {
            "Input bitmap must be ${INPUT_SIZE}x${INPUT_SIZE}, got ${aligned256.width}x${aligned256.height}"
        }

        val totalStart = System.currentTimeMillis()

        try {
            // 1. 전처리: Bitmap → Tensor with [-1, 1] normalization
            val prepStart = System.currentTimeMillis()
            val input: Tensor = bitmapToTensor(aligned256)
            logTensorStats("input", input)
            val prepTime = System.currentTimeMillis() - prepStart

            // 2. 추론
            val inferenceStart = System.currentTimeMillis()
            val outValue = if (acceptsTargetAge) {
                // 2-입력 모델은 절대 target age 가 필수. 현재 나이를 모르는 이 폴백 경로에서는
                // 기본값으로 추론한다. 현재 나이를 알면 ageAt(currentAge + 3) 사용 권장.
                val ageTensor = Tensor.fromBlob(floatArrayOf(DEFAULT_TARGET_AGE), longArrayOf(1))
                module.forward(IValue.from(input), IValue.from(ageTensor))
            } else {
                module.forward(IValue.from(input))
            }
            // SAM/pSp 계열은 (latent, image) 또는 (image, latent) 튜플을 반환한다.
            // 첫 원소를 무조건 쓰지 말고, 4D 텐서를 직접 찾는다.
            val output: Tensor = pickImageTensor(outValue)
            val inferenceTime = System.currentTimeMillis() - inferenceStart
            logTensorStats("output", output)

            // 3. 후처리: Tensor → Bitmap
            val postStart = System.currentTimeMillis()
            val result = tensorToBitmap(output)
            val postTime = System.currentTimeMillis() - postStart

            val totalTime = System.currentTimeMillis() - totalStart

            Log.d(TAG, "Timing - prep: ${prepTime}ms, inference: ${inferenceTime}ms, " +
                    "post: ${postTime}ms, total: ${totalTime}ms (${totalTime / 1000.0f}s)")

            return result

        } catch (e: Exception) {
            Log.e(TAG, "Aging inference failed", e)
            throw RuntimeException("Aging inference failed: ${e.message}", e)
        }
    }

    /**
     * 단일 절대 나이값 추론. `forward(x, target_age)` 2-입력 모델 필수.
     *
     * 진행형(progressive) UI 처럼 한 장씩 결과를 받아 바로 표시하고 싶을 때 사용한다.
     *
     * @param aligned256 256x256 정렬된 얼굴
     * @param targetAge 절대 나이값 [0, 100]
     * @return 512x512 결과 Bitmap
     * @throws IllegalStateException 모델이 target_age 입력을 받지 않는 경우
     */
    fun ageAt(aligned256: Bitmap, targetAge: Float): Bitmap {
        check(acceptsTargetAge) {
            "현재 모델은 target_age 입력을 받지 않습니다. " +
                    "acceptsTargetAge=true 로 생성하고 sam_aging_multi.ptl 을 사용하세요."
        }
        require(aligned256.width == INPUT_SIZE && aligned256.height == INPUT_SIZE) {
            "Input bitmap must be ${INPUT_SIZE}x${INPUT_SIZE}, got ${aligned256.width}x${aligned256.height}"
        }
        require(targetAge in 0f..100f) { "target_age must be in [0, 100], got $targetAge" }

        val t0 = System.currentTimeMillis()
        val input: Tensor = bitmapToTensor(aligned256)
        val ageTensor = Tensor.fromBlob(floatArrayOf(targetAge), longArrayOf(1))
        val outValue = module.forward(IValue.from(input), IValue.from(ageTensor))
        val output = pickImageTensor(outValue)
        val bmp = tensorToBitmap(output)
        Log.d(TAG, "ageAt(age=$targetAge) ${System.currentTimeMillis() - t0}ms")
        return bmp
    }

    /**
     * 절대 나이값별 다중 생성. `forward(x, target_age)` 2-입력 모델 필수.
     *
     * 동일한 입력 얼굴을 [targetAges] 의 각 나이값으로 N번 추론해 N개의 결과를 만든다.
     *
     * @param aligned256 256x256 정렬된 얼굴
     * @param targetAges 절대 나이값 배열. 각 값은 [0, 100] 범위.
     * @return targetAges 와 같은 순서의 512x512 결과 리스트
     * @throws IllegalStateException 모델이 target_age 입력을 받지 않는 경우
     */
    fun ageMulti(aligned256: Bitmap, targetAges: FloatArray): List<Bitmap> {
        require(targetAges.isNotEmpty()) { "targetAges must not be empty" }
        val totalStart = System.currentTimeMillis()
        val results = ArrayList<Bitmap>(targetAges.size)
        for ((idx, age) in targetAges.withIndex()) {
            results.add(ageAt(aligned256, age))
            Log.d(TAG, "ageMulti progress ${idx + 1}/${targetAges.size}")
        }
        val total = System.currentTimeMillis() - totalStart
        Log.i(TAG, "ageMulti(${targetAges.size}장) total=${total}ms (${total / 1000.0f}s)")
        return results
    }

    /**
     * "현재 나이 + N년 후" 상대 변환. +5/+7/+10/+20년 그리드 UI 에 바로 사용.
     *
     * @param currentAge 사용자의 현재 나이 [0, 100]
     * @param yearsAhead 더할 연수 배열(예: [5, 7, 10, 20])
     * @return yearsAhead 와 같은 순서의 결과 리스트
     */
    fun ageWithOffsets(
        aligned256: Bitmap,
        currentAge: Float,
        yearsAhead: IntArray,
    ): List<Bitmap> {
        require(currentAge in 0f..100f) { "currentAge must be in [0, 100], got $currentAge" }
        require(yearsAhead.isNotEmpty()) { "yearsAhead must not be empty" }
        val targets = FloatArray(yearsAhead.size) { i ->
            (currentAge + yearsAhead[i]).coerceIn(0f, 100f)
        }
        Log.d(TAG, "ageWithOffsets currentAge=$currentAge years=${yearsAhead.toList()} " +
                "→ targets=${targets.toList()}")
        return ageMulti(aligned256, targets)
    }

    /**
     * 모델 출력에서 4D 이미지 텐서를 골라낸다.
     *
     * Tensor: 그대로 사용. Tuple/List: 4D인 첫 원소를 사용. 못 찾으면 구조를 로그에 덤프 후 실패.
     */
    private fun pickImageTensor(value: IValue): Tensor {
        if (value.isTensor) {
            val t = value.toTensor()
            logIValueShape("output(tensor)", t)
            return t
        }
        val items: Array<IValue> = when {
            value.isTuple -> value.toTuple()
            value.isList -> value.toList()
            else -> error("Unsupported model output type")
        }
        items.forEachIndexed { i, iv ->
            if (iv.isTensor) {
                logIValueShape("output[$i]", iv.toTensor())
            } else {
                Log.d(TAG, "output[$i] non-tensor (tuple=${iv.isTuple} list=${iv.isList})")
            }
        }
        val picked = items.firstOrNull { it.isTensor && it.toTensor().shape().size == 4 }
            ?: error(
                "No 4D image tensor in model output (got ${items.size} items). " +
                        "Check Logcat for shapes."
            )
        return picked.toTensor()
    }

    private fun logIValueShape(label: String, t: Tensor) {
        Log.d(TAG, "$label shape=[${t.shape().joinToString(",")}] dtype-floats=${t.dataAsFloatArray.size}")
    }

    /**
     * Bitmap을 [-1, 1] 범위로 정규화된 Tensor로 변환
     * SAM 모델은 [-1, 1] 범위 입력을 기대함
     */
    private fun bitmapToTensor(bitmap: Bitmap): Tensor {
        val width = bitmap.width
        val height = bitmap.height
        val floatArray = FloatArray(3 * width * height)

        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

        // RGB → [-1, 1] 정규화
        // 기존 [0, 1] 정규화 대신 SAM 학습 시 사용한 [-1, 1] 범위 사용
        for (i in pixels.indices) {
            val pixel = pixels[i]
            // R channel: [0, 255] → [-1, 1]
            floatArray[i] = ((pixel shr 16 and 0xFF) / 127.5f - 1.0f)
            // G channel
            floatArray[width * height + i] = ((pixel shr 8 and 0xFF) / 127.5f - 1.0f)
            // B channel
            floatArray[2 * width * height + i] = ((pixel and 0xFF) / 127.5f - 1.0f)
        }

        return Tensor.fromBlob(floatArray, longArrayOf(1, 3, width.toLong(), height.toLong()))
    }

    /**
     * 텐서 전체 + 각 채널의 min/max/mean을 Logcat에 기록한다.
     * 분홍색 우세 같은 색조 편향이 채널 통계에서 바로 드러난다.
     */
    private fun logTensorStats(label: String, tensor: Tensor) {
        val data = tensor.dataAsFloatArray
        val shape = tensor.shape()
        val plane = if (shape.size == 4) (shape[2] * shape[3]).toInt() else (data.size / 3)

        fun stats(from: Int, to: Int): String {
            var mn = Float.POSITIVE_INFINITY
            var mx = Float.NEGATIVE_INFINITY
            var sum = 0.0
            for (i in from until to) {
                val v = data[i]
                if (v < mn) mn = v
                if (v > mx) mx = v
                sum += v
            }
            return "min=$mn max=$mx mean=${"%.4f".format(sum / (to - from))}"
        }

        Log.d(
            TAG,
            "$label shape=${shape.joinToString(",")} size=${data.size} | " +
                    "all ${stats(0, data.size)}",
        )
        if (data.size >= 3 * plane) {
            Log.d(TAG, "  R-plane ${stats(0, plane)}")
            Log.d(TAG, "  G-plane ${stats(plane, 2 * plane)}")
            Log.d(TAG, "  B-plane ${stats(2 * plane, 3 * plane)}")
        }
    }

    /**
     * [-1, 1] 범위의 Tensor를 Bitmap으로 변환.
     * 실제 모델이 NCHW([1,3,H,W])인지 NHWC([1,H,W,3])인지 텐서 shape으로 판별한다 —
     * 잘못된 가정으로 인덱싱하면 색 반전+노이즈로 나타난다.
     */
    private fun tensorToBitmap(tensor: Tensor): Bitmap {
        val shape = tensor.shape()
        val data = tensor.dataAsFloatArray

        // shape의 batch(==1) 이후 3개 차원에서 채널 축을 찾는다.
        val dims = shape.drop(1).map { it.toInt() }
        require(dims.size == 3) { "Expected 4D output, got shape=${shape.joinToString(",")}" }

        val channelFirst = dims[0] == 3       // [3, H, W]
        val channelLast = dims[2] == 3        // [H, W, 3]
        require(channelFirst || channelLast) {
            "Cannot locate channel dim in shape=${shape.joinToString(",")}"
        }

        val h: Int
        val w: Int
        if (channelFirst) {
            h = dims[1]; w = dims[2]
        } else {
            h = dims[0]; w = dims[1]
        }

        val plane = h * w
        require(data.size >= 3 * plane) {
            "Output tensor too small: size=${data.size} shape=${shape.joinToString(",")}"
        }

        val pixels = IntArray(plane)
        if (channelFirst) {
            // NCHW: data = [R-plane | G-plane | B-plane]
            for (i in 0 until plane) {
                val r = ((data[i] + 1f) * 127.5f).toInt().coerceIn(0, 255)
                val g = ((data[plane + i] + 1f) * 127.5f).toInt().coerceIn(0, 255)
                val b = ((data[2 * plane + i] + 1f) * 127.5f).toInt().coerceIn(0, 255)
                pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        } else {
            // NHWC: data = [R0,G0,B0, R1,G1,B1, ...]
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

    /**
     * 리소스 정리
     * Activity/Fragment onDestroy에서 호출
     */
    fun close() {
        try {
            module.destroy()
            Log.i(TAG, "Module destroyed")
        } catch (e: Exception) {
            Log.e(TAG, "Error destroying module", e)
        }
    }

    companion object {
        const val INPUT_SIZE = 256

        /** 현재 나이를 모르는 [age] 폴백 호출에서 2-입력 모델에 넣을 기본 절대 target_age. */
        private const val DEFAULT_TARGET_AGE = 30f

        private const val TAG = "AgingModel"

        // ZIP signatures: local file header at start, end-of-central-directory at tail.
        private val ZIP_LOCAL_SIG = byteArrayOf(0x50, 0x4B, 0x03, 0x04)
        private val ZIP_EOCD_SIG = byteArrayOf(0x50, 0x4B, 0x05, 0x06)
        private const val EOCD_MIN_SIZE = 22

        /**
         * Validates the asset is shaped like a complete ZIP before handing it to PyTorch.
         *
         * PyTorch's loader otherwise reports the cryptic
         * "pytorchStreamReader failed reading zip archive: failed finding central directory"
         * for any truncation. This pre-check turns that into a clear IOException with the
         * specific byte-level reason.
         *
         * Throws [IOException] for compressed assets, missing local-header magic, or missing
         * EOCD record. Otherwise returns silently.
         */
        private fun verifyZipShape(am: AssetManager, name: String) {
            val afd = try {
                am.openFd(name)
            } catch (e: IOException) {
                throw IOException(
                    "$name is compressed in the APK. Add `android.androidResources.noCompress += \"ptl\"` " +
                            "to app/build.gradle.kts (or `aaptOptions { noCompress 'ptl' }` in Groovy).",
                    e,
                )
            }

            afd.use { fd ->
                val len = fd.declaredLength
                Log.i(TAG, "Verifying asset $name: declaredLength=$len bytes (${len / 1024 / 1024}MB), " +
                        "startOffset=${fd.startOffset}")

                if (len < EOCD_MIN_SIZE.toLong()) {
                    throw IOException("$name is too small to be a ZIP (length=$len)")
                }

                FileInputStream(fd.fileDescriptor).channel.use { ch ->
                    // Check ZIP local file header (first 4 bytes)
                    val head = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
                    ch.read(head, fd.startOffset)
                    head.flip()
                    val headBytes = ByteArray(4).also { head.get(it) }
                    Log.d(TAG, "ZIP header signature: ${headBytes.toHex()}")

                    if (!headBytes.contentEquals(ZIP_LOCAL_SIG)) {
                        throw IOException(
                            "$name does not start with a ZIP local-file-header " +
                                    "(expected 504b0304, got ${headBytes.toHex()}). " +
                                    "The PTL file may be corrupted or incomplete.",
                        )
                    }

                    // Check ZIP end-of-central-directory (last 22 bytes)
                    val tail = ByteBuffer.allocate(EOCD_MIN_SIZE).order(ByteOrder.LITTLE_ENDIAN)
                    ch.read(tail, fd.startOffset + len - EOCD_MIN_SIZE)
                    tail.flip()
                    val tailBytes = ByteArray(EOCD_MIN_SIZE).also { tail.get(it) }
                    val tailSig = tailBytes.copyOfRange(0, 4)
                    Log.d(TAG, "ZIP EOCD signature: ${tailSig.toHex()}")

                    if (!tailSig.contentEquals(ZIP_EOCD_SIG)) {
                        throw IOException(
                            "$name is truncated: missing EOCD signature " +
                                    "(expected 504b0506, got ${tailSig.toHex()}). " +
                                    "The .ptl file in app/src/main/assets is incomplete. " +
                                    "Re-download or re-export the model file.",
                        )
                    }

                    Log.i(TAG, "ZIP validation passed for $name")
                }
            }
        }

        private fun ByteArray.toHex(): String =
            joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }
}