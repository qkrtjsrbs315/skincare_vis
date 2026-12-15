package com.example.prototypemodel.skin

import android.graphics.PointF
import kotlin.math.hypot

/**
 * Builds the skin / cheek / T-zone region masks the procedural features need, from MediaPipe
 * FaceMesh landmarks (478-pt, pixel coords from [com.example.prototypemodel.aging.FaceAligner.detectLandmarksPx]).
 *
 * The Python reference (`reference_python/skin_features/_common.py`) builds these from dlib-68
 * landmarks; here we use the equivalent MediaPipe contours (face oval, eye/lip/brow rings) and
 * geometric ellipses for cheeks/T-zone. Visually equivalent — exact pixels differ (expected per
 * the handover). All masks are float [0,1], length w*h, row-major.
 */
class LandmarkMasks private constructor(
    private val lm: List<PointF>,
    private val w: Int,
    private val h: Int,
    private val planar: Planar,
) {

    private fun poly(indices: IntArray): FloatArray {
        val out = FloatArray(indices.size * 2)
        for (i in indices.indices) {
            val p = lm.getOrNull(indices[i]) ?: PointF(0f, 0f)
            out[i * 2] = p.x
            out[i * 2 + 1] = p.y
        }
        return out
    }

    private fun pt(i: Int): PointF = lm.getOrNull(i) ?: PointF(0f, 0f)

    private val faceWidth: Float get() = hypot(pt(LEFT_X).x - pt(RIGHT_X).x, pt(LEFT_X).y - pt(RIGHT_X).y)
    private val faceHeight: Float get() = hypot(pt(TOP_Y).x - pt(CHIN).x, pt(TOP_Y).y - pt(CHIN).y)

    /** Geometric face mask (oval minus eyes/lips/brows), optionally refined by Lab-L to drop hair/shadow. */
    fun skinMask(refineByColor: Boolean = true): FloatArray {
        val face = fillPolygonMask(w, h, listOf(poly(FACE_OVAL)), blurSigma = 6f)
        val exclude = fillPolygonMask(
            w, h,
            listOf(poly(LEFT_EYE), poly(RIGHT_EYE), poly(LIPS_OUTER), poly(LEFT_BROW), poly(RIGHT_BROW)),
            blurSigma = 4f,
        )
        val geo = FloatArray(w * h) { (face[it] - exclude[it]).coerceIn(0f, 1f) }
        if (!refineByColor) return geo
        return refineByLab(geo)
    }

    /** Lab-L median/std soft-threshold gate — mirrors `_common.skin_mask` colour refinement. */
    private fun refineByLab(geo: FloatArray): FloatArray {
        val n = w * h
        val L = FloatArray(n); val A = FloatArray(n); val B = FloatArray(n)
        ColorConv.rgbToLab(planar.r, planar.g, planar.b, L, A, B, n)

        val sure = ArrayList<Float>()
        for (i in 0 until n) if (geo[i] > 0.85f) sure.add(L[i])
        if (sure.size < 100) return geo
        sure.sort()
        val med = sure[sure.size / 2]
        var sq = 0.0
        for (v in sure) { val d = v - med; sq += d * d }
        val std = (Math.sqrt(sq / sure.size).toFloat()) + 1e-6f
        val low = med - 2.0f * std
        val high = med + 3.5f * std
        val softW = maxOf(std * 0.6f, 4.0f)
        val color = FloatArray(n) {
            val sl = ((L[it] - low) / softW).coerceIn(0f, 1f)
            val sh = ((high - L[it]) / softW).coerceIn(0f, 1f)
            sl * sh
        }
        val colorBlur = gaussianBlur(color, w, h, 1.5f)
        return FloatArray(n) { (geo[it] * colorBlur[it]).coerceIn(0f, 1f) }
    }

    /** Two soft ellipses over the cheeks. */
    fun cheekMask(): FloatArray {
        val rx = faceWidth * 0.14f
        val ry = faceHeight * 0.16f
        val l = centroid(LEFT_CHEEK)
        val r = centroid(RIGHT_CHEEK)
        return fillEllipseMask(
            w, h,
            listOf(floatArrayOf(l.x, l.y, rx, ry), floatArrayOf(r.x, r.y, rx, ry)),
            blurSigma = 10f,
        )
    }

    /** Forehead + nose bridge + chin band (the oily T-zone). */
    fun tzoneMask(): FloatArray {
        val forehead = centroid(FOREHEAD)
        val foreheadCy = forehead.y - faceHeight * 0.04f
        val noseTop = pt(NOSE_TOP)
        val noseBot = pt(NOSE_BOTTOM)
        val noseCx = (noseTop.x + noseBot.x) * 0.5f
        val noseCy = (noseTop.y + noseBot.y) * 0.5f
        val chin = pt(CHIN)

        val ellipses = listOf(
            floatArrayOf(forehead.x, foreheadCy, faceWidth * 0.30f, faceHeight * 0.13f),       // forehead
            floatArrayOf(noseCx, noseCy, faceWidth * 0.07f, hypot(noseBot.x - noseTop.x, noseBot.y - noseTop.y) * 0.6f), // nose
            floatArrayOf(chin.x, chin.y - faceHeight * 0.03f, faceWidth * 0.10f, faceHeight * 0.06f), // chin
        )
        return fillEllipseMask(w, h, ellipses, blurSigma = 8f)
    }

    /** Small blurred spots at the cheeks and nose tip — the redness hotspots for sensitivity. */
    fun hotspotMask(): FloatArray {
        val rad = faceWidth * 0.065f
        val l = centroid(LEFT_CHEEK)
        val r = centroid(RIGHT_CHEEK)
        val nose = pt(NOSE_TIP)
        return fillEllipseMask(
            w, h,
            listOf(
                floatArrayOf(l.x, l.y, rad, rad),
                floatArrayOf(r.x, r.y, rad, rad),
                floatArrayOf(nose.x, nose.y, rad, rad),
            ),
            blurSigma = faceWidth * 0.028f,
        )
    }

    /** Lower-face / jaw region (where acne clusters), as one soft ellipse below the mouth. */
    fun jawMask(): FloatArray {
        val mouth = pt(MOUTH_BOTTOM)
        val chin = pt(CHIN)
        val cx = (mouth.x + chin.x) * 0.5f
        val cy = (mouth.y + chin.y) * 0.5f
        return fillEllipseMask(
            w, h,
            listOf(floatArrayOf(cx, cy + faceHeight * 0.02f, faceWidth * 0.34f, faceHeight * 0.18f)),
            blurSigma = 8f,
        )
    }

    private fun centroid(indices: IntArray): PointF {
        var sx = 0f; var sy = 0f
        for (i in indices) { val p = pt(i); sx += p.x; sy += p.y }
        return PointF(sx / indices.size, sy / indices.size)
    }

    companion object {
        // Reference extents
        private const val LEFT_X = 234
        private const val RIGHT_X = 454
        private const val TOP_Y = 10
        private const val CHIN = 152
        private const val NOSE_TOP = 168
        private const val NOSE_BOTTOM = 2
        private const val NOSE_TIP = 1
        private const val MOUTH_BOTTOM = 17

        // MediaPipe FaceMesh contour rings.
        private val FACE_OVAL = intArrayOf(
            10, 338, 297, 332, 284, 251, 389, 356, 454, 323, 361, 288,
            397, 365, 379, 378, 400, 377, 152, 148, 176, 149, 150, 136,
            172, 58, 132, 93, 234, 127, 162, 21, 54, 103, 67, 109,
        )
        private val LEFT_EYE = intArrayOf(33, 246, 161, 160, 159, 158, 157, 173, 133, 155, 154, 153, 145, 144, 163, 7)
        private val RIGHT_EYE = intArrayOf(362, 398, 384, 385, 386, 387, 388, 466, 263, 249, 390, 373, 374, 380, 381, 382)
        private val LIPS_OUTER = intArrayOf(61, 185, 40, 39, 37, 0, 267, 269, 270, 409, 291, 375, 321, 405, 314, 17, 84, 181, 91, 146)
        private val LEFT_BROW = intArrayOf(70, 63, 105, 66, 107, 55, 65, 52, 53, 46)
        private val RIGHT_BROW = intArrayOf(336, 296, 334, 293, 300, 285, 295, 282, 283, 276)

        // Cheek / forehead landmark clusters (averaged into a centroid).
        private val LEFT_CHEEK = intArrayOf(50, 101, 118, 205, 36, 116)
        private val RIGHT_CHEEK = intArrayOf(280, 330, 347, 425, 266, 345)
        private val FOREHEAD = intArrayOf(10, 151, 9, 107, 336, 67, 297)

        fun build(landmarks: List<PointF>, w: Int, h: Int, planar: Planar): LandmarkMasks =
            LandmarkMasks(landmarks, w, h, planar)
    }
}
