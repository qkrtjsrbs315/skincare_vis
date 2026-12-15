package com.example.prototypemodel.skin.feature

import android.content.Context
import android.graphics.Bitmap
import com.example.prototypemodel.skin.ColorConv
import com.example.prototypemodel.skin.Planar
import com.example.prototypemodel.skin.gaussianBlur
import java.util.Random
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pore & Acne: procedural pores + 4 lesion types (papule / PIH / pustule / spot), distributed by a
 * skin-region probability map with Poisson-disk-ish spacing and 30% clustering.
 * Port of `reference_python/skin_features/pore_acne.py` (SEED = 42).
 *
 * Java's [Random] differs from numpy's Mersenne-Twister, so exact pixels differ from the reference,
 * but the seeded distribution is visually equivalent (expected per the handover).
 */
object PoreAcneFeature : SkinFeature {

    private const val SEED = 42L
    private const val NUM_ACNE = 46
    private const val MIN_DIST_PX = 11
    private const val PORE_STRENGTH = 0.62f
    private const val CLUSTER_PROB = 0.40f

    override fun apply(context: Context, input: Bitmap): Bitmap {
        val ctx = prepare(context, input) ?: return input
        val p = ctx.planar
        val n = ctx.n; val w = ctx.w; val h = ctx.h

        val skin = ctx.masks.skinMask(refineByColor = true)
        val tzoneRaw = ctx.masks.tzoneMask()
        val cheekRaw = ctx.masks.cheekMask()
        val jaw = ctx.masks.jawMask()
        val tzone = FloatArray(n) { if (skin[it] > 0.3f) tzoneRaw[it] else 0f }
        val cheek = FloatArray(n) { if (skin[it] > 0.3f) cheekRaw[it] else 0f }

        val r = p.r.copyOf(); val g = p.g.copyOf(); val b = p.b.copyOf()

        // 1) pore noise (dark-only speckle, denser in the T-zone).
        addPoreNoise(r, g, b, skin, tzone, w, h, PORE_STRENGTH)

        // 2) probability map + sampled lesion positions.
        val prob = FloatArray(n) {
            val v = skin[it] * (0.10f + 0.85f * cheek[it] + 0.55f * jaw[it] + 0.10f * tzone[it])
            if (skin[it] > 0.5f) v else 0f
        }
        val rng = Random(SEED)
        val positions = samplePositions(prob, w, h, NUM_ACNE, MIN_DIST_PX, rng)

        // 3) composite lesions in Lab.
        val L = FloatArray(n); val A = FloatArray(n); val B = FloatArray(n)
        ColorConv.rgbToLab(r, g, b, L, A, B, n)
        // Brown-leaning: a good share of brown pigmentation (PIH) plus brownish-red inflamed lesions.
        val pool = buildList {
            repeat(34) { add("papule") }; repeat(42) { add("PIH") }
            repeat(8) { add("pustule") }; repeat(16) { add("spot") }
        }
        for ((x, y) in positions) {
            val kind = pool[rng.nextInt(pool.size)]
            addLesion(L, A, B, skin, w, h, x, y, kind, rng)
        }
        ColorConv.labToRgb(L, A, B, r, g, b, n)

        return Planar(r, g, b, w, h).toBitmap()
    }

    private fun addPoreNoise(
        r: FloatArray, g: FloatArray, b: FloatArray,
        skin: FloatArray, tzone: FloatArray, w: Int, h: Int, strength: Float,
    ) {
        val rng = Random(SEED + 17)
        // Two octaves: fine pinpoint pores + a coarser mottling, both darkening only.
        var fine = FloatArray(w * h) { rng.nextFloat() * 2f - 1f }
        fine = gaussianBlur(fine, w, h, 0.7f)
        var coarse = FloatArray(w * h) { rng.nextFloat() * 2f - 1f }
        coarse = gaussianBlur(coarse, w, h, 1.7f)
        for (i in 0 until w * h) {
            val nf = if (fine[i] < 0f) fine[i] else 0f
            val nc = if (coarse[i] < 0f) coarse[i] else 0f
            val dens = skin[i] * (0.55f + 0.7f * tzone[i])
            val delta = (nf * 20f + nc * 11f) * dens * strength
            r[i] = (r[i] + delta).coerceIn(0f, 255f)
            g[i] = (g[i] + delta).coerceIn(0f, 255f)
            b[i] = (b[i] + delta).coerceIn(0f, 255f)
        }
    }

