package com.example.prototypemodel.segmentation

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.util.Log
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.ByteBufferExtractor
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.imagesegmenter.ImageSegmenter

/**
 * MediaPipe **Image Segmenter** wrapper using the *selfie multiclass* model.
 *
 * One inference pass produces a per-pixel category mask with these classes:
 *
 * | id | category   |
 * |----|------------|
 * | 0  | background  |
 * | 1  | hair        |
 * | 2  | body-skin   |
 * | 3  | face-skin   |
 * | 4  | clothes     |
 * | 5  | others (accessories) |
 *
 * From this single mask we can derive both outputs the app needs:
 *  - **whole person** (face + upper body): every non-background class — [maskPerson]
 *  - **face only**: the face-skin class — [maskFace]
 *
 * Requires the model asset [MODEL_ASSET] (`selfie_multiclass_256x256.tflite`) in
 * `app/src/main/assets/`. Download it from
 * https://storage.googleapis.com/mediapipe-models/image_segmenter/selfie_multiclass_256x256/float32/latest/selfie_multiclass_256x256.tflite
 *
 * The segmenter loads lazily on first use. If the model asset is missing it logs and returns
 * `null` from [segment]; the mask helpers then return the input bitmap unchanged so callers can
 * degrade gracefully.
 */
class SelfieSegmenter(private val context: Context) {

    private var segmenter: ImageSegmenter? = null
    private var loadFailed = false

    /** Category ids of the selfie-multiclass model. */
    object Category {
        const val BACKGROUND = 0
        const val HAIR = 1
        const val BODY_SKIN = 2
        const val FACE_SKIN = 3
        const val CLOTHES = 4
        const val OTHERS = 5
    }

    /** The full person silhouette: everything except the background. */
    val personCategories: Set<Int> =
        setOf(Category.HAIR, Category.BODY_SKIN, Category.FACE_SKIN, Category.CLOTHES, Category.OTHERS)

    /** Just the facial skin region. */
    val faceCategories: Set<Int> = setOf(Category.FACE_SKIN)

    /** A category mask aligned to the input bitmap: [data]\[y*width + x] = category id. */
    data class Mask(val data: ByteArray, val width: Int, val height: Int)

    private fun ensureLoaded(): ImageSegmenter? {
        segmenter?.let { return it }
        if (loadFailed) return null
        return try {
            val baseOptions = BaseOptions.builder()
                .setModelAssetPath(MODEL_ASSET)
                .build()
            val options = ImageSegmenter.ImageSegmenterOptions.builder()
                .setBaseOptions(baseOptions)
                .setRunningMode(RunningMode.IMAGE)
                .setOutputCategoryMask(true)
                .setOutputConfidenceMasks(false)
                .build()
            ImageSegmenter.createFromOptions(context.applicationContext, options).also {
                segmenter = it
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load segmenter model '$MODEL_ASSET'", e)
            loadFailed = true
            null
        }
    }

    /**
     * Runs segmentation and returns the category mask aligned to [bitmap], or null if the model
     * could not be loaded. Runs synchronously — call from a background thread.
     */
    fun segment(bitmap: Bitmap): Mask? {
        val seg = ensureLoaded() ?: return null

        val argb = if (bitmap.config == Bitmap.Config.ARGB_8888) bitmap
        else bitmap.copy(Bitmap.Config.ARGB_8888, false)

        val mpImage = BitmapImageBuilder(argb).build()
        val result = seg.segment(mpImage)
        val categoryMask = result.categoryMask().orElse(null) ?: return null

        return categoryMask.use { mask ->
            val width = mask.width
            val height = mask.height
            val buffer = ByteBufferExtractor.extract(mask)
            val data = ByteArray(width * height)
            buffer.rewind()
            buffer.get(data, 0, minOf(data.size, buffer.remaining()))
            Mask(data, width, height)
        }
    }

    /**
     * Returns a copy of [bitmap] where every pixel whose segmentation category is NOT in
     * [keep] is replaced with [background]. If the model is unavailable the original bitmap is
     * returned unchanged.
     */
    fun keepCategories(
        bitmap: Bitmap,
        keep: Set<Int>,
        background: Int = Color.BLACK,
    ): Bitmap {
        val mask = segment(bitmap) ?: return bitmap

        // The mask resolution may differ from the bitmap; sample with nearest-neighbour.
        val out = bitmap.copy(Bitmap.Config.ARGB_8888, true)
        val w = out.width
        val h = out.height
        val pixels = IntArray(w * h)
        out.getPixels(pixels, 0, w, 0, 0, w, h)

        val scaleX = mask.width.toFloat() / w
        val scaleY = mask.height.toFloat() / h

        for (y in 0 until h) {
            val my = (y * scaleY).toInt().coerceIn(0, mask.height - 1)
            val rowBase = y * w
            val maskRowBase = my * mask.width
            for (x in 0 until w) {
                val mx = (x * scaleX).toInt().coerceIn(0, mask.width - 1)
                val category = mask.data[maskRowBase + mx].toInt() and 0xFF
                if (category !in keep) {
                    pixels[rowBase + x] = background
                }
            }
        }
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }

    /** Keeps only the facial skin region; everything else becomes [background]. */
    fun maskFace(bitmap: Bitmap, background: Int = Color.BLACK): Bitmap =
        keepCategories(bitmap, faceCategories, background)

    /** Keeps the whole person (face + upper body); the background becomes [background]. */
    fun maskPerson(bitmap: Bitmap, background: Int = Color.BLACK): Bitmap =
        keepCategories(bitmap, personCategories, background)

    fun close() {
        segmenter?.close()
        segmenter = null
    }

    companion object {
        private const val TAG = "SelfieSegmenter"
        const val MODEL_ASSET = "selfie_multiclass_256x256.tflite"
    }
}
