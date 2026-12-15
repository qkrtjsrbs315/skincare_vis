package com.example.prototypemodel.aging

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.Shader
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarkerResult
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

class FaceNotFoundException(message: String) : Exception(message)

/**
 * FFHQ-style face alignment, powered by MediaPipe **Face Landmarker**.
 *
 * Reference: NVlabs/ffhq-dataset & yuval-alaluf/SAM `scripts/align_all_parallel.py::align_face`.
 * The 4 source-quad corners of the canonical FFHQ crop are warped to a square output via
 * [Matrix.setPolyToPoly], which keeps the same projective behaviour as the Python reference's
 * `PIL.Image.transform(QUAD)`.
 *
 * The eye/mouth points required by the FFHQ math are derived from the 478-point MediaPipe
 * FaceMesh (see the landmark-index constants below), replacing the previous ML Kit detector.
 *
 * Requires the model asset [MODEL_ASSET] (`face_landmarker.task`) in `app/src/main/assets/`.
 * Download it from
 * https://storage.googleapis.com/mediapipe-models/face_landmarker/face_landmarker/float16/latest/face_landmarker.task
 */
object FaceAligner {

    const val MODEL_ASSET = "face_landmarker.task"

    // MediaPipe FaceMesh landmark indices. These names are SUBJECT-relative (the subject's own
    // left/right). Note the FFHQ math in computeFfhqQuad is IMAGE-relative instead, so alignFace
    // maps the subject's RIGHT eye to the image-left position it expects (see the swap there).
    private val RIGHT_EYE_INDICES = intArrayOf(33, 133, 159, 145) // subject's right eye (image left): corners + lids
    private val LEFT_EYE_INDICES = intArrayOf(362, 263, 386, 374)  // subject's left eye (image right): corners + lids
    private const val MOUTH_RIGHT_INDEX = 61  // subject's right mouth corner
    private const val MOUTH_LEFT_INDEX = 291  // subject's left mouth corner

    // MediaPipe FaceMesh FACE_OVAL ring (ordered), used to build the paste-back mask so the
    // composite replaces the whole face and feathers only at the face↔background boundary.
    private val FACE_OVAL_INDICES = intArrayOf(
        10, 338, 297, 332, 284, 251, 389, 356, 454, 323, 361, 288,
        397, 365, 379, 378, 400, 377, 152, 148, 176, 149, 150, 136,
        172, 58, 132, 93, 234, 127, 162, 21, 54, 103, 67, 109,
    )

    // Curated FaceMesh landmarks (eyes, eyebrows, nose, lips) used by [matchFeatureGeometry] as
    // thin-plate-spline control points. A spread-out but stable subset — it pins the proportions /
    // sizes of the eyes, nose and mouth without overfitting to noisy per-vertex jitter. The
    // FACE_OVAL ring is added on top at runtime to anchor the overall face shape.
    private val MATCH_FEATURE_INDICES = intArrayOf(
        // right eye (image left) + left eye (image right) contours
        33, 133, 159, 145, 158, 153, 160, 144, 157, 173, 163, 7, 246,
        362, 263, 386, 374, 385, 380, 387, 373, 384, 398, 390, 249, 466,
        // eyebrows
        70, 63, 105, 66, 107, 55, 65, 336, 296, 334, 293, 300, 285, 295,
        // nose
        1, 4, 5, 6, 19, 94, 168, 197, 195, 98, 327, 2, 129, 358,
        // lips (outer + inner)
        61, 291, 0, 17, 13, 14, 37, 267, 84, 314, 40, 270, 91, 321, 146, 375,
        78, 308, 80, 310, 88, 318, 95, 324,
    )

    // Outward expansion of the face-oval polygon (around its centroid) so the fully-opaque region
    // safely covers the aged face — whose jaw/cheeks may be slightly larger than the original.
    private const val FACE_OVAL_EXPAND = 1.08f

    // Upper bound for the upscaled paste resolution in [pasteBack], to cap memory/time for the
    // sharpening pass on large source images. 1024px comfortably exceeds any on-screen face size.
    private const val MAX_PASTE_SIZE = 1024

    // Mesh resolution (cells per axis) for the geometry-matching warp in [matchFeatureGeometry].
    // 24 keeps the TPS displacement field smooth without a visible faceted look.
    private const val MATCH_MESH = 24

    // Inward erosion (toward centroid) of the face oval when building the sharpening weight, so the
    // unsharp mask stops before the contour and produces no halo/shadow ring there.
    private const val SHARPEN_INTERIOR = 0.82f

    // Highlight protection for [unsharpMask], to stop specular spots (oily T-zone, pore/eye
    // catchlights) from being pushed past 255 into pure-white speckles ("white dots").
    // - Above HIGHLIGHT_KNEE luminance the sharpening amount rolls off toward HIGHLIGHT_FLOOR.
    // - OVERSHOOT_CAP bounds the per-channel detail boost so no single pixel can jump to white.
    private const val HIGHLIGHT_KNEE = 205f
    private const val HIGHLIGHT_FLOOR = 0.15f
    private const val OVERSHOOT_CAP = 26f

    @Volatile
    private var landmarker: FaceLandmarker? = null

    private fun getLandmarker(context: Context): FaceLandmarker {
        landmarker?.let { return it }
        return synchronized(this) {
            landmarker ?: createLandmarker(context).also { landmarker = it }
        }
    }

