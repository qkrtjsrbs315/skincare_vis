package com.example.prototypemodel.skin.feature

import android.content.Context
import android.graphics.Bitmap
import com.example.prototypemodel.skin.ColorConv
import com.example.prototypemodel.skin.Planar
import com.example.prototypemodel.skin.gaussianBlur
import com.example.prototypemodel.skin.luminance

/**
 * Sebum: T-zone shine — smoothing + luminance-aware boost + specular highlights + slight desaturation.
 * Port of `reference_python/skin_features/sebum.py` (bilateral approximated by a Gaussian smooth).
 */
object SebumFeature : SkinFeature {

    private const val SMOOTH_STRENGTH = 0.55f
    private const val SPECULAR_STRENGTH = 0.60f

    override fun apply(context: Context, input: Bitmap): Bitmap {
        val ctx = prepare(context, input) ?: return input
        val p = ctx.planar
        val n = ctx.n; val w = ctx.w; val h = ctx.h
        val mT = ctx.masks.tzoneMask()
        val mSkin = ctx.masks.skinMask(refineByColor = true)

        val r = p.r.copyOf(); val g = p.g.copyOf(); val b = p.b.copyOf()

        // 1) smoothing (Gaussian stand-in for bilateral), blended into the T-zone.
        val br = gaussianBlur(r, w, h, 3f)
        val bg = gaussianBlur(g, w, h, 3f)
        val bb = gaussianBlur(b, w, h, 3f)
        for (i in 0 until n) {
            val ms = mT[i] * SMOOTH_STRENGTH
            r[i] = r[i] * (1f - ms) + br[i] * ms
            g[i] = g[i] * (1f - ms) + bg[i] * ms
            b[i] = b[i] * (1f - ms) + bb[i] * ms
        }

        // 2) luminance-aware boost.
        val a = 0.55f * SPECULAR_STRENGTH
        for (i in 0 until n) {
            val lumNorm = luminance(r[i], g[i], b[i]) / 255f
            val boost = 1f + a * lumNorm * lumNorm * mT[i]
            r[i] = (r[i] * boost).coerceIn(0f, 255f)
            g[i] = (g[i] * boost).coerceIn(0f, 255f)
            b[i] = (b[i] * boost).coerceIn(0f, 255f)
        }

        // 3) specular dots: brightest ~10% of the T-zone.
        val lumT = FloatArray(n) { luminance(r[it], g[it], b[it]) * mT[it] }
        var maxLumT = 0f
        for (v in lumT) if (v > maxLumT) maxLumT = v
        if (maxLumT > 0f) {
            val pool = ArrayList<Float>()
            val gate = maxLumT * 0.4f
            for (v in lumT) if (v > gate) pool.add(v)
            if (pool.isNotEmpty()) {
                pool.sort()
                val thr = pool[(0.90f * (pool.size - 1)).toInt()]
                var spec = FloatArray(n) { if (lumT[it] > thr) 1f else 0f }
                spec = gaussianBlur(spec, w, h, 1.4f)
                var maxSpec = 0f
                for (i in 0 until n) { spec[i] *= mT[i] * mSkin[i]; if (spec[i] > maxSpec) maxSpec = spec[i] }
                if (maxSpec < 1e-6f) maxSpec = 1e-6f
                val wr = 255f; val wg = 250f; val wb = 240f
                for (i in 0 until n) {
                    val sa = spec[i] / maxSpec * 0.85f * SPECULAR_STRENGTH
                    r[i] = (r[i] + sa * (wr - r[i])).coerceIn(0f, 255f)
                    g[i] = (g[i] + sa * (wg - g[i])).coerceIn(0f, 255f)
                    b[i] = (b[i] + sa * (wb - b[i])).coerceIn(0f, 255f)
                }
            }
        }

        // 4) slight desaturation in the T-zone.
        val H = FloatArray(n); val S = FloatArray(n); val V = FloatArray(n)
        ColorConv.rgbToHsv(r, g, b, H, S, V, n)
        for (i in 0 until n) S[i] = (S[i] * (1f - 0.10f * mT[i] * SPECULAR_STRENGTH)).coerceIn(0f, 255f)
        ColorConv.hsvToRgb(H, S, V, r, g, b, n)

        return Planar(r, g, b, w, h).toBitmap()
    }
}
