package com.example.prototypemodel.skin.feature

import android.content.Context
import android.graphics.Bitmap
import com.example.prototypemodel.skin.ColorConv
import com.example.prototypemodel.skin.Planar
import com.example.prototypemodel.skin.gaussianBlur
import java.util.Random

/**
 * Sensitivity: redness/flush over an organic cheek mask — HSV hue/sat shift + Lab a↑.
 * Port of `reference_python/skin_features/sensitivity.py` (SEED = 11, GLOBAL_STRENGTH = 0.55).
 */
object SensitivityFeature : SkinFeature {

    private const val SEED = 11L
    private const val STRENGTH = 0.55f

    override fun apply(context: Context, input: Bitmap): Bitmap {
        val ctx = prepare(context, input) ?: return input
        val p = ctx.planar
        val n = ctx.n; val w = ctx.w; val h = ctx.h

        val mCheek = ctx.masks.cheekMask()
        val mSkin = ctx.masks.skinMask(refineByColor = true)
        val mHot = ctx.masks.hotspotMask()

        val base = FloatArray(n) { (0.85f * mCheek[it] + 0.15f * mSkin[it]).coerceIn(0f, 1f) }
        val organic = organicMask(base, w, h)
        var m = FloatArray(n) {
            val v = (organic[it] + 0.55f * mHot[it]).coerceIn(0f, 1f)
            if (mSkin[it] > 0.2f) v else 0f
        }
        m = gaussianBlur(m, w, h, 3f)

        val r = p.r.copyOf(); val g = p.g.copyOf(); val b = p.b.copyOf()

        // HSV: hue -4°, saturation + and value + (flush).
        val H = FloatArray(n); val S = FloatArray(n); val V = FloatArray(n)
        ColorConv.rgbToHsv(r, g, b, H, S, V, n)
        for (i in 0 until n) {
            val mi = m[i]
            var hh = (H[i] - 4.0f * STRENGTH * mi) % 180f
            if (hh < 0f) hh += 180f
            H[i] = hh
            S[i] = (S[i] * (1f + 0.55f * STRENGTH * mi)).coerceIn(0f, 255f)
            V[i] = (V[i] + 3.0f * STRENGTH * mi).coerceIn(0f, 255f)
        }
        ColorConv.hsvToRgb(H, S, V, r, g, b, n)

        // Lab: nudge a (toward red).
        val L = FloatArray(n); val A = FloatArray(n); val B = FloatArray(n)
        ColorConv.rgbToLab(r, g, b, L, A, B, n)
        for (i in 0 until n) A[i] = (A[i] + 7f * STRENGTH * m[i]).coerceIn(0f, 255f)
        ColorConv.labToRgb(L, A, B, r, g, b, n)

        return Planar(r, g, b, w, h).toBitmap()
    }

    /** Multi-octave value noise modulating [base], mirroring `_organic_mask` (4 octaves). */
    private fun organicMask(base: FloatArray, w: Int, h: Int): FloatArray {
        val rng = Random(SEED)
        val noise = FloatArray(w * h)
        var ws = 0f
        for (o in 0 until 4) {
            val scale = 1 shl o
            val sh = maxOf(2, h / (scale * 4))
            val sw = maxOf(2, w / (scale * 4))
            val small = FloatArray(sh * sw) { 0.4f + rng.nextFloat() * 0.6f }
            var up = bilinearResize(small, sw, sh, w, h)
            up = gaussianBlur(up, w, h, 2f * scale)
            val weight = Math.pow(0.5, o.toDouble()).toFloat()
            for (i in noise.indices) noise[i] += up[i] * weight
            ws += weight
        }
        return FloatArray(w * h) { base[it] * (noise[it] / ws).coerceIn(0f, 1f) }
    }

    private fun bilinearResize(src: FloatArray, sw: Int, sh: Int, dw: Int, dh: Int): FloatArray {
        val out = FloatArray(dw * dh)
        val sx = (sw - 1f) / (dw - 1f).coerceAtLeast(1f)
        val sy = (sh - 1f) / (dh - 1f).coerceAtLeast(1f)
        for (y in 0 until dh) {
            val fy = y * sy
            val y0 = fy.toInt().coerceIn(0, sh - 1)
            val y1 = (y0 + 1).coerceAtMost(sh - 1)
            val wy = fy - y0
            for (x in 0 until dw) {
                val fx = x * sx
                val x0 = fx.toInt().coerceIn(0, sw - 1)
                val x1 = (x0 + 1).coerceAtMost(sw - 1)
                val wx = fx - x0
                val top = src[y0 * sw + x0] * (1f - wx) + src[y0 * sw + x1] * wx
                val bot = src[y1 * sw + x0] * (1f - wx) + src[y1 * sw + x1] * wx
                out[y * dw + x] = top * (1f - wy) + bot * wy
            }
        }
        return out
    }
}