    private fun createLandmarker(context: Context): FaceLandmarker {
        val baseOptions = BaseOptions.builder()
            .setModelAssetPath(MODEL_ASSET)
            .build()
        val options = FaceLandmarker.FaceLandmarkerOptions.builder()
            .setBaseOptions(baseOptions)
            .setRunningMode(RunningMode.IMAGE)
            .setNumFaces(1)
            .build()
        return try {
            FaceLandmarker.createFromOptions(context.applicationContext, options)
        } catch (e: Exception) {
            throw FaceNotFoundException(
                "얼굴 랜드마크 모델($MODEL_ASSET)을 불러오지 못했습니다. assets에 모델 파일이 있는지 확인해주세요."
            )
        }
    }

    /**
     * The result of [alignFace]: the cropped square fed to the model, plus the FFHQ [quad]
     * (4 corners TL, BL, BR, TR in **source-image** coordinates) used to produce it. Keep the
     * [quad] so a model output can later be warped back onto the original image via [pasteBack].
     */
    data class AlignedFace(
        val bitmap: Bitmap,
        val quad: FloatArray,
        /** Face-oval polygon as normalized [x0,y0,x1,y1,...] coords in the aligned-square space. */
        val faceOval: FloatArray,
    )

    /**
     * Detects the largest face and returns an FFHQ-aligned [outputSize] x [outputSize] bitmap.
     * Runs MediaPipe inference synchronously, so call from a background dispatcher.
     */
    fun align(context: Context, source: Bitmap, outputSize: Int = 256): Bitmap =
        alignFace(context, source, outputSize).bitmap

    /**
     * Like [align] but also returns the FFHQ [AlignedFace.quad] so the aligned crop (or a model
     * output derived from it) can be composited back onto [source] with [pasteBack].
     */
    fun alignFace(context: Context, source: Bitmap, outputSize: Int = 256): AlignedFace {
        val landmarks = detectLargestFaceLandmarks(context, source)
            ?: throw FaceNotFoundException("얼굴을 찾을 수 없습니다. 정면 얼굴 사진을 사용해주세요.")

        val w = source.width.toFloat()
        val h = source.height.toFloat()

        // The FFHQ math (computeFfhqQuad) is IMAGE-relative: it expects eye_to_eye =
        // rightEye - leftEye to point toward the image's +x (right), exactly like the NVlabs/SAM
        // reference where lm_eye_left = the image-left eye. So leftEye must be the eye on the
        // image's LEFT, which is the subject's RIGHT eye (RIGHT_EYE_INDICES), and vice versa.
        // (Feeding subject-relative left/right here flips eye_to_eye, which breaks the crop's
        // scale and inverts roll compensation -> tilted, mis-positioned alignment.)
        val leftEye = averagePoint(landmarks, RIGHT_EYE_INDICES, w, h)
        val rightEye = averagePoint(landmarks, LEFT_EYE_INDICES, w, h)
        // Only the mouth midpoint is used downstream, so corner L/R order is irrelevant here.
        val mouthLeft = pointAt(landmarks, MOUTH_LEFT_INDEX, w, h)
        val mouthRight = pointAt(landmarks, MOUTH_RIGHT_INDEX, w, h)
        if (leftEye == null || rightEye == null || mouthLeft == null || mouthRight == null) {
            throw FaceNotFoundException("얼굴 랜드마크를 찾을 수 없습니다. 정면 얼굴 사진을 사용해주세요.")
        }

        val quad = computeFfhqQuad(leftEye, rightEye, mouthLeft, mouthRight)
        val faceOval = computeFaceOvalNormalized(landmarks, quad, w, h, outputSize)
        return AlignedFace(warpQuadToSquare(source, quad, outputSize), quad, faceOval)
    }

