package com.example.domain.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.net.Uri
import com.example.core.model.EditorOverlay
import com.example.core.model.EditorShapeType
import com.example.core.model.ImageAdjustments
import com.example.core.model.ImageEditState
import com.example.core.model.ImageFilter
import com.example.core.model.ImageFormatOption
import com.example.data.local.DocuPixFileStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

class ImageEditorEngine(
    private val context: Context,
    private val fileStorage: DocuPixFileStorage
) {
    suspend fun renderPreview(
        uri: Uri,
        state: ImageEditState,
        maxDimension: Int = 1280
    ): Bitmap = withContext(Dispatchers.Default) {
        val decoded = BitmapUtils.decodeOrientedBitmap(context, uri, maxDimension = maxDimension)
        try {
            applyEdits(decoded, state)
        } finally {
            if (!decoded.isRecycled) decoded.recycle()
        }
    }

    suspend fun exportEditedImage(
        uri: Uri,
        state: ImageEditState,
        format: ImageFormatOption,
        quality: Int = 94,
        outputPrefix: String = "DocuPix",
        folderName: String = "Exports"
    ): File = withContext(Dispatchers.Default) {
        val decoded = BitmapUtils.decodeOrientedBitmap(context, uri, maxDimension = 4096)
        val edited = try {
            applyEdits(decoded, state)
        } finally {
            if (!decoded.isRecycled) decoded.recycle()
        }
        try {
            val sourceName = fileStorage.getDisplayName(uri).substringBeforeLast('.')
            val outFile = fileStorage.buildOutputFile(
                prefix = outputPrefix,
                tag = "edited_$sourceName",
                extension = format.extension,
                folderName = folderName
            )
            BitmapUtils.writeBitmapToFile(edited, outFile, format, quality, Color.WHITE)
            outFile
        } finally {
            if (!edited.isRecycled) edited.recycle()
        }
    }

    fun applyEdits(source: Bitmap, state: ImageEditState): Bitmap {
        // 1. Crop normalized region
        val cropL = (state.cropRect.left.coerceIn(0f, 0.95f) * source.width).roundToInt()
        val cropT = (state.cropRect.top.coerceIn(0f, 0.95f) * source.height).roundToInt()
        val cropR = (state.cropRect.right.coerceIn(state.cropRect.left + 0.05f, 1f) * source.width).roundToInt()
        val cropB = (state.cropRect.bottom.coerceIn(state.cropRect.top + 0.05f, 1f) * source.height).roundToInt()
        val cw = (cropR - cropL).coerceAtLeast(10)
        val ch = (cropB - cropT).coerceAtLeast(10)

        var working = Bitmap.createBitmap(source, cropL, cropT, cw, ch)

        // 2. Orientation, Flip, Straighten & Perspective warp
        val totalRot = (state.rotation90Count % 4) * 90f + state.straightenDegrees
        if (totalRot != 0f || state.flipHorizontal || state.flipVertical ||
            state.perspectiveSkewX != 0f || state.perspectiveSkewY != 0f
        ) {
            val matrix = Matrix()
            if (state.flipHorizontal || state.flipVertical) {
                matrix.postScale(
                    if (state.flipHorizontal) -1f else 1f,
                    if (state.flipVertical) -1f else 1f,
                    working.width / 2f,
                    working.height / 2f
                )
            }
            if (totalRot != 0f) {
                matrix.postRotate(totalRot, working.width / 2f, working.height / 2f)
            }
            var transformed = Bitmap.createBitmap(working, 0, 0, working.width, working.height, matrix, true)
            if (transformed !== working) working.recycle()
            working = transformed

            if (state.perspectiveSkewX != 0f || state.perspectiveSkewY != 0f) {
                val w = working.width.toFloat()
                val h = working.height.toFloat()
                val dx = w * state.perspectiveSkewX.coerceIn(-0.25f, 0.25f)
                val dy = h * state.perspectiveSkewY.coerceIn(-0.25f, 0.25f)
                val srcPts = floatArrayOf(0f, 0f, w, 0f, 0f, h, w, h)
                val dstPts = floatArrayOf(
                    max(0f, dx), max(0f, dy),
                    w - max(0f, -dx), max(0f, -dy),
                    max(0f, -dx), h - max(0f, -dy),
                    w - max(0f, dx), h - max(0f, dy)
                )
                val polyMatrix = Matrix()
                polyMatrix.setPolyToPoly(srcPts, 0, dstPts, 0, 4)
                transformed = Bitmap.createBitmap(working.width, working.height, Bitmap.Config.ARGB_8888)
                val c = Canvas(transformed)
                c.drawColor(Color.BLACK)
                c.drawBitmap(working, polyMatrix, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
                working.recycle()
                working = transformed
            }
        }

        // 3. Apply ColorMatrix Adjustments + Filter
        val colorFiltered = Bitmap.createBitmap(working.width, working.height, Bitmap.Config.ARGB_8888)
        run {
            val canvas = Canvas(colorFiltered)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val cm = buildAdjustmentColorMatrix(state.adjustments, state.filter)
            paint.colorFilter = ColorMatrixColorFilter(cm)
            canvas.drawBitmap(working, 0f, 0f, paint)
        }
        working.recycle()
        working = colorFiltered

        // 4. Pixel-level adjustments (Gamma, Highlights, Shadows) if non-default
        val adj = state.adjustments
        if (abs(adj.gamma - 1f) > 0.02f || abs(adj.highlights) > 1f || abs(adj.shadows) > 1f) {
            working = applyToneCurve(working, adj.gamma, adj.highlights, adj.shadows)
        }

        // 5. Spatial Filters (Blur, Sharpen, Vignette, B&W threshold)
        when (state.filter) {
            ImageFilter.BLUR -> {
                val blurred = fastStackBlur(working, 8)
                working.recycle()
                working = blurred
            }
            ImageFilter.SHARPEN -> {
                val sharp = applySharpenKernel(working, 0.7f)
                working.recycle()
                working = sharp
            }
            ImageFilter.BLACK_AND_WHITE -> {
                working = applyHighContrastBW(working)
            }
            ImageFilter.VIGNETTE -> {
                applyVignetteOverlay(working)
            }
            else -> Unit
        }
        if (adj.sharpness > 0.05f && state.filter != ImageFilter.SHARPEN) {
            val sharp = applySharpenKernel(working, adj.sharpness)
            working.recycle()
            working = sharp
        }

        // 6. Overlays (Drawings, Shapes, Text, Watermark, Border)
        val finalWithBorder = addBorderAndOverlays(working, state)
        if (finalWithBorder !== working) working.recycle()
        return finalWithBorder
    }

    private fun buildAdjustmentColorMatrix(adj: ImageAdjustments, filter: ImageFilter): ColorMatrix {
        val cm = ColorMatrix()

        // Exposure scales RGB
        val expScale = 2f.pow(adj.exposure.coerceIn(-1f, 1f))
        cm.postConcat(ColorMatrix().apply { setScale(expScale, expScale, expScale, 1f) })

        // Contrast & Brightness
        val c = adj.contrast.coerceIn(0.2f, 2.0f)
        val b = adj.brightness * 2.2f
        val t = 128f * (1f - c) + b
        cm.postConcat(
            ColorMatrix(
                floatArrayOf(
                    c, 0f, 0f, 0f, t,
                    0f, c, 0f, 0f, t,
                    0f, 0f, c, 0f, t,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )

        // Saturation
        if (abs(adj.saturation - 1f) > 0.01f) {
            val satCm = ColorMatrix().apply { setSaturation(adj.saturation.coerceIn(0f, 2f)) }
            cm.postConcat(satCm)
        }

        // Temperature (warm = +R, -B; cool = -R, +B)
        if (abs(adj.temperature) > 0.5f) {
            val temp = adj.temperature
            cm.postConcat(
                ColorMatrix(
                    floatArrayOf(
                        1f, 0f, 0f, 0f, temp,
                        0f, 1f, 0f, 0f, temp * 0.15f,
                        0f, 0f, 1f, 0f, -temp,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
        }

        // Preset filter matrix
        when (filter) {
            ImageFilter.GRAYSCALE, ImageFilter.BLACK_AND_WHITE -> {
                cm.postConcat(ColorMatrix().apply { setSaturation(0f) })
            }
            ImageFilter.SEPIA -> {
                cm.postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            0.393f, 0.769f, 0.189f, 0f, 0f,
                            0.349f, 0.686f, 0.168f, 0f, 0f,
                            0.272f, 0.534f, 0.131f, 0f, 0f,
                            0f, 0f, 0f, 1f, 0f
                        )
                    )
                )
            }
            ImageFilter.VINTAGE -> {
                cm.postConcat(ColorMatrix().apply { setSaturation(0.65f) })
                cm.postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            1.08f, 0f, 0f, 0f, 10f,
                            0f, 1.02f, 0f, 0f, 6f,
                            0f, 0f, 0.88f, 0f, 14f,
                            0f, 0f, 0f, 1f, 0f
                        )
                    )
                )
            }
            ImageFilter.WARM -> {
                cm.postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            1.10f, 0f, 0f, 0f, 12f,
                            0f, 1.03f, 0f, 0f, 4f,
                            0f, 0f, 0.90f, 0f, -8f,
                            0f, 0f, 0f, 1f, 0f
                        )
                    )
                )
            }
            ImageFilter.COOL -> {
                cm.postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            0.90f, 0f, 0f, 0f, -8f,
                            0f, 1.00f, 0f, 0f, 2f,
                            0f, 0f, 1.14f, 0f, 14f,
                            0f, 0f, 0f, 1f, 0f
                        )
                    )
                )
            }
            else -> Unit
        }

        return cm
    }

    private fun applyToneCurve(src: Bitmap, gamma: Float, highlights: Float, shadows: Float): Bitmap {
        val invGamma = 1f / gamma.coerceIn(0.4f, 2.4f)
        val lut = IntArray(256)
        for (i in 0..255) {
            var v = (i / 255f).pow(invGamma)
            if (v < 0.5f && shadows != 0f) {
                v += (shadows / 200f) * (1f - v * 2f)
            } else if (v >= 0.5f && highlights != 0f) {
                v += (highlights / 200f) * ((v - 0.5f) * 2f)
            }
            lut[i] = (v * 255f).roundToInt().coerceIn(0, 255)
        }
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        for (idx in pixels.indices) {
            val p = pixels[idx]
            val a = (p ushr 24) and 0xFF
            val r = lut[(p ushr 16) and 0xFF]
            val g = lut[(p ushr 8) and 0xFF]
            val b = lut[p and 0xFF]
            pixels[idx] = (a shl 24) or (r shl 16) or (g shl 8) or b
        }
        val out = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        src.recycle()
        return out
    }

    private fun applyHighContrastBW(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        for (idx in pixels.indices) {
            val p = pixels[idx]
            val lum = ((p ushr 16) and 0xFF)
            val v = if (lum > 128) 255 else 0
            pixels[idx] = (p and 0xFF000000.toInt()) or (v shl 16) or (v shl 8) or v
        }
        val out = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        src.recycle()
        return out
    }

    private fun applyVignetteOverlay(bitmap: Bitmap) {
        val canvas = Canvas(bitmap)
        val cx = bitmap.width / 2f
        val cy = bitmap.height / 2f
        val radius = max(cx, cy) * 1.15f
        val shader = RadialGradient(
            cx, cy, radius,
            intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(180, 0, 0, 0)),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        val paint = Paint().apply { this.shader = shader }
        canvas.drawRect(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat(), paint)
    }

    private fun applySharpenKernel(src: Bitmap, amount: Float): Bitmap {
        val w = src.width
        val h = src.height
        val srcPx = IntArray(w * h)
        src.getPixels(srcPx, 0, w, 0, 0, w, h)
        val dstPx = srcPx.copyOf()
        val k = amount.coerceIn(0f, 1.2f)
        val centerWeight = 1f + 4f * k
        val sideWeight = -k

        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val idx = row + x
                val c = srcPx[idx]
                val t = srcPx[idx - w]
                val b = srcPx[idx + w]
                val l = srcPx[idx - 1]
                val r = srcPx[idx + 1]

                val rr = (((c ushr 16) and 0xFF) * centerWeight +
                    (((t ushr 16) and 0xFF) + ((b ushr 16) and 0xFF) +
                        ((l ushr 16) and 0xFF) + ((r ushr 16) and 0xFF)) * sideWeight)
                    .roundToInt().coerceIn(0, 255)
                val gg = (((c ushr 8) and 0xFF) * centerWeight +
                    (((t ushr 8) and 0xFF) + ((b ushr 8) and 0xFF) +
                        ((l ushr 8) and 0xFF) + ((r ushr 8) and 0xFF)) * sideWeight)
                    .roundToInt().coerceIn(0, 255)
                val bb = ((c and 0xFF) * centerWeight +
                    ((t and 0xFF) + (b and 0xFF) + (l and 0xFF) + (r and 0xFF)) * sideWeight)
                    .roundToInt().coerceIn(0, 255)

                dstPx[idx] = (c and 0xFF000000.toInt()) or (rr shl 16) or (gg shl 8) or bb
            }
        }
        return Bitmap.createBitmap(dstPx, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun fastStackBlur(src: Bitmap, radius: Int): Bitmap {
        // Efficient downscale-upscale Gaussian approximation
        val factor = (radius / 2).coerceIn(2, 12)
        val sw = (src.width / factor).coerceAtLeast(16)
        val sh = (src.height / factor).coerceAtLeast(16)
        val small = Bitmap.createScaledBitmap(src, sw, sh, true)
        val blurred = Bitmap.createScaledBitmap(small, src.width, src.height, true)
        small.recycle()
        return blurred
    }

    private fun addBorderAndOverlays(bitmap: Bitmap, state: ImageEditState): Bitmap {
        val border = state.borderWidthPx.coerceIn(0, 120)
        val outW = bitmap.width + border * 2
        val outH = bitmap.height + border * 2
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        if (border > 0) {
            canvas.drawColor(state.borderColor)
        }
        canvas.drawBitmap(bitmap, border.toFloat(), border.toFloat(), null)

        val contentW = bitmap.width.toFloat()
        val contentH = bitmap.height.toFloat()
        canvas.save()
        canvas.translate(border.toFloat(), border.toFloat())

        state.overlays.forEach { overlay ->
            when (overlay) {
                is EditorOverlay.DrawStroke -> {
                    if (overlay.pointsNorm.size >= 2) {
                        val path = Path()
                        val first = overlay.pointsNorm.first()
                        path.moveTo(first.first * contentW, first.second * contentH)
                        for (pt in overlay.pointsNorm.drop(1)) {
                            path.lineTo(pt.first * contentW, pt.second * contentH)
                        }
                        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = overlay.color
                            style = Paint.Style.STROKE
                            strokeWidth = overlay.strokeWidthDp * (contentW / 360f).coerceAtLeast(1f)
                            strokeCap = Paint.Cap.ROUND
                            strokeJoin = Paint.Join.ROUND
                        }
                        canvas.drawPath(path, paint)
                    }
                }
                is EditorOverlay.ShapeOverlay -> {
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = overlay.color
                        style = Paint.Style.STROKE
                        strokeWidth = overlay.strokeWidthDp * (contentW / 360f).coerceAtLeast(1f)
                    }
                    val x1 = overlay.startXNorm * contentW
                    val y1 = overlay.startYNorm * contentH
                    val x2 = overlay.endXNorm * contentW
                    val y2 = overlay.endYNorm * contentH
                    when (overlay.shapeType) {
                        EditorShapeType.RECTANGLE -> canvas.drawRect(
                            minOf(x1, x2), minOf(y1, y2), maxOf(x1, x2), maxOf(y1, y2), paint
                        )
                        EditorShapeType.CIRCLE -> {
                            val cx = (x1 + x2) / 2f
                            val cy = (y1 + y2) / 2f
                            val r = kotlin.math.hypot(x2 - x1, y2 - y1) / 2f
                            canvas.drawCircle(cx, cy, r, paint)
                        }
                        EditorShapeType.LINE -> canvas.drawLine(x1, y1, x2, y2, paint)
                    }
                }
                is EditorOverlay.TextOverlay -> {
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = overlay.color
                        textSize = overlay.fontSizeSp * (contentW / 360f).coerceAtLeast(1f)
                        setShadowLayer(4f, 1.5f, 1.5f, Color.argb(140, 0, 0, 0))
                    }
                    canvas.drawText(
                        overlay.text,
                        overlay.xNorm * contentW,
                        overlay.yNorm * contentH,
                        paint
                    )
                }
            }
        }

        if (state.watermarkText.isNotBlank()) {
            val wmPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(95, 255, 255, 255)
                textSize = max(18f, contentW * 0.055f)
                textAlign = Paint.Align.CENTER
                setShadowLayer(3f, 1f, 1f, Color.argb(80, 0, 0, 0))
            }
            canvas.save()
            canvas.rotate(-28f, contentW / 2f, contentH / 2f)
            canvas.drawText(state.watermarkText, contentW / 2f, contentH / 2f, wmPaint)
            canvas.restore()
        }

        canvas.restore()
        return out
    }
}
