package com.example.domain.engine

import android.content.Context
import android.graphics.Color
import android.net.Uri
import com.example.core.model.ImageFormatOption
import com.example.core.model.InterpolationMethod
import com.example.core.model.ResizeConfig
import com.example.core.model.ResizeMode
import com.example.data.local.DocuPixFileStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

data class ImageProcessOutcome(
    val outputFile: File,
    val originalBytes: Long,
    val outputBytes: Long,
    val width: Int,
    val height: Int
)

class ImageResizerAndConverterEngine(
    private val context: Context,
    private val fileStorage: DocuPixFileStorage
) {
    suspend fun resizeImage(
        uri: Uri,
        config: ResizeConfig,
        outputPrefix: String = "DocuPix",
        folderName: String = "Exports"
    ): ImageProcessOutcome = withContext(Dispatchers.Default) {
        val originalBytes = fileStorage.getFileSize(uri)
        val sourceName = fileStorage.getDisplayName(uri).substringBeforeLast('.')
        val decoded = BitmapUtils.decodeOrientedBitmap(context, uri, maxDimension = 6144)

        try {
            val srcW = decoded.width.coerceAtLeast(1)
            val srcH = decoded.height.coerceAtLeast(1)
            val aspect = srcW.toFloat() / srcH.toFloat()

            val (outW, outH) = when (config.mode) {
                ResizeMode.BY_DIMENSIONS -> {
                    if (config.maintainAspectRatio) {
                        val reqW = config.targetWidth.coerceAtLeast(1)
                        reqW to (reqW / aspect).roundToInt().coerceAtLeast(1)
                    } else {
                        config.targetWidth.coerceAtLeast(1) to config.targetHeight.coerceAtLeast(1)
                    }
                }
                ResizeMode.BY_WIDTH -> {
                    val w = config.targetWidth.coerceAtLeast(1)
                    val h = if (config.maintainAspectRatio) (w / aspect).roundToInt().coerceAtLeast(1)
                    else srcH
                    w to h
                }
                ResizeMode.BY_HEIGHT -> {
                    val h = config.targetHeight.coerceAtLeast(1)
                    val w = if (config.maintainAspectRatio) (h * aspect).roundToInt().coerceAtLeast(1)
                    else srcW
                    w to h
                }
                ResizeMode.BY_PERCENTAGE -> {
                    val factor = (config.percentage / 100f).coerceIn(0.05f, 4.0f)
                    (srcW * factor).roundToInt().coerceAtLeast(1) to
                        (srcH * factor).roundToInt().coerceAtLeast(1)
                }
                ResizeMode.BY_PRINT_SIZE -> {
                    val dpi = config.dpi.coerceIn(72, 600)
                    val w = ((config.printWidthMm / 25.4f) * dpi).roundToInt().coerceAtLeast(10)
                    val h = if (config.maintainAspectRatio) {
                        (w / aspect).roundToInt().coerceAtLeast(10)
                    } else {
                        ((config.printHeightMm / 25.4f) * dpi).roundToInt().coerceAtLeast(10)
                    }
                    w to h
                }
            }

            val scaled = when (config.interpolation) {
                InterpolationMethod.BILINEAR -> BitmapUtils.scaleBilinear(decoded, outW, outH)
                InterpolationMethod.BICUBIC -> BitmapUtils.scaleBicubic(decoded, outW, outH)
            }

            try {
                val outFile = fileStorage.buildOutputFile(
                    prefix = outputPrefix,
                    tag = "resized_${sourceName}_${outW}x$outH",
                    extension = config.outputFormat.extension,
                    folderName = folderName
                )
                BitmapUtils.writeBitmapToFile(
                    scaled,
                    outFile,
                    config.outputFormat,
                    config.quality,
                    Color.WHITE
                )
                if (config.outputFormat == ImageFormatOption.JPEG) {
                    BitmapUtils.copySafeExifTags(context, uri, outFile)
                }
                ImageProcessOutcome(
                    outputFile = outFile,
                    originalBytes = originalBytes,
                    outputBytes = outFile.length(),
                    width = outW,
                    height = outH
                )
            } finally {
                if (scaled !== decoded) scaled.recycle()
            }
        } finally {
            if (!decoded.isRecycled) decoded.recycle()
        }
    }

    suspend fun convertImageFormat(
        uri: Uri,
        targetFormat: ImageFormatOption,
        quality: Int = 92,
        opaqueBackgroundColor: Int = Color.WHITE,
        outputPrefix: String = "DocuPix",
        folderName: String = "Exports"
    ): ImageProcessOutcome = withContext(Dispatchers.Default) {
        val originalBytes = fileStorage.getFileSize(uri)
        val sourceName = fileStorage.getDisplayName(uri).substringBeforeLast('.')
        val decoded = BitmapUtils.decodeOrientedBitmap(context, uri, maxDimension = 6144)

        try {
            val outFile = fileStorage.buildOutputFile(
                prefix = outputPrefix,
                tag = "converted_$sourceName",
                extension = targetFormat.extension,
                folderName = folderName
            )
            BitmapUtils.writeBitmapToFile(
                decoded,
                outFile,
                targetFormat,
                quality,
                opaqueBackgroundColor
            )
            if (targetFormat == ImageFormatOption.JPEG) {
                BitmapUtils.copySafeExifTags(context, uri, outFile)
            }
            ImageProcessOutcome(
                outputFile = outFile,
                originalBytes = originalBytes,
                outputBytes = outFile.length(),
                width = decoded.width,
                height = decoded.height
            )
        } finally {
            if (!decoded.isRecycled) decoded.recycle()
        }
    }
}