    /**
     * Warps the generated [aged] face so its facial-feature geometry (eye/nose/mouth positions,
     * sizes and overall proportions) matches the [reference] face — typically the aligned input crop
     * fed to the model. Both are assumed to be in the SAME FFHQ-aligned space (only resolution may
     * differ); MediaPipe landmarks are normalized, so the resolutions need not match.
     *
     * A thin-plate spline is fit from the aged landmarks (source) to the reference landmarks
     * (target) over a curated set of feature points plus the face-oval ring, with the image frame
     * anchored so only the face region moves. The aged **texture** (wrinkles, tone) is preserved —
     * only geometry is corrected. Runs two MediaPipe detections, so call from a background thread.
     *
     * If a face can't be detected in either image, [aged] is returned unchanged.
     *
     * @return a new bitmap the same size as [aged]; [aged] itself is left untouched.
     */
    fun matchFeatureGeometry(context: Context, aged: Bitmap, reference: Bitmap): Bitmap {
        val agedLm = detectLargestFaceLandmarks(context, aged) ?: return aged
        val refLm = detectLargestFaceLandmarks(context, reference) ?: return aged

        val w = aged.width
        val h = aged.height
        val wf = w.toFloat()
        val hf = h.toFloat()

        // Build TPS correspondences in aged-pixel space: src = aged landmark, dst = reference
        // landmark (both normalized -> scaled to the aged bitmap). Displacement = dst - src.
        val indices = (MATCH_FEATURE_INDICES.toList() + FACE_OVAL_INDICES.toList()).distinct()
        val srcX = ArrayList<Float>(indices.size + 8)
        val srcY = ArrayList<Float>(indices.size + 8)
        val dispX = ArrayList<Float>(indices.size + 8)
        val dispY = ArrayList<Float>(indices.size + 8)
        for (idx in indices) {
            if (idx !in agedLm.indices || idx !in refLm.indices) continue
            val a = agedLm[idx]
            val r = refLm[idx]
            val ax = a.x() * wf
            val ay = a.y() * hf
            srcX.add(ax)
            srcY.add(ay)
            dispX.add(r.x() * wf - ax)
            dispY.add(r.y() * hf - ay)
        }
        if (srcX.size < 8) return aged // too few correspondences to warp reliably

        // Anchor the frame (corners + edge midpoints) with zero displacement so borders stay fixed.
        for (ax in floatArrayOf(0f, wf * 0.5f, wf)) {
            for (ay in floatArrayOf(0f, hf * 0.5f, hf)) {
                if (ax == wf * 0.5f && ay == hf * 0.5f) continue // skip centre (inside the face)
                srcX.add(ax); srcY.add(ay); dispX.add(0f); dispY.add(0f)
            }
        }

        val tps = TpsWarp.fit(srcX.toFloatArray(), srcY.toFloatArray(), dispX.toFloatArray(), dispY.toFloatArray())
            ?: return aged

        // Sample the displacement field on a regular mesh and warp via drawBitmapMesh.
        val grid = MATCH_MESH
        val verts = FloatArray((grid + 1) * (grid + 1) * 2)
        var vi = 0
        for (gy in 0..grid) {
            val py = hf * gy / grid
            for (gx in 0..grid) {
                val px = wf * gx / grid
                verts[vi++] = px + tps.evalX(px, py)
                verts[vi++] = py + tps.evalY(px, py)
            }
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        Canvas(out).drawBitmapMesh(aged, grid, grid, verts, 0, null, 0, paint)
        return out
    }

    /**
     * Maps the FACE_OVAL landmarks into the aligned-square space (via the same forward warp used
     * for the crop), expands them outward around their centroid by [FACE_OVAL_EXPAND], and returns
     * them as normalized [0,1] coords. Resolution-independent, so it works for any model output
     * size in [pasteBack].
     */
    private fun computeFaceOvalNormalized(
        landmarks: List<com.google.mediapipe.tasks.components.containers.NormalizedLandmark>,
        quad: FloatArray,
        width: Float,
        height: Float,
        outputSize: Int,
    ): FloatArray {
        val sizeF = outputSize.toFloat()
        val dst = floatArrayOf(0f, 0f, 0f, sizeF, sizeF, sizeF, sizeF, 0f)
        val forward = Matrix().apply { setPolyToPoly(quad, 0, dst, 0, 4) }

        val pts = FloatArray(FACE_OVAL_INDICES.size * 2)
        for (i in FACE_OVAL_INDICES.indices) {
            val idx = FACE_OVAL_INDICES[i]
            val lm = if (idx in landmarks.indices) landmarks[idx] else null
            pts[i * 2] = (lm?.x() ?: 0.5f) * width
            pts[i * 2 + 1] = (lm?.y() ?: 0.5f) * height
        }
        forward.mapPoints(pts)

        var cx = 0f
        var cy = 0f
        val n = pts.size / 2
        for (i in 0 until n) { cx += pts[i * 2]; cy += pts[i * 2 + 1] }
        cx /= n; cy /= n

        for (i in 0 until n) {
            pts[i * 2] = (cx + (pts[i * 2] - cx) * FACE_OVAL_EXPAND) / sizeF
            pts[i * 2 + 1] = (cy + (pts[i * 2 + 1] - cy) * FACE_OVAL_EXPAND) / sizeF
        }
        return pts
    }

    /**
     * Composites a model output [processed] (the aged face, in the **aligned square** space —
     * any size, assumed square) back onto a copy of the [original] image, using the inverse of
     * the FFHQ alignment so the face lands at its original position, scale and rotation. The
     * original background is preserved.
     *
     * Blending: when [faceOval] (from [AlignedFace.faceOval]) is supplied, the composite is masked
     * to the actual face contour with a soft edge, so the *whole* face is replaced and the feather
     * happens only at the face↔background boundary — this avoids the warped/ghosted look caused by
     * a plain ellipse cutting across the jaw and forehead. Without [faceOval] it falls back to an
     * elliptical feather.
     *
     * SAM-family outputs drift in overall skin tone/brightness, which shows up as a ghosted
     * double-edge in the feather band. To remove it, pass [colorReference] (the original aligned
     * crop fed to the model): the processed face's per-channel colour statistics are matched to
     * the reference's over the central face region before compositing, so the pasted face shares
     * the original's tone and the blend becomes seamless.
     *
     * @param colorReference original aligned crop to match colour against; null disables matching.
     * @param matchStrength 0..1 interpolation toward the colour-matched result (1 = full match).
     * @param faceOval normalized face-oval polygon for contour masking; null uses an ellipse.
     * @param featherInner normalized radius (0..1) inside which the pasted face is fully opaque
     *   (ellipse fallback only).
     * @param featherOuter normalized radius (0..1) at which the pasted face fades to fully
     *   transparent (ellipse fallback only).
     * @param sharpen unsharp-mask amount applied to the face before compositing (0 disables). The
     *   model output is first upscaled to the on-screen face size so the bilinear paste warp no
     *   longer softens detail, then sharpened — together this keeps the contour and features crisp.
     * @param contourSoftness face-oval mask feather width as a fraction of the (upscaled) face
     *   width. Smaller = crisper contour; too small can reveal the face/background seam.
     */
    fun pasteBack(
        original: Bitmap,
        processed: Bitmap,
        quad: FloatArray,
        colorReference: Bitmap? = null,
        matchStrength: Float = 0.85f,
        faceOval: FloatArray? = null,
        featherInner: Float = 0.60f,
        featherOuter: Float = 0.98f,
        sharpen: Float = 0.6f,
        contourSoftness: Float = 0.022f,
    ): Bitmap {
        val out = original.copy(Bitmap.Config.ARGB_8888, true)

        val corrected = colorReference?.let { matchColor(processed, it, featherInner, matchStrength) }
            ?: processed

        // Upscale the (256px) model output to the actual on-screen face size BEFORE the paste warp,
        // so detail is resampled once at high quality instead of being stretched by the warp's
        // bilinear filter; then apply an unsharp mask for a crisper contour and features.
        val target = maxQuadEdge(quad).roundToInt().coerceIn(corrected.width, MAX_PASTE_SIZE)
        val upscaled = if (target > corrected.width) {
            Bitmap.createScaledBitmap(corrected, target, target, true)
        } else {
            corrected
        }
        // Confine sharpening to the face interior (via the face oval) so it doesn't create a halo
        // ("shadow ring") at the face↔background contour.
        val sharp = if (sharpen > 0f) unsharpMask(upscaled, sharpen, faceOval) else upscaled

        val feathered = if (faceOval != null && faceOval.size >= 6) {
            applyFaceOvalMask(sharp, faceOval, contourSoftness)
        } else {
            applyEllipticalFeather(sharp, featherInner, featherOuter)
        }
        // Recycle every intermediate we created (never the caller-owned `processed`, never `feathered`).
        for (tmp in listOf(corrected, upscaled, sharp).distinct()) {
            if (tmp !== processed && tmp !== feathered) tmp.recycle()
        }

        val n = feathered.width.toFloat()
        // Source-square corners in the SAME order as the FFHQ quad (TL, BL, BR, TR).
        val srcSquare = floatArrayOf(
            0f, 0f,
            0f, n,
            n, n,
            n, 0f,
        )
        // Inverse of the alignment warp: square -> source-space quad.
        val inverse = Matrix()
        inverse.setPolyToPoly(srcSquare, 0, quad, 0, 4)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        Canvas(out).drawBitmap(feathered, inverse, paint)
        if (feathered !== processed) feathered.recycle()
        return out
    }

    /**
     * Reinhard-style colour transfer: returns a copy of [target] whose per-channel mean/std are
     * shifted to match [reference], both measured over the central elliptical region (radius <
     * [innerRadius]) so background pixels don't skew the match. [strength] interpolates between the
     * original and matched colour (1 = full match). Local detail (wrinkles, etc.) is preserved —
     * only the global colour distribution moves.
     */
    private fun matchColor(
        target: Bitmap,
        reference: Bitmap,
        innerRadius: Float,
        strength: Float,
    ): Bitmap {
        val ref = channelStats(reference, innerRadius)
        val tgt = channelStats(target, innerRadius)

        // Per-channel gain = std_ref / std_tgt, clamped to avoid blowing up flat regions.
        fun gain(refStd: Float, tgtStd: Float) = (refStd / (tgtStd + 1e-3f)).coerceIn(0.5f, 2.0f)
        val gainR = gain(ref[3], tgt[3])
        val gainG = gain(ref[4], tgt[4])
        val gainB = gain(ref[5], tgt[5])

        val w = target.width
        val h = target.height
        val pixels = IntArray(w * h)
        target.getPixels(pixels, 0, w, 0, 0, w, h)

        for (i in pixels.indices) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF

            val mr = (r - tgt[0]) * gainR + ref[0]
            val mg = (g - tgt[1]) * gainG + ref[1]
            val mb = (b - tgt[2]) * gainB + ref[2]

            val nr = (r + (mr - r) * strength).toInt().coerceIn(0, 255)
            val ng = (g + (mg - g) * strength).toInt().coerceIn(0, 255)
            val nb = (b + (mb - b) * strength).toInt().coerceIn(0, 255)

            pixels[i] = (c and 0xFF000000.toInt()) or (nr shl 16) or (ng shl 8) or nb
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }

    /** Returns [meanR, meanG, meanB, stdR, stdG, stdB] over the central ellipse (r < [innerRadius]). */
    private fun channelStats(bitmap: Bitmap, innerRadius: Float): FloatArray {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val cx = (w - 1) * 0.5f
        val cy = (h - 1) * 0.5f
        val rx = w * 0.5f
        val ry = h * 0.5f
        val rInner = innerRadius.coerceIn(0.1f, 1f)

        var sumR = 0.0; var sumG = 0.0; var sumB = 0.0
        var sqR = 0.0; var sqG = 0.0; var sqB = 0.0
        var count = 0L

        for (y in 0 until h) {
            val rowBase = y * w
            val ny = (y - cy) / ry
            for (x in 0 until w) {
                val nx = (x - cx) / rx
                if (sqrt(nx * nx + ny * ny) > rInner) continue
                val c = pixels[rowBase + x]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                sumR += r; sumG += g; sumB += b
                sqR += (r * r).toDouble(); sqG += (g * g).toDouble(); sqB += (b * b).toDouble()
                count++
            }
        }
        if (count == 0L) return floatArrayOf(0f, 0f, 0f, 1f, 1f, 1f)

        val n = count.toDouble()
        val mr = sumR / n; val mg = sumG / n; val mb = sumB / n
        fun std(sq: Double, mean: Double) = sqrt((sq / n - mean * mean).coerceAtLeast(0.0)).toFloat()
        return floatArrayOf(
            mr.toFloat(), mg.toFloat(), mb.toFloat(),
            std(sqR, mr), std(sqG, mg), std(sqB, mb),
        )
    }

    /**
     * Returns an ARGB copy of [src] whose alpha is the soft-edged face-oval mask built from the
     * normalized [ovalNorm] polygon: opaque across the whole face, with a blurred falloff at the
     * contour so it blends into the surrounding background. The face interior is fully opaque, so
     * no part of the face is alpha-blended with the original underneath (no ghosting/warp).
     */
    private fun applyFaceOvalMask(src: Bitmap, ovalNorm: FloatArray, softness: Float = 0.022f): Bitmap {
        val w = src.width
        val h = src.height

        // 1) Rasterize the (soft) face-oval mask.
        val mask = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val path = Path().apply {
            moveTo(ovalNorm[0] * w, ovalNorm[1] * h)
            var i = 2
            while (i + 1 < ovalNorm.size) {
                lineTo(ovalNorm[i] * w, ovalNorm[i + 1] * h)
                i += 2
            }
            close()
        }
        val blur = (w * softness).coerceAtLeast(1f)
        val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            style = Paint.Style.FILL
            maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
        }
        Canvas(mask).drawPath(path, maskPaint)

        // 2) Copy src RGB, take alpha from the mask.
        val srcPx = IntArray(w * h)
        val maskPx = IntArray(w * h)
        src.getPixels(srcPx, 0, w, 0, 0, w, h)
        mask.getPixels(maskPx, 0, w, 0, 0, w, h)
        for (i in srcPx.indices) {
            val a = (maskPx[i] ushr 24) and 0xFF
            srcPx[i] = (a shl 24) or (srcPx[i] and 0x00FFFFFF)
        }
        mask.recycle()

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(srcPx, 0, w, 0, 0, w, h)
        return out
    }

