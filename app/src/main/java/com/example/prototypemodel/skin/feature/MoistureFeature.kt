package com.example.prototypemodel.skin.feature

import android.content.Context
import android.graphics.Bitmap
import com.example.prototypemodel.skin.ColorConv
import com.example.prototypemodel.skin.Planar
import com.example.prototypemodel.skin.gaussianBlur
import com.example.prototypemodel.skin.luminance

/**
 * Moisture & Elasticity: a hydrated, dewy, plumped-skin look (the desirable "수분감" result).
 *
 * The handover modelled `moisture_elasticity` as plain SAM aging (+15), which reads as a slightly
 * older face rather than a moisture change. Here it is procedural instead, so the effect is clearly
 * visible and distinct from Wrinkle:
 *   1. soft smoothing over the skin (removes dry/flaky micro-texture),
 *   2. a gentle brightening + warmth lift (plump, healthy glow),
 *   3. broad soft sheen highlights on the high-light areas (dewy finish).
 */
object MoistureFeature : SkinFeature {

    // 완화 슬롯 전용 강도(노화 경로엔 영향 없음). 완화 효과를 조금 강화: 매끈함/윤기 소폭 상향.
    private const val SMOOTH = 0.55f
    private const val GLOW = 0.65f

    override fun apply(context: Context, input: Bitmap): Bitmap {
        val ctx = prepare(context, input) ?: return input
        val p = ctx.planar
        val n = ctx.n; val w = ctx.w; val h = ctx.h
        val skin = ctx.masks.skinMask(refineByColor = true)

        val r = p.r.copyOf(); val g = p.g.copyOf(); val b = p.b.copyOf()

        // 1) smoothing — blend a blurred copy into the skin to plump dry texture.
        val br = gaussianBlur(r, w, h, 3.2f)
        val bg = gaussianBlur(g, w, h, 3.2f)
        val bb = gaussianBlur(b, w, h, 3.2f)
        for (i in 0 until n) {
            val m = skin[i] * SMOOTH
            r[i] = r[i] * (1f - m) + br[i] * m
            g[i] = g[i] * (1f - m) + bg[i] * m
            b[i] = b[i] * (1f - m) + bb[i] * m
        }

        // 2) brighten + slight warmth/saturation for a healthy, hydrated tone.
        val H = FloatArray(n); val S = FloatArray(n); val V = FloatArray(n)
        ColorConv.rgbToHsv(r, g, b, H, S, V, n)
        for (i in 0 until n) {
            val m = skin[i]
            V[i] = (V[i] + 18f * GLOW * m).coerceIn(0f, 255f)
            S[i] = (S[i] * (1f + 0.06f * GLOW * m)).coerceIn(0f, 255f)
        }
        ColorConv.hsvToRgb(H, S, V, r, g, b, n)

        // 3) dewy sheen — soft white highlights where the skin is already bright.
        val lum = FloatArray(n) { luminance(r[it], g[it], b[it]) * skin[it] }
        var maxLum = 0f
        for (v in lum) if (v > maxLum) maxLum = v
        if (maxLum > 0f) {
            var sheen = FloatArray(n) { val t = (lum[it] / maxLum); t * t }   // bias toward the brightest
            sheen = gaussianBlur(sheen, w, h, 4f)
            for (i in 0 until n) {
                val a = (sheen[i] * skin[i] * 0.26f * GLOW).coerceIn(0f, 1f)
                r[i] = (r[i] + a * (255f - r[i])).coerceIn(0f, 255f)
                g[i] = (g[i] + a * (252f - g[i])).coerceIn(0f, 255f)
                b[i] = (b[i] + a * (248f - b[i])).coerceIn(0f, 255f)
            }
        }

        return Planar(r, g, b, w, h).toBitmap()
    }
}
