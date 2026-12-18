package com.example.domain.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.net.Uri
import com.example.core.model.CompressionConfig
import com.example.core.model.ImageFormatOption
import com.example.core.model.PassportEditParams
import com.example.core.model.PassportSheetConfig
import com.example.data.local.DocuPixFileStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

class PassportPhotoEngine(
    private val context: Context,
    private val fileStorage: DocuPixFileStorage,
    private val compressionEngine: ImageCompressionEngine
) {
    suspend fun renderPassportPhotoBitmap(
        uri: Uri,
        params: PassportEditParams,
        previewMaxDim: Int? = null
    ): Bitmap = withContext(Dispatchers.Default) {
        val raw = BitmapUtils.decodeOrientedBitmap(context, uri, maxDimension = 3072)
        try {
            var targetW = params.preset.widthPx(params.dpi)
            var targetH = params.preset.heightPx(params.dpi)
            if (previewMaxDim != null && max(targetW, targetH) > previewMaxDim) {
                val scale = previewMaxDim.toFloat() / max(targetW, targetH).toFloat()
                targetW = (targetW * scale).roundToInt().coerceAtLeast(60)
                targetH = (targetH * scale).roundToInt().coerceAtLeast(60)
            }

            val output = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(output)
            canvas.drawColor(params.backgroundColor)

            // Optional edge-flood background replacement before transforming
            val processedSource = if (params.replaceBackground) {
                replaceEdgeConnectedBackground(raw, params.backgroundColor, params.backgroundTolerance)
            } else {
                raw
            }

            try {
                val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                val cm = ColorMatrix()
                // Contrast + Brightness
                val c = params.contrast
                val t = 128f * (1f - c) + (params.brightness * 2.55f)
                cm.set(
                    floatArrayOf(
                        c, 0f, 0f, 0f, t,
                        0f, c, 0f, 0f, t,
                        0f, 0f, c, 0f, t,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
                paint.colorFilter = ColorMatrixColorFilter(cm)

                val baseScale = max(
                    targetW.toFloat() / processedSource.width.toFloat(),
                    targetH.toFloat() / processedSource.height.toFloat()
                )
                val effectiveScale = baseScale * params.zoom.coerceIn(0.4f, 4.0f)

                val matrix = Matrix().apply {
                    postTranslate(-processedSource.width / 2f, -processedSource.height / 2f)
                    postRotate(params.rotationDegrees)
                    postScale(effectiveScale, effectiveScale)
                    postTranslate(
                        targetW / 2f + params.panXNorm * targetW * 0.5f,
                        targetH / 2f + params.panYNorm * targetH * 0.5f
                    )
                }
                canvas.drawBitmap(processedSource, matrix, paint)
            } finally {
                if (processedSource !== raw) processedSource.recycle()
            }

            output
        } finally {
            if (!raw.isRecycled) raw.recycle()
        }
    }

    suspend fun exportPassportPhoto(
        uri: Uri,
        params: PassportEditParams,
        outputPrefix: String = "DocuPix",
        folderName: String = "Exports"
    ): File = withContext(Dispatchers.Default) {
        val bitmap = renderPassportPhotoBitmap(uri, params, previewMaxDim = null)
        try {
            val tempFile = fileStorage.createTempFile("passport_raw", params.outputFormat.extension)
            BitmapUtils.writeBitmapToFile(
                bitmap,
                tempFile,
                params.outputFormat,
                95,
                params.backgroundColor
            )
            val targetMax = params.targetMaxBytes
            if (targetMax != null && targetMax > 0) {
                val res = compressionEngine.compressToTargetSize(
                    uri = Uri.fromFile(tempFile),
                    config = CompressionConfig(
                        targetBytes = targetMax,
                        outputFormat = params.outputFormat,
                        allowDimensionReduction = false,
                        preserveExif = false,
                        backgroundColorForOpaque = params.backgroundColor
                    ),
                    outputPrefix = outputPrefix,
                    folderName = folderName
                )
                tempFile.delete()
                File(res.outputPath)
            } else {
                val outFile = fileStorage.buildOutputFile(
                    prefix = outputPrefix,
                    tag = "passport_${params.preset.widthMm.roundToInt()}x${params.preset.heightMm.roundToInt()}mm",
                    extension = params.outputFormat.extension,
                    folderName = folderName
                )
                tempFile.copyTo(outFile, overwrite = true)
                tempFile.delete()
                outFile
            }
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    suspend fun generatePrintableSheet(
        passportPhotoBitmap: Bitmap,
        params: PassportEditParams,
        sheetConfig: PassportSheetConfig,
        outputPrefix: String = "DocuPix",
        folderName: String = "Exports"
    ): File = withContext(Dispatchers.Default) {
        val dpi = sheetConfig.dpi.coerceIn(150, 300)
        val sheetW = ((sheetConfig.paperSize.widthMm / 25.4f) * dpi).roundToInt()
        val sheetH = ((sheetConfig.paperSize.heightMm / 25.4f) * dpi).roundToInt()

        val photoW = ((params.preset.widthMm / 25.4f) * dpi).roundToInt().coerceAtLeast(40)
        val photoH = ((params.preset.heightMm / 25.4f) * dpi).roundToInt().coerceAtLeast(40)
        val gapX = ((sheetConfig.horizontalSpacingMm / 25.4f) * dpi).roundToInt().coerceAtLeast(0)
        val gapY = ((sheetConfig.verticalSpacingMm / 25.4f) * dpi).roundToInt().coerceAtLeast(0)
        val margin = ((10f / 25.4f) * dpi).roundToInt()

        val sheetBitmap = Bitmap.createBitmap(sheetW, sheetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheetBitmap)
        canvas.drawColor(Color.WHITE)

        val scaledPhoto = BitmapUtils.scaleBicubic(passportPhotoBitmap, photoW, photoH)
        val borderPaint = Paint().apply {
            color = Color.LTGRAY
            style = Paint.Style.STROKE
            strokeWidth = max(1f, dpi / 150f)
            pathEffect = DashPathEffect(floatArrayOf(8f, 6f), 0f)
        }

        val cols = ((sheetW - 2 * margin + gapX) / (photoW + gapX)).coerceAtLeast(1)
        val rows = ((sheetH - 2 * margin + gapY) / (photoH + gapY)).coerceAtLeast(1)
        val maxCopies = min(sheetConfig.copiesCount.coerceAtLeast(1), cols * rows)

        val totalGridW = min(cols, maxCopies) * photoW + (min(cols, maxCopies) - 1) * gapX
        val startX = ((sheetW - totalGridW) / 2).coerceAtLeast(margin)
        var drawn = 0

        for (r in 0 until rows) {
            for (c in 0 until cols) {
                if (drawn >= maxCopies) break
                val x = startX + c * (photoW + gapX)
                val y = margin + r * (photoH + gapY)
                if (y + photoH <= sheetH - margin) {
                    canvas.drawBitmap(scaledPhoto, x.toFloat(), y.toFloat(), null)
                    if (sheetConfig.drawCutGuides) {
                        canvas.drawRect(
                            RectF(x.toFloat(), y.toFloat(), (x + photoW).toFloat(), (y + photoH).toFloat()),
                            borderPaint
                        )
                    }
                    drawn++
                }
            }
            if (drawn >= maxCopies) break
        }
        scaledPhoto.recycle()

        try {
            if (sheetConfig.exportAsPdf) {
                val pageWidthPt = ((sheetConfig.paperSize.widthMm / 25.4f) * 72f)
                val pageHeightPt = ((sheetConfig.paperSize.heightMm / 25.4f) * 72f)
                val outFile = fileStorage.buildOutputFile(
                    prefix = outputPrefix,
                    tag = "passport_sheet_${drawn}x",
                    extension = "pdf",
                    folderName = folderName
                )
                com.tom_roush.pdfbox.pdmodel.PDDocument().use { pdfDoc ->
                    val page = com.tom_roush.pdfbox.pdmodel.PDPage(
                        com.tom_roush.pdfbox.pdmodel.common.PDRectangle(pageWidthPt, pageHeightPt)
                    )
                    pdfDoc.addPage(page)
                    val pdImage = com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory.createFromImage(
                        pdfDoc,
                        sheetBitmap,
                        0.94f
                    )
                    com.tom_roush.pdfbox.pdmodel.PDPageContentStream(pdfDoc, page).use { cs ->
                        cs.drawImage(pdImage, 0f, 0f, pageWidthPt, pageHeightPt)
                    }
                    pdfDoc.save(outFile)
                }
                outFile
            } else {
                val outFile = fileStorage.buildOutputFile(
                    prefix = outputPrefix,
                    tag = "passport_sheet_${drawn}x",
                    extension = "jpg",
                    folderName = folderName
                )
                BitmapUtils.writeBitmapToFile(sheetBitmap, outFile, ImageFormatOption.JPEG, 95, Color.WHITE)
                outFile
            }
        } finally {
            sheetBitmap.recycle()
        }
    }

    /**
     * Conventional edge-connected flood-fill background color replacement.
     * Samples the top-left & top-right edge regions as background color reference and replaces
     * connected background pixels within Euclidean RGB tolerance with smooth alpha-blended edges.
     */
    private fun replaceEdgeConnectedBackground(
        src: Bitmap,
        newBgColor: Int,
        tolerance: Float
    ): Bitmap {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)

        // Average corner border color as background reference
        val samples = listOf(
            pixels[0],
            pixels[w - 1],
            pixels[(h / 4) * w],
            pixels[(h / 4) * w + w - 1]
        )
        val refR = samples.map { Color.red(it) }.average().toFloat()
        val refG = samples.map { Color.green(it) }.average().toFloat()
        val refB = samples.map { Color.blue(it) }.average().toFloat()

        val maxDist = (tolerance.coerceIn(0.05f, 0.6f) * 441.67f)
        val visited = BooleanArray(w * h)
        val queue = ArrayDeque<Int>()

        // Seed border pixels
        for (x in 0 until w) {
            queue.add(x)
            queue.add((h - 1) * w + x)
        }
        for (y in 1 until h - 1) {
            queue.add(y * w)
            queue.add(y * w + (w - 1))
        }

        val newR = Color.red(newBgColor)
        val newG = Color.green(newBgColor)
        val newB = Color.blue(newBgColor)

        while (queue.isNotEmpty()) {
            val idx = queue.removeFirst()
            if (visited[idx]) continue
            visited[idx] = true

            val p = pixels[idx]
            val dr = Color.red(p) - refR
            val dg = Color.green(p) - refG
            val db = Color.blue(p) - refB
            val dist = sqrt(dr * dr + dg * dg + db * db)

            if (dist <= maxDist) {
                val blend = (dist / maxDist).coerceIn(0f, 1f)
                val outR = (newR * (1f - blend * 0.25f) + Color.red(p) * (blend * 0.25f)).roundToInt().coerceIn(0, 255)
                val outG = (newG * (1f - blend * 0.25f) + Color.green(p) * (blend * 0.25f)).roundToInt().coerceIn(0, 255)
                val outB = (newB * (1f - blend * 0.25f) + Color.blue(p) * (blend * 0.25f)).roundToInt().coerceIn(0, 255)
                pixels[idx] = Color.rgb(outR, outG, outB)

                val x = idx % w
                val y = idx / w
                if (x > 0 && !visited[idx - 1]) queue.add(idx - 1)
                if (x < w - 1 && !visited[idx + 1]) queue.add(idx + 1)
                if (y > 0 && !visited[idx - w]) queue.add(idx - w)
                if (y < h - 1 && !visited[idx + w]) queue.add(idx + w)
            }
        }

        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }
}