    /**
     * Returns an ARGB copy of [src] whose alpha fades from opaque (inside [inner]) to transparent
     * (outside [outer]) along an ellipse inscribed in the bitmap. Radii are normalized so 1.0 is
     * the bitmap edge. Used to soften the pasted-face boundary in [pasteBack].
     */
    private fun applyEllipticalFeather(src: Bitmap, inner: Float, outer: Float): Bitmap {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)

        val cx = (w - 1) * 0.5f
        val cy = (h - 1) * 0.5f
        val rx = w * 0.5f
        val ry = h * 0.5f
        val span = (outer - inner).coerceAtLeast(1e-3f)

        for (y in 0 until h) {
            val rowBase = y * w
            val ny = (y - cy) / ry
            for (x in 0 until w) {
                val nx = (x - cx) / rx
                val r = sqrt(nx * nx + ny * ny)
                val t = ((r - inner) / span).coerceIn(0f, 1f)
                // smoothstep, then invert so center=1, edge=0
                val a = 1f - (t * t * (3f - 2f * t))
                val alpha = (a * 255f).toInt().coerceIn(0, 255)
                val c = pixels[rowBase + x]
                pixels[rowBase + x] = (alpha shl 24) or (c and 0x00FFFFFF)
            }
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }

    /**
     * Detects the largest face in [bitmap] and returns all 478 MediaPipe FaceMesh landmarks as
     * pixel coordinates ([PointF]) in [bitmap]'s space, or null if no face is found. Used by the
     * procedural skin features to build region masks (skin / cheek / T-zone). Runs MediaPipe
     * synchronously — call off the UI thread.
     */
    fun detectLandmarksPx(context: Context, bitmap: Bitmap): List<PointF>? {
        val lm = detectLargestFaceLandmarks(context, bitmap) ?: return null
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()
        return lm.map { PointF(it.x() * w, it.y() * h) }
    }

