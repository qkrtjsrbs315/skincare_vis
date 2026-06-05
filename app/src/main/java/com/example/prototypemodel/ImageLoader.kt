package com.example.prototypemodel

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.InputStream

object ImageLoader {

    private const val TAG = "ImageLoader"
    private const val MAX_DIMENSION = 2048

    fun loadFromUri(resolver: ContentResolver, uri: Uri): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            decodeWithImageDecoder { ImageDecoder.createSource(resolver, uri) }
                ?.let { return it }
            Log.w(TAG, "ImageDecoder failed for uri=$uri, falling back to BitmapFactory")
        }
        return decodeWithBitmapFactory(
            openStream = { resolver.openInputStream(uri) },
            readExifOrientation = {
                resolver.openInputStream(uri)?.use { ExifInterface(it).orientation() }
                    ?: ExifInterface.ORIENTATION_NORMAL
            },
            label = "uri=$uri"
        )
    }

    fun loadFromFile(file: File): Bitmap? {
        if (!file.exists()) return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            decodeWithImageDecoder { ImageDecoder.createSource(file) }
                ?.let { return it }
            Log.w(TAG, "ImageDecoder failed for ${file.absolutePath}, falling back to BitmapFactory")
        }
        return decodeWithBitmapFactory(
            openStream = { file.inputStream() },
            readExifOrientation = {
                try {
                    ExifInterface(file.absolutePath).orientation()
                } catch (_: Exception) {
                    ExifInterface.ORIENTATION_NORMAL
                }
            },
            label = "file=${file.absolutePath}"
        )
    }

    private inline fun decodeWithImageDecoder(sourceProvider: () -> ImageDecoder.Source): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        return try {
            ImageDecoder.decodeBitmap(sourceProvider()) { decoder, info, _ ->
                decoder.isMutableRequired = false
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val w = info.size.width
                val h = info.size.height
                val maxDim = maxOf(w, h)
                if (maxDim > MAX_DIMENSION) {
                    val scale = MAX_DIMENSION.toFloat() / maxDim
                    decoder.setTargetSize((w * scale).toInt(), (h * scale).toInt())
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "ImageDecoder.decodeBitmap failed: ${e.message}")
            null
        }
    }

    private inline fun decodeWithBitmapFactory(
        openStream: () -> InputStream?,
        readExifOrientation: () -> Int,
        label: String
    ): Bitmap? {
        val bounds = readBounds(openStream)
        if (bounds == null) {
            logHeader(label, openStream)
            return null
        }
        val (width, height) = bounds
        val sample = computeSampleSize(width, height, MAX_DIMENSION)
        val bitmap = decode(sample, openStream)
        if (bitmap == null) {
            logHeader("$label sample=$sample dims=${width}x${height}", openStream)
            return null
        }

        val orientation = try {
            readExifOrientation()
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
        return applyOrientation(bitmap, orientation)
    }

    private inline fun readBounds(stream: () -> InputStream?): Pair<Int, Int>? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        stream()?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
        return opts.outWidth to opts.outHeight
    }

    private inline fun decode(sample: Int, stream: () -> InputStream?): Bitmap? {
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return stream()?.use { BitmapFactory.decodeStream(it, null, opts) }
    }

    private inline fun logHeader(context: String, stream: () -> InputStream?) {
        try {
            stream()?.use { input ->
                val buf = ByteArray(16)
                val n = input.read(buf)
                val hex = buf.take(n.coerceAtLeast(0)).joinToString(" ") { "%02X".format(it) }
                Log.w(TAG, "decode failed: $context | header=$hex")
            }
        } catch (e: Exception) {
            Log.w(TAG, "decode failed: $context | header read error: ${e.message}")
        }
    }

    private fun computeSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var sample = 1
        var w = width
        var h = height
        while (w / 2 >= maxDim || h / 2 >= maxDim) {
            w /= 2
            h /= 2
            sample *= 2
        }
        return sample
    }

    private fun ExifInterface.orientation(): Int =
        getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)

    private fun applyOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f); matrix.preScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f); matrix.preScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            .also { if (it != bitmap) bitmap.recycle() }
    }
}
