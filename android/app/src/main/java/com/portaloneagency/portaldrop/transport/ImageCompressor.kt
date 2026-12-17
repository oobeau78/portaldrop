package com.portaloneagency.portaldrop.transport

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

object ImageCompressor {
    private const val MAX_RAW_FALLBACK_BYTES = 4_000_000 // Safe below 8 MB Base64 RTDB limit

    fun compressForRelay(rawBytes: ByteArray, maxDimension: Int = 1800, quality: Int = 84): Pair<ByteArray, String> {
        require(rawBytes.isNotEmpty()) { "Image file is empty" }
        val rotationDegrees = readExifRotation(rawBytes)
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, opts)
        val maxSide = maxOf(opts.outWidth, opts.outHeight)
        var sample = 1
        while (maxSide / sample > maxDimension * 2) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts)
        if (bmp == null) {
            require(rawBytes.size <= MAX_RAW_FALLBACK_BYTES) {
                "Unsupported or oversized image format (${rawBytes.size / 1024} KB)"
            }
            return Pair(rawBytes, "image/png")
        }

        val oriented = if (rotationDegrees != 0f) {
            val matrix = Matrix().apply { postRotate(rotationDegrees) }
            Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true).also {
                if (it !== bmp) bmp.recycle()
            }
        } else {
            bmp
        }

        val scaled = if (maxOf(oriented.width, oriented.height) > maxDimension) {
            val scale = maxDimension.toFloat() / maxOf(oriented.width, oriented.height).toFloat()
            Bitmap.createScaledBitmap(oriented, (oriented.width * scale).toInt(), (oriented.height * scale).toInt(), true)
        } else {
            oriented
        }

        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
        if (scaled !== oriented) scaled.recycle()
        oriented.recycle()
        return Pair(out.toByteArray(), "image/jpeg")
    }

    private fun readExifRotation(rawBytes: ByteArray): Float = try {
        val exif = ExifInterface(ByteArrayInputStream(rawBytes))
        when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
    } catch (_: Exception) {
        0f
    }
}
