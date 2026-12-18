package com.example.core.model

import android.net.Uri

enum class SizeUnit(val label: String, val multiplierBytes: Long) {
    KB("KB", 1024L),
    MB("MB", 1024L * 1024L)
}

enum class CompressionPreset(val label: String, val targetBytes: Long) {
    KB_10("10 KB", 10L * 1024L),
    KB_20("20 KB", 20L * 1024L),
    KB_50("50 KB", 50L * 1024L),
    KB_100("100 KB", 100L * 1024L),
    KB_200("200 KB", 200L * 1024L),
    KB_500("500 KB", 500L * 1024L),
    MB_1("1 MB", 1024L * 1024L),
    MB_2("2 MB", 2L * 1024L * 1024L)
}

enum class ImageFormatOption(
    val extension: String,
    val mimeType: String,
    val supportsAlpha: Boolean,
    val supportsLossyQuality: Boolean
) {
    JPEG("jpg", "image/jpeg", supportsAlpha = false, supportsLossyQuality = true),
    PNG("png", "image/png", supportsAlpha = true, supportsLossyQuality = false),
    WEBP("webp", "image/webp", supportsAlpha = true, supportsLossyQuality = true),
    BMP("bmp", "image/bmp", supportsAlpha = false, supportsLossyQuality = false)
}

data class CompressionConfig(
    val targetBytes: Long,
    val outputFormat: ImageFormatOption = ImageFormatOption.JPEG,
    val allowDimensionReduction: Boolean = true,
    val minAcceptableQuality: Int = 15,
    val preserveExif: Boolean = true,
    val backgroundColorForOpaque: Int = android.graphics.Color.WHITE
)

data class CompressionResult(
    val sourceUri: Uri,
    val outputPath: String,
    val fileName: String,
    val originalBytes: Long,
    val compressedBytes: Long,
    val originalWidth: Int,
    val originalHeight: Int,
    val finalWidth: Int,
    val finalHeight: Int,
    val finalQuality: Int,
    val targetBytes: Long,
    val targetAchieved: Boolean,
    val limitationNote: String? = null
) {
    val savingsPercent: Float
        get() = if (originalBytes > 0) {
            ((originalBytes - compressedBytes).toFloat() / originalBytes.toFloat()) * 100f
        } else 0f
}