    /**
     * Public Reinhard colour transfer: returns a copy of [target] whose tone (per-channel mean/std
     * over the central face region) matches [reference]. Used to neutralize the SAM model's tone
     * drift on the aged base before a colour skin feature is applied, so the feature's intended
     * tint isn't later cancelled by paste-back colour matching.
     */
    fun toneMatch(target: Bitmap, reference: Bitmap, strength: Float = 0.85f): Bitmap =
        matchColor(target, reference, 0.60f, strength)

    /**
     * Detects the largest face and returns its bounding box in normalized [0,1] coordinates
     * (relative to [bitmap]), or null if no face is found. Light enough for a live capture guide
     * when run on a downscaled frame; reuses the shared landmarker. Call off the UI thread.
     */
    fun detectFaceBoundsNormalized(context: Context, bitmap: Bitmap): RectF? {
        val lm = detectLargestFaceLandmarks(context, bitmap) ?: return null
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        for (p in lm) {
            val x = p.x()
            val y = p.y()
            if (x < minX) minX = x
            if (x > maxX) maxX = x
            if (y < minY) minY = y
            if (y > maxY) maxY = y
        }
        if (minX > maxX || minY > maxY) return null
        return RectF(minX, minY, maxX, maxY)
    }

    /** Returns the 478 normalized landmarks of the largest detected face, or null if none. */
    private fun detectLargestFaceLandmarks(
        context: Context,
        bitmap: Bitmap,
    ): List<com.google.mediapipe.tasks.components.containers.NormalizedLandmark>? {
        // MediaPipe expects an ARGB_8888 bitmap.
        val argb = if (bitmap.config == Bitmap.Config.ARGB_8888) bitmap
        else bitmap.copy(Bitmap.Config.ARGB_8888, false)

        val mpImage = BitmapImageBuilder(argb).build()
        val result: FaceLandmarkerResult = getLandmarker(context).detect(mpImage)
        val faces = result.faceLandmarks()
        if (faces.isEmpty()) return null
        // numFaces=1, so the single result is the most prominent face.
        return faces[0]
    }

