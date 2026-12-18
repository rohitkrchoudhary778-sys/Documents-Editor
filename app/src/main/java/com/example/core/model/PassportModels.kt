package com.example.core.model

import android.graphics.Color
import kotlin.math.roundToInt

data class PassportPreset(
    val id: String,
    val name: String,
    val widthMm: Float,
    val heightMm: Float,
    val note: String,
    val isCustom: Boolean = false
) {
    fun widthPx(dpi: Int): Int = ((widthMm / 25.4f) * dpi).roundToInt().coerceAtLeast(50)
    fun heightPx(dpi: Int): Int = ((heightMm / 25.4f) * dpi).roundToInt().coerceAtLeast(50)
}

val BUILTIN_PASSPORT_PRESETS = listOf(
    PassportPreset(
        id = "india_35x45",
        name = "India Passport (35 × 45 mm)",
        widthMm = 35f,
        heightMm = 45f,
        note = "Configurable standard 35×45 mm. Verify portal rules before submission."
    ),
    PassportPreset(
        id = "us_2x2",
        name = "2 × 2 inch (51 × 51 mm)",
        widthMm = 50.8f,
        heightMm = 50.8f,
        note = "Configurable 2×2 in square. Verify official portal rules."
    ),
    PassportPreset(
        id = "square_35x35",
        name = "35 × 35 mm Photo",
        widthMm = 35f,
        heightMm = 35f,
        note = "Common visa / ID application square format."
    ),
    PassportPreset(
        id = "schengen_35x45",
        name = "Schengen / UK (35 × 45 mm)",
        widthMm = 35f,
        heightMm = 45f,
        note = "Standard 35×45 mm framing."
    )
)

enum class PaperSizePreset(val label: String, val widthMm: Float, val heightMm: Float) {
    A4("A4 (210 × 297 mm)", 210f, 297f),
    LETTER("Letter (216 × 279 mm)", 215.9f, 279.4f),
    PHOTO_4X6("4 × 6 in (102 × 152 mm)", 101.6f, 152.4f),
    PHOTO_5X7("5 × 7 in (127 × 178 mm)", 127f, 177.8f)
}

data class PassportEditParams(
    val preset: PassportPreset = BUILTIN_PASSPORT_PRESETS.first(),
    val dpi: Int = 300,
    val zoom: Float = 1.0f,
    val panXNorm: Float = 0f,
    val panYNorm: Float = 0f,
    val rotationDegrees: Float = 0f,
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val replaceBackground: Boolean = false,
    val backgroundColor: Int = Color.WHITE,
    val backgroundTolerance: Float = 0.22f,
    val outputFormat: ImageFormatOption = ImageFormatOption.JPEG,
    val targetMaxBytes: Long? = null
)

data class PassportSheetConfig(
    val paperSize: PaperSizePreset = PaperSizePreset.A4,
    val copiesCount: Int = 8,
    val horizontalSpacingMm: Float = 4f,
    val verticalSpacingMm: Float = 4f,
    val drawCutGuides: Boolean = true,
    val exportAsPdf: Boolean = true,
    val dpi: Int = 300
)
