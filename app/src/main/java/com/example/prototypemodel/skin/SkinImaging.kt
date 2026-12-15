package com.example.prototypemodel.skin

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.ceil
import kotlin.math.exp

/**
 * Pure-Kotlin imaging primitives for the procedural skin features (melanin / sebum / sensitivity /
 * pore&acne). Mirrors the numpy + OpenCV operations from the Python reference
 * (`reference_python/skin_features`) so the per-channel constants there apply unchanged:
 *
 *  - [ColorConv] reproduces OpenCV's 8-bit `COLOR_RGB2LAB` / `COLOR_RGB2HSV` ranges
 *    (L,a,b in 0..255 with a/b offset by 128; H in 0..180, S/V in 0..255).
 *  - [gaussianBlur] matches `cv2.GaussianBlur(..., sigma)` closely enough for masks/noise.
 *
 * Images are held channel-planar ([Planar]) as float [0,255] for fast vectorized math.
 */
class Planar(val r: FloatArray, val g: FloatArray, val b: FloatArray, val w: Int, val h: Int) {
    val n: Int get() = w * h

    fun toBitmap(): Bitmap {
        val px = IntArray(n)
        for (i in 0 until n) {
            val ri = r[i].toInt().coerceIn(0, 255)
            val gi = g[i].toInt().coerceIn(0, 255)
            val bi = b[i].toInt().coerceIn(0, 255)
            px[i] = (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(px, 0, w, 0, 0, w, h)
        return out
    }

    companion object {
        fun from(bitmap: Bitmap): Planar {
            val w = bitmap.width
            val h = bitmap.height
            val px = IntArray(w * h)
            bitmap.getPixels(px, 0, w, 0, 0, w, h)
            val r = FloatArray(w * h)
            val g = FloatArray(w * h)
            val b = FloatArray(w * h)
            for (i in px.indices) {
                val c = px[i]
                r[i] = ((c shr 16) and 0xFF).toFloat()
                g[i] = ((c shr 8) and 0xFF).toFloat()
                b[i] = (c and 0xFF).toFloat()
            }
            return Planar(r, g, b, w, h)
        }
    }
}

fun luminance(r: Float, g: Float, b: Float): Float = 0.2126f * r + 0.7152f * g + 0.0722f * b

/**
 * sRGB(0..255) <-> CIE-Lab, scaled to OpenCV's 8-bit Lab ranges so the reference constants
 * (e.g. `lab[...,0] -= 35*strength`) carry over directly: L in [0,255], a,b in [0,255] (+128 bias).
 */
object ColorConv {

    private const val XN = 0.950456
    private const val ZN = 1.088754

    private fun srgbToLinear(c: Double): Double {
        val v = c / 255.0
        return if (v <= 0.04045) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
    }

    private fun fLab(t: Double): Double =
        if (t > 0.008856) Math.cbrt(t) else 7.787 * t + 16.0 / 116.0

    /** Fills L,a,b (8-bit Lab) from r,g,b (0..255). Arrays must all be length [n]. */
    fun rgbToLab(r: FloatArray, g: FloatArray, b: FloatArray, L: FloatArray, A: FloatArray, B: FloatArray, n: Int) {
        for (i in 0 until n) {
            val rl = srgbToLinear(r[i].toDouble())
            val gl = srgbToLinear(g[i].toDouble())
            val bl = srgbToLinear(b[i].toDouble())
            val x = (0.412453 * rl + 0.357580 * gl + 0.180423 * bl) / XN
            val y = 0.212671 * rl + 0.715160 * gl + 0.072169 * bl
            val z = (0.019334 * rl + 0.119193 * gl + 0.950227 * bl) / ZN
            val fx = fLab(x); val fy = fLab(y); val fz = fLab(z)
            val Ld = 116.0 * fy - 16.0
            val ad = 500.0 * (fx - fy)
            val bd = 200.0 * (fy - fz)
            L[i] = (Ld * 255.0 / 100.0).toFloat()
            A[i] = (ad + 128.0).toFloat()
            B[i] = (bd + 128.0).toFloat()
        }
    }

    private fun linearToSrgb(c: Double): Double {
        val v = if (c <= 0.0031308) 12.92 * c else 1.055 * Math.pow(c, 1.0 / 2.4) - 0.055
        return (v * 255.0)
    }

    /** Inverse of [rgbToLab]: fills r,g,b (0..255) from 8-bit L,a,b. */
    fun labToRgb(L: FloatArray, A: FloatArray, B: FloatArray, r: FloatArray, g: FloatArray, b: FloatArray, n: Int) {
        for (i in 0 until n) {
            val Ld = L[i] * 100.0 / 255.0
            val ad = A[i] - 128.0
            val bd = B[i] - 128.0
            val fy = (Ld + 16.0) / 116.0
            val fx = fy + ad / 500.0
            val fz = fy - bd / 200.0
            fun inv(f: Double): Double { val c = f * f * f; return if (c > 0.008856) c else (f - 16.0 / 116.0) / 7.787 }
            val x = inv(fx) * XN
            val y = inv(fy)
            val z = inv(fz) * ZN
            val rl = 3.240479 * x - 1.537150 * y - 0.498535 * z
            val gl = -0.969256 * x + 1.875991 * y + 0.041556 * z
            val bl = 0.055648 * x - 0.204043 * y + 1.057311 * z
            r[i] = linearToSrgb(rl).toFloat().coerceIn(0f, 255f)
            g[i] = linearToSrgb(gl).toFloat().coerceIn(0f, 255f)
            b[i] = linearToSrgb(bl).toFloat().coerceIn(0f, 255f)
        }
    }

    /** sRGB(0..255) -> OpenCV HSV: H in [0,180], S,V in [0,255]. */
    fun rgbToHsv(r: FloatArray, g: FloatArray, b: FloatArray, H: FloatArray, S: FloatArray, V: FloatArray, n: Int) {
        for (i in 0 until n) {
            val rf = r[i]; val gf = g[i]; val bf = b[i]
            val mx = maxOf(rf, gf, bf)
            val mn = minOf(rf, gf, bf)
            val d = mx - mn
            var hh = when {
                d == 0f -> 0f
                mx == rf -> 60f * (((gf - bf) / d) % 6f)
                mx == gf -> 60f * (((bf - rf) / d) + 2f)
                else -> 60f * (((rf - gf) / d) + 4f)
            }
            if (hh < 0f) hh += 360f
            H[i] = hh / 2f                      // 0..180
            S[i] = if (mx <= 0f) 0f else d / mx * 255f
            V[i] = mx
        }
    }

    /** Inverse of [rgbToHsv]. */
    fun hsvToRgb(H: FloatArray, S: FloatArray, V: FloatArray, r: FloatArray, g: FloatArray, b: FloatArray, n: Int) {
        for (i in 0 until n) {
            val hh = H[i] * 2f                   // back to 0..360
            val s = (S[i] / 255f).coerceIn(0f, 1f)
            val v = V[i]
            val c = v * s
            val x = c * (1f - kotlin.math.abs(((hh / 60f) % 2f) - 1f))
            val m = v - c
            val (rp, gp, bp) = when {
                hh < 60f -> Triple(c, x, 0f)
                hh < 120f -> Triple(x, c, 0f)
                hh < 180f -> Triple(0f, c, x)
                hh < 240f -> Triple(0f, x, c)
                hh < 300f -> Triple(x, 0f, c)
                else -> Triple(c, 0f, x)
            }
            r[i] = (rp + m).coerceIn(0f, 255f)
            g[i] = (gp + m).coerceIn(0f, 255f)
            b[i] = (bp + m).coerceIn(0f, 255f)
        }
    }
}

/** Separable Gaussian blur of a single float channel (edge-clamped). Approximates cv2.GaussianBlur. */
fun gaussianBlur(src: FloatArray, w: Int, h: Int, sigma: Float): FloatArray {
    val s = sigma.coerceAtLeast(0.01f)
    val rad = ceil(s * 3f).toInt().coerceAtLeast(1)
    val kernel = FloatArray(2 * rad + 1)
    var sum = 0f
    for (i in -rad..rad) { val v = exp(-(i * i) / (2f * s * s)); kernel[i + rad] = v; sum += v }
    for (i in kernel.indices) kernel[i] /= sum

    val tmp = FloatArray(w * h)
    for (y in 0 until h) {
        val row = y * w
        for (x in 0 until w) {
            var acc = 0f
            for (k in -rad..rad) acc += src[row + (x + k).coerceIn(0, w - 1)] * kernel[k + rad]
            tmp[row + x] = acc
        }
    }
    val out = FloatArray(w * h)
    for (y in 0 until h) {
        for (x in 0 until w) {
            var acc = 0f
            for (k in -rad..rad) acc += tmp[(y + k).coerceIn(0, h - 1) * w + x] * kernel[k + rad]
            out[y * w + x] = acc
        }
    }
    return out
}

/** Rasterizes filled polygons (each `[x0,y0,x1,y1,...]` in pixels) into a [0,1] mask, optionally blurred. */
fun fillPolygonMask(w: Int, h: Int, polys: List<FloatArray>, blurSigma: Float): FloatArray {
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); style = Paint.Style.FILL }
    for (poly in polys) {
        if (poly.size < 6) continue
        val path = Path()
        path.moveTo(poly[0], poly[1])
        var i = 2
        while (i + 1 < poly.size) { path.lineTo(poly[i], poly[i + 1]); i += 2 }
        path.close()
        canvas.drawPath(path, paint)
    }
    val px = IntArray(w * h)
    bmp.getPixels(px, 0, w, 0, 0, w, h)
    bmp.recycle()
    val m = FloatArray(w * h) { ((px[it] ushr 24) and 0xFF) / 255f }
    return if (blurSigma > 0f) gaussianBlur(m, w, h, blurSigma) else m
}

/** Rasterizes filled ellipses (cx, cy, rx, ry in pixels) into a [0,1] mask, optionally blurred. */
fun fillEllipseMask(w: Int, h: Int, ellipses: List<FloatArray>, blurSigma: Float): FloatArray {
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); style = Paint.Style.FILL }
    for (e in ellipses) {
        canvas.drawOval(RectF(e[0] - e[2], e[1] - e[3], e[0] + e[2], e[1] + e[3]), paint)
    }
    val px = IntArray(w * h)
    bmp.getPixels(px, 0, w, 0, 0, w, h)
    bmp.recycle()
    val m = FloatArray(w * h) { ((px[it] ushr 24) and 0xFF) / 255f }
    return if (blurSigma > 0f) gaussianBlur(m, w, h, blurSigma) else m
}
