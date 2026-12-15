package com.example.prototypemodel.skin.feature

import android.content.Context
import android.graphics.Bitmap
import com.example.prototypemodel.skin.ColorConv
import com.example.prototypemodel.skin.Planar

/**
 * Melanin: pigment boost over the skin region — Lab L↓, a↑, b↑.
 * Port of `reference_python/skin_features/melanin.py` (STRENGTH = 0.55).
 */
object MelaninFeature : SkinFeature {

    private const val STRENGTH = 0.55f

    override fun apply(context: Context, input: Bitmap): Bitmap {
        val ctx = prepare(context, input) ?: return input
        val p = ctx.planar
        val n = ctx.n
        val mask = ctx.masks.skinMask(refineByColor = true)

        val L = FloatArray(n); val A = FloatArray(n); val B = FloatArray(n)
        ColorConv.rgbToLab(p.r, p.g, p.b, L, A, B, n)

        val lDec = 35f * STRENGTH
        val aInc = 6f * STRENGTH
        val bInc = 14f * STRENGTH
        for (i in 0 until n) {
            val m = mask[i]
            L[i] = (L[i] - lDec * m).coerceIn(0f, 255f)
            A[i] = (A[i] + aInc * m).coerceIn(0f, 255f)
            B[i] = (B[i] + bInc * m).coerceIn(0f, 255f)
        }
        val or = FloatArray(n); val og = FloatArray(n); val ob = FloatArray(n)
        ColorConv.labToRgb(L, A, B, or, og, ob, n)

        // Blend back only inside the mask (matches python `img*(1-mask) + out*mask`).
        val fr = FloatArray(n); val fg = FloatArray(n); val fb = FloatArray(n)
        for (i in 0 until n) {
            val m = mask[i]
            fr[i] = p.r[i] * (1f - m) + or[i] * m
            fg[i] = p.g[i] * (1f - m) + og[i] * m
            fb[i] = p.b[i] * (1f - m) + ob[i] * m
        }
        return Planar(fr, fg, fb, p.w, p.h).toBitmap()
    }
}