    private fun samplePositions(
        prob: FloatArray, w: Int, h: Int, target: Int, minDist: Int, rng: Random,
    ): List<IntArray> {
        val nPx = w * h
        val cdf = DoubleArray(nPx)
        var acc = 0.0
        for (i in 0 until nPx) { acc += prob[i]; cdf[i] = acc }
        val total = acc
        if (total < 1e-6) return emptyList()

        fun weightedPick(): Int {
            val u = rng.nextDouble() * total
            var lo = 0; var hi = nPx - 1
            while (lo < hi) { val mid = (lo + hi) ushr 1; if (cdf[mid] < u) lo = mid + 1 else hi = mid }
            return lo
        }

        val chosen = ArrayList<IntArray>()
        val md2 = minDist * minDist
        val maxTries = (target * 60).coerceAtMost(nPx)
        var tries = 0
        while (chosen.size < target && tries < maxTries) {
            tries++
            var x: Int; var y: Int
            if (chosen.isNotEmpty() && rng.nextFloat() < CLUSTER_PROB) {
                val anchor = chosen[rng.nextInt(chosen.size)]
                val clusterR = 8 + rng.nextInt(10)            // [8,18)
                val theta = rng.nextDouble() * 2.0 * Math.PI
                val rr = minDist + rng.nextDouble() * (clusterR - minDist)
                x = Math.round(anchor[0] + rr * cos(theta)).toInt()
                y = Math.round(anchor[1] + rr * sin(theta)).toInt()
                if (x < 0 || x >= w || y < 0 || y >= h) continue
                if (prob[y * w + x] < 0.05f) continue
            } else {
                val idx = weightedPick()
                y = idx / w; x = idx % w
            }
            var ok = true
            for (c in chosen) {
                val dx = c[0] - x; val dy = c[1] - y
                if (dx * dx + dy * dy < md2) { ok = false; break }
            }
            if (ok) chosen.add(intArrayOf(x, y))
        }
        return chosen
    }

    private fun ri(rng: Random, lo: Int, hi: Int): Int = lo + rng.nextInt(hi - lo)          // [lo,hi)
    private fun ru(rng: Random, lo: Float, hi: Float): Float = lo + rng.nextFloat() * (hi - lo)

    private fun addLesion(
        L: FloatArray, A: FloatArray, B: FloatArray, skin: FloatArray,
        w: Int, h: Int, x: Int, y: Int, kind: String, rng: Random,
    ) {
        // Skin-tone-aware lesion: rather than stamping a fixed saturated red, DARKEN the local skin
        // (multiplicative on its own L) and nudge it red/brown by a modest amount. The blemish then
        // stays in the same tonal family as the person's actual skin (any RGB), so it reads as
        // natural acne instead of a coloured decal floating on top.
        val coreR: Int; val haloR: Int
        val coreDark: Float   // fraction of the LOCAL L removed at the core
        val redAmt: Float     // a (red) added at the core
        val brownAmt: Float   // b (yellow/brown) added at the core
        var head = false
        when (kind) {
            "papule" -> {
                coreR = ri(rng, 2, 5); haloR = ri(rng, 8, 13)
                coreDark = ru(rng, 0.16f, 0.24f); redAmt = ru(rng, 10f, 15f); brownAmt = ru(rng, 7f, 11f)
            }
            "pustule" -> {
                coreR = ri(rng, 2, 4); haloR = ri(rng, 8, 13)
                coreDark = ru(rng, 0.12f, 0.18f); redAmt = ru(rng, 10f, 15f); brownAmt = ru(rng, 6f, 10f)
                head = true
            }
            // Post-inflammatory pigmentation: brown-dominant, less red.
            "PIH" -> {
                coreR = ri(rng, 2, 4); haloR = ri(rng, 6, 11)
                coreDark = ru(rng, 0.12f, 0.18f); redAmt = ru(rng, 4f, 7f); brownAmt = ru(rng, 12f, 18f)
            }
            "spot" -> {
                coreR = ri(rng, 1, 3); haloR = ri(rng, 5, 9)
                coreDark = ru(rng, 0.07f, 0.12f); redAmt = ru(rng, 6f, 10f); brownAmt = ru(rng, 5f, 9f)
            }
            else -> return
        }

        val R = haloR + 2
        val y0 = maxOf(0, y - R); val y1 = minOf(h, y + R)
        val x0 = maxOf(0, x - R); val x1 = minOf(w, x + R)
        if (y1 - y0 < 3 || x1 - x0 < 3) return

        val haloSig = haloR * 0.55f
        val coreSig = coreR * 0.55f
        for (yy in y0 until y1) {
            for (xx in x0 until x1) {
                val dx = (xx - x).toFloat(); val dy = (yy - y).toFloat()
                val d2 = dx * dx + dy * dy
                val idx = yy * w + xx
                val sk = skin[idx]
                if (sk <= 0f) continue
                val gHalo = exp(-d2 / (2f * haloSig * haloSig))
                val gCore = exp(-d2 / (2f * coreSig * coreSig))
                // Wide soft halo + concentrated core, gated by the skin mask.
                val inten = ((gCore + 0.45f * gHalo) * sk).coerceIn(0f, 1f)
                if (inten <= 0.003f) continue
                // Multiplicative darken keeps the spot tied to the local skin tone (dark or light).
                L[idx] = (L[idx] - L[idx] * coreDark * inten).coerceIn(0f, 255f)
                A[idx] = (A[idx] + redAmt * inten).coerceIn(0f, 255f)
                B[idx] = (B[idx] + brownAmt * inten).coerceIn(0f, 255f)
                if (head) {
                    // Subtle bright sebum head (lighten + warm), no neon-white stamp.
                    val ha = (gCore * sk * 0.55f).coerceIn(0f, 1f)
                    L[idx] = L[idx] * (1f - ha) + minOf(L[idx] + 22f, 255f) * ha
                    B[idx] = B[idx] * (1f - ha) + minOf(B[idx] + 10f, 255f) * ha
                }
            }
        }
    }
}
