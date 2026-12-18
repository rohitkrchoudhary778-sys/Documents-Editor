package com.example.domain.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import com.example.core.model.ImageFormatOption
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object BitmapUtils {

    data class ImageMetadata(
        val width: Int,
        val height: Int,
        val orientation: Int
    )

    fun readImageMetadata(context: Context, uri: Uri): ImageMetadata {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        }
        val orientation = readExifOrientation(context, uri)
        val rotated = orientation == ExifInterface.ORIENTATION_ROTATE_90 ||
            orientation == ExifInterface.ORIENTATION_ROTATE_270 ||
            orientation == ExifInterface.ORIENTATION_TRANSPOSE ||
            orientation == ExifInterface.ORIENTATION_TRANSVERSE
        return if (rotated) {
            ImageMetadata(opts.outHeight, opts.outWidth, orientation)
        } else {
            ImageMetadata(opts.outWidth, opts.outHeight, orientation)
        }
    }

    fun readExifOrientation(context: Context, uri: Uri): Int {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    }

    fun decodeOrientedBitmap(
        context: Context,
        uri: Uri,
        maxDimension: Int = 4096
    ): Bitmap {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        }
        val srcW = opts.outWidth.coerceAtLeast(1)
        val srcH = opts.outHeight.coerceAtLeast(1)
        var sampleSize = 1
        while (srcW / sampleSize > maxDimension || srcH / sampleSize > maxDimension) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        } ?: throw IllegalArgumentException("Cannot decode selected image format.")

        val orientation = readExifOrientation(context, uri)
        return applyExifOrientation(raw, orientation)
    }

    fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated != bitmap) bitmap.recycle()
        return rotated
    }

    fun copySafeExifTags(context: Context, sourceUri: Uri, destJpegFile: File) {
        runCatching {
            val srcExif = context.contentResolver.openInputStream(sourceUri)?.use { ExifInterface(it) }
                ?: return
            val dstExif = ExifInterface(destJpegFile)
            val tags = listOf(
                ExifInterface.TAG_DATETIME,
                ExifInterface.TAG_DATETIME_ORIGINAL,
                ExifInterface.TAG_MAKE,
                ExifInterface.TAG_MODEL,
                ExifInterface.TAG_FOCAL_LENGTH,
                ExifInterface.TAG_F_NUMBER,
                ExifInterface.TAG_EXPOSURE_TIME,
                ExifInterface.TAG_ISO_SPEED_RATINGS,
                ExifInterface.TAG_WHITE_BALANCE,
                ExifInterface.TAG_FLASH
            )
            tags.forEach { tag ->
                srcExif.getAttribute(tag)?.let { dstExif.setAttribute(tag, it) }
            }
            // Pixels are already rotated upright
            dstExif.setAttribute(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL.toString()
            )
            dstExif.saveAttributes()
        }
    }

    fun flattenAlpha(bitmap: Bitmap, backgroundColor: Int): Bitmap {
        if (!bitmap.hasAlpha()) return bitmap
        val out = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(backgroundColor)
        canvas.drawBitmap(bitmap, 0f, 0f, null)
        return out
    }

    fun encodeBitmapToBytes(
        bitmap: Bitmap,
        format: ImageFormatOption,
        quality: Int,
        opaqueBackgroundColor: Int = android.graphics.Color.WHITE
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        writeBitmap(bitmap, baos, format, quality, opaqueBackgroundColor)
        return baos.toByteArray()
    }

    fun writeBitmapToFile(
        bitmap: Bitmap,
        file: File,
        format: ImageFormatOption,
        quality: Int,
        opaqueBackgroundColor: Int = android.graphics.Color.WHITE
    ) {
        FileOutputStream(file).use { out ->
            writeBitmap(bitmap, out, format, quality, opaqueBackgroundColor)
        }
    }

    private fun writeBitmap(
        bitmap: Bitmap,
        out: OutputStream,
        format: ImageFormatOption,
        quality: Int,
        opaqueBackgroundColor: Int
    ) {
        val targetBitmap = if (!format.supportsAlpha && bitmap.hasAlpha()) {
            flattenAlpha(bitmap, opaqueBackgroundColor)
        } else {
            bitmap
        }
        try {
            when (format) {
                ImageFormatOption.JPEG -> targetBitmap.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(1, 100), out)
                ImageFormatOption.PNG -> targetBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                ImageFormatOption.WEBP -> {
                    @Suppress("DEPRECATION")
                    val webpFormat = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        Bitmap.CompressFormat.WEBP_LOSSY
                    } else {
                        Bitmap.CompressFormat.WEBP
                    }
                    targetBitmap.compress(webpFormat, quality.coerceIn(1, 100), out)
                }
                ImageFormatOption.BMP -> writeBmp24(targetBitmap, out)
            }
        } finally {
            if (targetBitmap !== bitmap) targetBitmap.recycle()
        }
    }

    /**
     * Pure Kotlin 24-bit uncompressed Windows BMP encoder.
     */
    private fun writeBmp24(bitmap: Bitmap, out: OutputStream) {
        val width = bitmap.width
        val height = bitmap.height
        val rowBytes = width * 3
        val padding = (4 - (rowBytes % 4)) % 4
        val imageSize = (rowBytes + padding) * height
        val fileSize = 54 + imageSize

        val header = ByteArray(54)
        // BITMAPFILEHEADER (14 bytes)
        header[0] = 'B'.code.toByte()
        header[1] = 'M'.code.toByte()
        writeIntLE(header, 2, fileSize)
        writeIntLE(header, 10, 54)
        // BITMAPINFOHEADER (40 bytes)
        writeIntLE(header, 14, 40)
        writeIntLE(header, 18, width)
        writeIntLE(header, 22, height)
        header[26] = 1
        header[27] = 0
        header[28] = 24
        header[29] = 0
        writeIntLE(header, 34, imageSize)
        out.write(header)

        val pixels = IntArray(width)
        val rowBuf = ByteArray(rowBytes + padding)
        for (y in height - 1 downTo 0) {
            bitmap.getPixels(pixels, 0, width, 0, y, width, 1)
            var idx = 0
            for (x in 0 until width) {
                val p = pixels[x]
                rowBuf[idx++] = (p and 0xFF).toByte()        // B
                rowBuf[idx++] = ((p shr 8) and 0xFF).toByte() // G
                rowBuf[idx++] = ((p shr 16) and 0xFF).toByte()// R
            }
            for (p in 0 until padding) {
                rowBuf[idx++] = 0
            }
            out.write(rowBuf)
        }
        out.flush()
    }

    private fun writeIntLE(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = (value and 0xFF).toByte()
        buf[offset + 1] = ((value shr 8) and 0xFF).toByte()
        buf[offset + 2] = ((value shr 16) and 0xFF).toByte()
        buf[offset + 3] = ((value shr 24) and 0xFF).toByte()
    }

    fun scaleBilinear(src: Bitmap, targetW: Int, targetH: Int): Bitmap {
        val w = targetW.coerceAtLeast(1)
        val h = targetH.coerceAtLeast(1)
        if (src.width == w && src.height == h) return src.copy(Bitmap.Config.ARGB_8888, false)
        return Bitmap.createScaledBitmap(src, w, h, true)
    }

    /**
     * High-quality stepped downscale + Catmull-Rom bicubic interpolation for crisp resize results.
     */
    fun scaleBicubic(src: Bitmap, targetW: Int, targetH: Int): Bitmap {
        val w = targetW.coerceAtLeast(1)
        val h = targetH.coerceAtLeast(1)
        if (src.width == w && src.height == h) return src.copy(Bitmap.Config.ARGB_8888, false)

        // For very large downscales (>2x), step down by half first to avoid aliasing
        var working = src
        var ownWorking = false
        while (working.width / 2 >= w * 2 && working.height / 2 >= h * 2) {
            val next = Bitmap.createScaledBitmap(working, working.width / 2, working.height / 2, true)
            if (ownWorking) working.recycle()
            working = next
            ownWorking = true
        }

        // For large output canvases (> 16M px), use filtered Paint draw to stay memory-safe
        if (w.toLong() * h.toLong() > 12_000_000L) {
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
            canvas.drawBitmap(working, null, android.graphics.Rect(0, 0, w, h), paint)
            if (ownWorking) working.recycle()
            return out
        }

        val srcW = working.width
        val srcH = working.height
        val srcPixels = IntArray(srcW * srcH)
        working.getPixels(srcPixels, 0, srcW, 0, 0, srcW, srcH)
        if (ownWorking) working.recycle()

        val dstPixels = IntArray(w * h)
        val scaleX = srcW.toFloat() / w.toFloat()
        val scaleY = srcH.toFloat() / h.toFloat()

        for (y in 0 until h) {
            val gy = (y + 0.5f) * scaleY - 0.5f
            val iy = floor(gy).toInt()
            val fy = gy - iy
            val wy = FloatArray(4) { k -> cubicWeight(fy - (k - 1)) }

            for (x in 0 until w) {
                val gx = (x + 0.5f) * scaleX - 0.5f
                val ix = floor(gx).toInt()
                val fx = gx - ix
                val wx = FloatArray(4) { k -> cubicWeight(fx - (k - 1)) }

                var a = 0f
                var r = 0f
                var g = 0f
                var b = 0f

                for (m in 0..3) {
                    val sy = min(max(iy + m - 1, 0), srcH - 1)
                    val rowOff = sy * srcW
                    val wmy = wy[m]
                    for (n in 0..3) {
                        val sx = min(max(ix + n - 1, 0), srcW - 1)
                        val weight = wmy * wx[n]
                        val px = srcPixels[rowOff + sx]
                        a += ((px ushr 24) and 0xFF) * weight
                        r += ((px ushr 16) and 0xFF) * weight
                        g += ((px ushr 8) and 0xFF) * weight
                        b += (px and 0xFF) * weight
                    }
                }
                val ca = a.roundToInt().coerceIn(0, 255)
                val cr = r.roundToInt().coerceIn(0, 255)
                val cg = g.roundToInt().coerceIn(0, 255)
                val cb = b.roundToInt().coerceIn(0, 255)
                dstPixels[y * w + x] = (ca shl 24) or (cr shl 16) or (cg shl 8) or cb
            }
        }

        return Bitmap.createBitmap(dstPixels, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun cubicWeight(t: Float): Float {
        val x = kotlin.math.abs(t)
        return when {
            x <= 1f -> (1.5f * x - 2.5f) * x * x + 1f
            x < 2f -> ((-0.5f * x + 2.5f) * x - 4f) * x + 2f
            else -> 0f
        }
    }
}
