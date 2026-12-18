package com.example.domain.engine

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.example.core.model.CompressionConfig
import com.example.core.model.CompressionResult
import com.example.core.model.ImageFormatOption
import com.example.data.local.DocuPixFileStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileOutputStream
import kotlin.math.roundToInt

class ImageCompressionEngine(
    private val context: Context,
    private val fileStorage: DocuPixFileStorage
) {
    suspend fun compressToTargetSize(
        uri: Uri,
        config: CompressionConfig,
        outputPrefix: String = "DocuPix",
        folderName: String = "Exports",
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): CompressionResult = withContext(Dispatchers.Default) {
        onProgress(0.05f, "Reading image metadata...")
        val sourceName = fileStorage.getDisplayName(uri)
        val originalBytes = fileStorage.getFileSize(uri).coerceAtLeast(1L)
        val meta = BitmapUtils.readImageMetadata(context, uri)
        val decoded = BitmapUtils.decodeOrientedBitmap(context, uri, maxDimension = 4096)

        var workingBitmap = decoded
        var bestBytes: ByteArray? = null
        var bestQuality = 92
        var bestW = workingBitmap.width
        var bestH = workingBitmap.height

        try {
            val targetBytes = config.targetBytes.coerceAtLeast(2048L)

            if (!config.outputFormat.supportsLossyQuality) {
                onProgress(0.45f, "Optimizing lossless ${config.outputFormat.name}...")
                val encoded = BitmapUtils.encodeBitmapToBytes(
                    workingBitmap,
                    config.outputFormat,
                    100,
                    config.backgroundColorForOpaque
                )
                bestBytes = encoded
                bestQuality = 100
                bestW = workingBitmap.width
                bestH = workingBitmap.height

                // If user asked for dimension reduction and lossless still exceeds target
                if (encoded.size > targetBytes && config.allowDimensionReduction) {
                    var scale = 0.85f
                    while (scale >= 0.25f) {
                        val nw = (decoded.width * scale).roundToInt().coerceAtLeast(120)
                        val nh = (decoded.height * scale).roundToInt().coerceAtLeast(120)
                        val scaled = BitmapUtils.scaleBicubic(decoded, nw, nh)
                        val candidate = BitmapUtils.encodeBitmapToBytes(
                            scaled,
                            config.outputFormat,
                            100,
                            config.backgroundColorForOpaque
                        )
                        bestBytes = candidate
                        bestW = nw
                        bestH = nh
                        scaled.recycle()
                        if (candidate.size <= targetBytes) break
                        scale -= 0.12f
                    }
                }
            } else {
                onProgress(0.20f, "Running binary-search quality optimization...")
                val initialSearch = binarySearchQuality(
                    bitmap = workingBitmap,
                    format = config.outputFormat,
                    targetBytes = targetBytes,
                    minQuality = config.minAcceptableQuality,
                    maxQuality = 98,
                    bgColor = config.backgroundColorForOpaque
                )
                bestBytes = initialSearch.bytes
                bestQuality = initialSearch.quality
                bestW = workingBitmap.width
                bestH = workingBitmap.height

                // If minimum acceptable quality still exceeds target, step down dimensions if allowed
                if ((bestBytes?.size ?: Int.MAX_VALUE) > targetBytes && config.allowDimensionReduction) {
                    var scale = 0.85f
                    var step = 0
                    while ((bestBytes?.size ?: Int.MAX_VALUE) > targetBytes && scale >= 0.18f && step < 8) {
                        step++
                        onProgress(
                            (0.35f + step * 0.07f).coerceAtMost(0.88f),
                            "Scaling dimensions (${(scale * 100).roundToInt()}%) & optimizing..."
                        )
                        val nw = (decoded.width * scale).roundToInt().coerceAtLeast(120)
                        val nh = (decoded.height * scale).roundToInt().coerceAtLeast(120)
                        if (workingBitmap !== decoded) workingBitmap.recycle()
                        workingBitmap = BitmapUtils.scaleBilinear(decoded, nw, nh)

                        val search = binarySearchQuality(
                            bitmap = workingBitmap,
                            format = config.outputFormat,
                            targetBytes = targetBytes,
                            minQuality = config.minAcceptableQuality,
                            maxQuality = 95,
                            bgColor = config.backgroundColorForOpaque
                        )
                        bestBytes = search.bytes
                        bestQuality = search.quality
                        bestW = workingBitmap.width
                        bestH = workingBitmap.height

                        if (bestBytes.size <= targetBytes) break
                        scale *= 0.82f
                    }
                }
            }

            onProgress(0.92f, "Writing output & preserving EXIF...")
            val finalBytes = bestBytes ?: throw IllegalStateException("Compression produced empty output.")
            val outFile = fileStorage.buildOutputFile(
                prefix = outputPrefix,
                tag = "compressed_${sourceName.substringBeforeLast('.')}",
                extension = config.outputFormat.extension,
                folderName = folderName
            )
            FileOutputStream(outFile).use { it.write(finalBytes) }

            if (config.preserveExif && config.outputFormat == ImageFormatOption.JPEG) {
                BitmapUtils.copySafeExifTags(context, uri, outFile)
            }

            val finalFileSize = outFile.length()
            val achieved = finalFileSize <= targetBytes
            val note = when {
                achieved -> null
                !config.outputFormat.supportsLossyQuality ->
                    "${config.outputFormat.name} is lossless; switch to JPEG or WEBP to reach small KB targets."
                !config.allowDimensionReduction ->
                    "Target size unreachable at original resolution without falling below quality ${config.minAcceptableQuality}%. Enable dimension scaling to reduce further."
                else ->
                    "Closest achievable size delivered (${finalFileSize / 1024} KB) at minimum safe quality and ${bestW}×${bestH}px."
            }

            onProgress(1.0f, "Compression complete")
            CompressionResult(
                sourceUri = uri,
                outputPath = outFile.absolutePath,
                fileName = outFile.name,
                originalBytes = originalBytes,
                compressedBytes = finalFileSize,
                originalWidth = meta.width.coerceAtLeast(decoded.width),
                originalHeight = meta.height.coerceAtLeast(decoded.height),
                finalWidth = bestW,
                finalHeight = bestH,
                finalQuality = bestQuality,
                targetBytes = targetBytes,
                targetAchieved = achieved,
                limitationNote = note
            )
        } finally {
            if (workingBitmap !== decoded && !workingBitmap.isRecycled) workingBitmap.recycle()
            if (!decoded.isRecycled) decoded.recycle()
        }
    }

    private data class SearchOutcome(val bytes: ByteArray, val quality: Int)

    private fun binarySearchQuality(
        bitmap: Bitmap,
        format: ImageFormatOption,
        targetBytes: Long,
        minQuality: Int,
        maxQuality: Int,
        bgColor: Int
    ): SearchOutcome {
        var low = minQuality.coerceIn(5, 95)
        var high = maxQuality.coerceIn(low, 100)

        var bestFitBytes: ByteArray? = null
        var bestFitQuality = low

        var smallestBytes: ByteArray? = null
        var smallestQuality = low

        // Check max quality first — maybe image is already under target
        val maxBytes = BitmapUtils.encodeBitmapToBytes(bitmap, format, high, bgColor)
        if (maxBytes.size <= targetBytes) {
            return SearchOutcome(maxBytes, high)
        }

        while (low <= high) {
            val mid = (low + high) / 2
            val candidate = BitmapUtils.encodeBitmapToBytes(bitmap, format, mid, bgColor)
            if (smallestBytes == null || candidate.size < smallestBytes.size) {
                smallestBytes = candidate
                smallestQuality = mid
            }
            if (candidate.size <= targetBytes) {
                bestFitBytes = candidate
                bestFitQuality = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }

        return if (bestFitBytes != null) {
            SearchOutcome(bestFitBytes, bestFitQuality)
        } else {
            SearchOutcome(smallestBytes ?: maxBytes, smallestQuality)
        }
    }
}
