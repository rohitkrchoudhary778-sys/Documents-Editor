package com.example.domain.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import com.example.core.model.ImageMergeConfig
import com.example.core.model.MergeLayoutMode
import com.example.data.local.DocuPixFileStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class ImageMergerEngine(
    private val context: Context,
    private val fileStorage: DocuPixFileStorage
) {
    suspend fun mergeImagesPreview(
        uris: List<Uri>,
        config: ImageMergeConfig,
        maxCanvasDim: Int = 1400
    ): Bitmap = withContext(Dispatchers.Default) {
        renderMergedBitmap(uris, config, maxCanvasDim)
    }

    suspend fun exportMergedImage(
        uris: List<Uri>,
        config: ImageMergeConfig,
        outputPrefix: String = "DocuPix",
        folderName: String = "Exports"
    ): File = withContext(Dispatchers.Default) {
        val merged = renderMergedBitmap(uris, config, maxCanvasDim = 3200)
        try {
            val outFile = fileStorage.buildOutputFile(
                prefix = outputPrefix,
                tag = "merged_${uris.size}imgs",
                extension = config.outputFormat.extension,
                folderName = folderName
            )
            BitmapUtils.writeBitmapToFile(
                merged,
                outFile,
                config.outputFormat,
                config.quality,
                config.backgroundColor
            )
            outFile
        } finally {
            if (!merged.isRecycled) merged.recycle()
        }
    }

    private fun renderMergedBitmap(
        uris: List<Uri>,
        config: ImageMergeConfig,
        maxCanvasDim: Int
    ): Bitmap {
        require(uris.isNotEmpty()) { "Select at least 1 image to merge." }

        val bitmaps = uris.map { BitmapUtils.decodeOrientedBitmap(context, it, maxDimension = 1600) }
        try {
            val spacing = config.spacingPx.coerceIn(0, 120)
            val border = config.borderWidthPx.coerceIn(0, 40)

            val (cols, rows) = when (config.layoutMode) {
                MergeLayoutMode.HORIZONTAL_2 -> min(2, bitmaps.size) to 1
                MergeLayoutMode.HORIZONTAL_3 -> min(3, bitmaps.size) to 1
                MergeLayoutMode.HORIZONTAL_ALL -> bitmaps.size to 1
                MergeLayoutMode.VERTICAL_ALL -> 1 to bitmaps.size
                MergeLayoutMode.GRID_2X2 -> 2 to ceil(bitmaps.size / 2.0).toInt().coerceAtMost(2)
                MergeLayoutMode.GRID_3X3 -> 3 to ceil(bitmaps.size / 3.0).toInt().coerceAtMost(3)
                MergeLayoutMode.CUSTOM_GRID -> {
                    val c = config.customCols.coerceIn(1, 6)
                    val r = max(config.customRows.coerceIn(1, 6), ceil(bitmaps.size.toDouble() / c).toInt())
                    c to r
                }
            }

            val cellW = (maxCanvasDim - spacing * (cols + 1)) / cols
            val cellH = when (config.layoutMode) {
                MergeLayoutMode.HORIZONTAL_2, MergeLayoutMode.HORIZONTAL_3, MergeLayoutMode.HORIZONTAL_ALL ->
                    ((cellW * 1.25f).roundToInt()).coerceAtMost(maxCanvasDim)
                MergeLayoutMode.VERTICAL_ALL ->
                    ((cellW * 0.72f).roundToInt()).coerceAtMost(maxCanvasDim / max(1, rows.coerceAtMost(3)))
                else -> cellW
            }.coerceAtLeast(120)

            val totalW = cols * cellW + (cols + 1) * spacing
            val totalH = rows * cellH + (rows + 1) * spacing

            // Scale down proportionally if canvas exceeds maxCanvasDim
            val downScale = if (max(totalW, totalH) > maxCanvasDim) {
                maxCanvasDim.toFloat() / max(totalW, totalH).toFloat()
            } else 1f

            val finalW = (totalW * downScale).roundToInt().coerceAtLeast(100)
            val finalH = (totalH * downScale).roundToInt().coerceAtLeast(100)
            val sCellW = cellW * downScale
            val sCellH = cellH * downScale
            val sSpace = spacing * downScale
            val sBorder = border * downScale

            val out = Bitmap.createBitmap(finalW, finalH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawColor(config.backgroundColor)

            val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = config.borderColor
                style = Paint.Style.STROKE
                strokeWidth = sBorder
            }

            val maxSlots = cols * rows
            bitmaps.take(maxSlots).forEachIndexed { idx, bmp ->
                val r = idx / cols
                val c = idx % cols
                val left = sSpace + c * (sCellW + sSpace)
                val top = sSpace + r * (sCellH + sSpace)
                val cellRect = RectF(left, top, left + sCellW, top + sCellH)

                val destRect = if (config.maintainAspectRatio) {
                    val scale = min(sCellW / bmp.width, sCellH / bmp.height)
                    val dw = bmp.width * scale
                    val dh = bmp.height * scale
                    val dx = left + (sCellW - dw) / 2f
                    val dy = top + (sCellH - dh) / 2f
                    RectF(dx, dy, dx + dw, dy + dh)
                } else {
                    cellRect
                }

                canvas.drawBitmap(bmp, null, destRect, imgPaint)
                if (sBorder > 0.5f) {
                    canvas.drawRect(destRect, borderPaint)
                }
            }
            return out
        } finally {
            bitmaps.forEach { if (!it.isRecycled) it.recycle() }
        }
    }
}