    private fun pointAt(
        landmarks: List<com.google.mediapipe.tasks.components.containers.NormalizedLandmark>,
        index: Int,
        width: Float,
        height: Float,
    ): PointF? {
        if (index !in landmarks.indices) return null
        val lm = landmarks[index]
        return PointF(lm.x() * width, lm.y() * height)
    }

    private fun averagePoint(
        landmarks: List<com.google.mediapipe.tasks.components.containers.NormalizedLandmark>,
        indices: IntArray,
        width: Float,
        height: Float,
    ): PointF? {
        var sx = 0f
        var sy = 0f
        var count = 0
        for (i in indices) {
            if (i !in landmarks.indices) continue
            val lm = landmarks[i]
            sx += lm.x()
            sy += lm.y()
            count++
        }
        if (count == 0) return null
        return PointF(sx / count * width, sy / count * height)
    }

    /**
     * Computes the 4 source-quad corners (TL, BL, BR, TR) of the FFHQ canonical crop in the
     * source image's coordinate space.
     */
    private fun computeFfhqQuad(
        leftEye: PointF,
        rightEye: PointF,
        mouthLeft: PointF,
        mouthRight: PointF,
    ): FloatArray {
        val eyeAvgX = (leftEye.x + rightEye.x) * 0.5f
        val eyeAvgY = (leftEye.y + rightEye.y) * 0.5f
        val mouthAvgX = (mouthLeft.x + mouthRight.x) * 0.5f
        val mouthAvgY = (mouthLeft.y + mouthRight.y) * 0.5f

        val eyeToEyeX = rightEye.x - leftEye.x
        val eyeToEyeY = rightEye.y - leftEye.y
        val eyeToMouthX = mouthAvgX - eyeAvgX
        val eyeToMouthY = mouthAvgY - eyeAvgY

        // x = eye_to_eye - flipud(eye_to_mouth) * [-1, 1]
        //   = (eye_to_eye.x - (-eye_to_mouth.y), eye_to_eye.y - eye_to_mouth.x)
        var xx = eyeToEyeX - (-eyeToMouthY)
        var xy = eyeToEyeY - eyeToMouthX

        val xLen = hypot(xx, xy)
        if (xLen <= 0f) throw FaceNotFoundException("얼굴 정렬 실패")

        // x /= |x|
        xx /= xLen
        xy /= xLen

        // x *= max(|eye_to_eye| * 2.0, |eye_to_mouth| * 1.8)
        val scale = max(
            hypot(eyeToEyeX, eyeToEyeY) * 2.0f,
            hypot(eyeToMouthX, eyeToMouthY) * 1.8f,
        )
        xx *= scale
        xy *= scale

        // y = flipud(x) * [-1, 1] = (-x.y, x.x)
        val yx = -xy
        val yy = xx

        // c = eye_avg + eye_to_mouth * 0.1
        val cx = eyeAvgX + eyeToMouthX * 0.1f
        val cy = eyeAvgY + eyeToMouthY * 0.1f

        // quad corners in src-space: TL, BL, BR, TR (matches PIL QUAD order)
        return floatArrayOf(
            cx - xx - yx, cy - xy - yy, // TL
            cx - xx + yx, cy - xy + yy, // BL
            cx + xx + yx, cy + xy + yy, // BR
            cx + xx - yx, cy + xy - yy, // TR
        )
    }

    /** Longest edge of the FFHQ [quad] (TL, BL, BR, TR) in source pixels — the on-screen face size. */
    private fun maxQuadEdge(quad: FloatArray): Float {
        fun edge(a: Int, b: Int) = hypot(quad[b] - quad[a], quad[b + 1] - quad[a + 1])
        return maxOf(
            edge(0, 6), // TL -> TR (top)
            edge(0, 2), // TL -> BL (left)
            edge(2, 4), // BL -> BR (bottom)
            edge(6, 4), // TR -> BR (right)
        )
    }

    /**
     * Returns an unsharp-masked copy of [src] (alpha preserved): `out = src + amount * (src - blur)`,
     * where `blur` is a separable Gaussian. Amplifies local contrast so edges/wrinkles read crisper
     * after the model's soft 256px output is upscaled for paste-back. The blur radius scales with the
     * image so the effect is resolution-independent.
     *
     * When [ovalNorm] is supplied, the sharpening is **weighted to the face interior** and faded to
     * zero before the contour. This prevents the dark/bright halo (a shadow-like ring) that a plain
     * unsharp mask produces along the strong face↔background edge of the FFHQ crop. [ovalNorm] is the
     * normalized face-oval polygon (as in [applyFaceOvalMask]).
     */
    private fun unsharpMask(src: Bitmap, amount: Float, ovalNorm: FloatArray? = null): Bitmap {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)

        val r = FloatArray(w * h)
        val g = FloatArray(w * h)
        val b = FloatArray(w * h)
        for (i in px.indices) {
            val c = px[i]
            r[i] = ((c shr 16) and 0xFF).toFloat()
            g[i] = ((c shr 8) and 0xFF).toFloat()
            b[i] = (c and 0xFF).toFloat()
        }

        val radius = (w / 512f).coerceIn(1f, 3f)
        val br = gaussianBlur(r, w, h, radius)
        val bg = gaussianBlur(g, w, h, radius)
        val bb = gaussianBlur(b, w, h, radius)

        // Per-pixel sharpening weight: 1 deep inside the face, ramping to 0 at/near the contour.
        val weight = if (ovalNorm != null && ovalNorm.size >= 6) interiorWeight(w, h, ovalNorm) else null

        for (i in px.indices) {
            val a = if (weight != null) amount * weight[i] else amount
            // Roll the sharpening amount off on bright pixels so highlights aren't blown to white.
            val lum = 0.299f * r[i] + 0.587f * g[i] + 0.114f * b[i]
            val hi = ((lum - HIGHLIGHT_KNEE) / (255f - HIGHLIGHT_KNEE)).coerceIn(0f, 1f)
            val aEff = a * (1f - hi * hi * (1f - HIGHLIGHT_FLOOR))
            // Cap the per-channel detail boost so a lone bright speck can't spike to pure white.
            val dr = (aEff * (r[i] - br[i])).coerceIn(-OVERSHOOT_CAP, OVERSHOOT_CAP)
            val dg = (aEff * (g[i] - bg[i])).coerceIn(-OVERSHOOT_CAP, OVERSHOOT_CAP)
            val db = (aEff * (b[i] - bb[i])).coerceIn(-OVERSHOOT_CAP, OVERSHOOT_CAP)
            val nr = (r[i] + dr).roundToInt().coerceIn(0, 255)
            val ng = (g[i] + dg).roundToInt().coerceIn(0, 255)
            val nb = (b[i] + db).roundToInt().coerceIn(0, 255)
            px[i] = (px[i] and 0xFF000000.toInt()) or (nr shl 16) or (ng shl 8) or nb
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(px, 0, w, 0, 0, w, h)
        return out
    }

    /**
     * Rasterizes a [0,1] weight map from the face-oval polygon, eroded inward toward its centroid and
     * heavily blurred so it is 1 deep inside the face and falls to 0 before reaching the contour. Used
     * to confine sharpening to the interior so no halo forms at the face edge.
     */
    private fun interiorWeight(w: Int, h: Int, ovalNorm: FloatArray): FloatArray {
        val n = ovalNorm.size / 2
        var cx = 0f
        var cy = 0f
        for (i in 0 until n) { cx += ovalNorm[i * 2]; cy += ovalNorm[i * 2 + 1] }
        cx /= n; cy /= n

        val mask = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val path = Path()
        for (i in 0 until n) {
            // Erode toward the centroid so the opaque core sits well inside the contour.
            val x = (cx + (ovalNorm[i * 2] - cx) * SHARPEN_INTERIOR) * w
            val y = (cy + (ovalNorm[i * 2 + 1] - cy) * SHARPEN_INTERIOR) * h
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        val blur = (w * 0.06f).coerceAtLeast(1f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            style = Paint.Style.FILL
            maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
        }
        Canvas(mask).drawPath(path, paint)

        val maskPx = IntArray(w * h)
        mask.getPixels(maskPx, 0, w, 0, 0, w, h)
        mask.recycle()
        return FloatArray(w * h) { ((maskPx[it] ushr 24) and 0xFF) / 255f }
    }

    /** Separable Gaussian blur of a single float channel, with clamped (edge-replicated) borders. */
    private fun gaussianBlur(src: FloatArray, w: Int, h: Int, radius: Float): FloatArray {
        val sigma = radius.coerceAtLeast(0.1f)
        val rad = ceil(sigma * 3f).toInt().coerceAtLeast(1)
        val kernel = FloatArray(2 * rad + 1)
        var sum = 0f
        for (i in -rad..rad) {
            val v = exp(-(i * i) / (2f * sigma * sigma))
            kernel[i + rad] = v
            sum += v
        }
        for (i in kernel.indices) kernel[i] /= sum

        val tmp = FloatArray(w * h)
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                var acc = 0f
                for (k in -rad..rad) {
                    val xx = (x + k).coerceIn(0, w - 1)
                    acc += src[row + xx] * kernel[k + rad]
                }
                tmp[row + x] = acc
            }
        }
        val out = FloatArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                var acc = 0f
                for (k in -rad..rad) {
                    val yy = (y + k).coerceIn(0, h - 1)
                    acc += tmp[yy * w + x] * kernel[k + rad]
                }
                out[y * w + x] = acc
            }
        }
        return out
    }

    private fun warpQuadToSquare(source: Bitmap, quad: FloatArray, outSize: Int): Bitmap {
        val sizeF = outSize.toFloat()
        val dst = floatArrayOf(
            0f, 0f,
            0f, sizeF,
            sizeF, sizeF,
            sizeF, 0f,
        )
        // BitmapShader with MIRROR mirrors out-of-bounds reads, mimicking SAM's
        // `np.pad(..., 'reflect')` preprocessing. Without this, the quad clips to
        // transparent black at image edges and the model output explodes
        // (mean shifts to +3, range to [-30, 30] instead of [-1, 1]).
        //
        // Shader.setLocalMatrix takes the bitmap-to-canvas direction (Skia inverts
        // internally to compute sample positions), so we pass `forward` directly —
        // same matrix shape as Canvas.drawBitmap(bitmap, matrix, paint) used to use.
        val forward = Matrix()
        forward.setPolyToPoly(quad, 0, dst, 0, 4)

        val shader = BitmapShader(source, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR)
        shader.setLocalMatrix(forward)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            this.shader = shader
        }

        val out = Bitmap.createBitmap(outSize, outSize, Bitmap.Config.ARGB_8888)
        Canvas(out).drawRect(0f, 0f, sizeF, sizeF, paint)
        return out
    }

    /**
     * Thin-plate-spline scattered-data interpolant over 2D control points, used by
     * [matchFeatureGeometry] to build a smooth displacement field from sparse landmark matches.
     * Two independent splines (X and Y) share the same control points, so they are solved together.
     */
    private class TpsWarp private constructor(
        private val cx: FloatArray,
        private val cy: FloatArray,
        private val wX: DoubleArray, // weights + [a0,a1,a2] affine tail for the X displacement
        private val wY: DoubleArray,
    ) {
        private val n = cx.size

        fun evalX(x: Float, y: Float): Float = eval(wX, x, y)
        fun evalY(x: Float, y: Float): Float = eval(wY, x, y)

        private fun eval(c: DoubleArray, x: Float, y: Float): Float {
            var v = c[n] + c[n + 1] * x + c[n + 2] * y
            for (i in 0 until n) {
                val dx = (x - cx[i]).toDouble()
                val dy = (y - cy[i]).toDouble()
                v += c[i] * u(dx * dx + dy * dy)
            }
            return v.toFloat()
        }

        companion object {
            // U(r) = r^2 * ln(r) = 0.5 * r^2 * ln(r^2); 0 at r=0.
            private fun u(r2: Double): Double = if (r2 < 1e-9) 0.0 else 0.5 * r2 * ln(r2)

            /** Fits the splines; returns null if the system is singular/degenerate. */
            fun fit(cx: FloatArray, cy: FloatArray, vx: FloatArray, vy: FloatArray): TpsWarp? {
                val n = cx.size
                if (n < 3) return null
                val m = n + 3
                val a = Array(m) { DoubleArray(m) }
                val b = Array(m) { DoubleArray(2) }
                for (i in 0 until n) {
                    for (j in 0 until n) {
                        val dx = (cx[i] - cx[j]).toDouble()
                        val dy = (cy[i] - cy[j]).toDouble()
                        a[i][j] = u(dx * dx + dy * dy)
                    }
                    a[i][n] = 1.0; a[i][n + 1] = cx[i].toDouble(); a[i][n + 2] = cy[i].toDouble()
                    a[n][i] = 1.0; a[n + 1][i] = cx[i].toDouble(); a[n + 2][i] = cy[i].toDouble()
                    b[i][0] = vx[i].toDouble(); b[i][1] = vy[i].toDouble()
                }
                if (!solveInPlace(a, b)) return null
                val wX = DoubleArray(m) { b[it][0] }
                val wY = DoubleArray(m) { b[it][1] }
                return TpsWarp(cx, cy, wX, wY)
            }

            /** Gauss-Jordan with partial pivoting; solves a·x = b for all RHS columns in place. */
            private fun solveInPlace(a: Array<DoubleArray>, b: Array<DoubleArray>): Boolean {
                val m = a.size
                val cols = b[0].size
                for (col in 0 until m) {
                    var pivot = col
                    var best = kotlin.math.abs(a[col][col])
                    for (r in col + 1 until m) {
                        val v = kotlin.math.abs(a[r][col])
                        if (v > best) { best = v; pivot = r }
                    }
                    if (best < 1e-12) return false
                    if (pivot != col) { val t = a[pivot]; a[pivot] = a[col]; a[col] = t; val tb = b[pivot]; b[pivot] = b[col]; b[col] = tb }
                    val diag = a[col][col]
                    for (r in 0 until m) {
                        if (r == col) continue
                        val f = a[r][col] / diag
                        if (f == 0.0) continue
                        for (k in col until m) a[r][k] -= f * a[col][k]
                        for (k in 0 until cols) b[r][k] -= f * b[col][k]
                    }
                }
                for (col in 0 until m) {
                    val diag = a[col][col]
                    for (k in 0 until cols) b[col][k] /= diag
                }
                return true
            }
        }
    }

    /** Releases the underlying MediaPipe graph. Safe to call from onDestroy. */
    fun close() {
        synchronized(this) {
            landmarker?.close()
            landmarker = null
        }
    }
}
