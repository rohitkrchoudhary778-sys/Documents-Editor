package com.example.core.model

import android.graphics.Color

enum class ResizeMode(val label: String) {
    BY_DIMENSIONS("Custom W × H"),
    BY_WIDTH("By Width"),
    BY_HEIGHT("By Height"),
    BY_PERCENTAGE("Percentage"),
    BY_PRINT_SIZE("Print Size (mm)")
}

enum class InterpolationMethod(val label: String) {
    BILINEAR("Bilinear (Fast)"),
    BICUBIC("Bicubic (High Sharpness)")
}

data class ResizePreset(
    val label: String,
    val width: Int,
    val height: Int
)

val DEFAULT_RESIZE_PRESETS = listOf(
    ResizePreset("100 × 100", 100, 100),
    ResizePreset("200 × 200", 200, 200),
    ResizePreset("300 × 300", 300, 300),
    ResizePreset("600 × 600", 600, 600),
    ResizePreset("1024 × 1024", 1024, 1024)
)

data class ResizeConfig(
    val mode: ResizeMode = ResizeMode.BY_DIMENSIONS,
    val targetWidth: Int = 1024,
    val targetHeight: Int = 1024,
    val percentage: Float = 50f,
    val printWidthMm: Float = 100f,
    val printHeightMm: Float = 150f,
    val dpi: Int = 300,
    val maintainAspectRatio: Boolean = true,
    val interpolation: InterpolationMethod = InterpolationMethod.BICUBIC,
    val outputFormat: ImageFormatOption = ImageFormatOption.JPEG,
    val quality: Int = 92
)

enum class ImageFilter(val label: String) {
    NONE("Original"),
    BLACK_AND_WHITE("B & W"),
    GRAYSCALE("Grayscale"),
    SEPIA("Sepia"),
    VINTAGE("Vintage"),
    WARM("Warm"),
    COOL("Cool"),
    BLUR("Soft Blur"),
    SHARPEN("Crisp Sharpen"),
    VIGNETTE("Vignette")
}

data class ImageAdjustments(
    val brightness: Float = 0f,      // -100..100
    val contrast: Float = 1f,        // 0.2..2.0
    val saturation: Float = 1f,      // 0..2.0
    val exposure: Float = 0f,        // -1.0..1.0
    val temperature: Float = 0f,     // -50..50
    val sharpness: Float = 0f,       // 0..1.0
    val highlights: Float = 0f,      // -50..50
    val shadows: Float = 0f,         // -50..50
    val gamma: Float = 1f            // 0.5..2.0
)

enum class EditorShapeType(val label: String) {
    RECTANGLE("Rectangle"),
    CIRCLE("Circle"),
    LINE("Line")
}

sealed class EditorOverlay {
    data class TextOverlay(
        val id: String,
        val text: String,
        val xNorm: Float,
        val yNorm: Float,
        val fontSizeSp: Float = 28f,
        val color: Int = Color.WHITE
    ) : EditorOverlay()

    data class ShapeOverlay(
        val id: String,
        val shapeType: EditorShapeType,
        val startXNorm: Float,
        val startYNorm: Float,
        val endXNorm: Float,
        val endYNorm: Float,
        val color: Int = Color.RED,
        val strokeWidthDp: Float = 4f
    ) : EditorOverlay()

    data class DrawStroke(
        val id: String,
        val pointsNorm: List<Pair<Float, Float>>,
        val color: Int = Color.YELLOW,
        val strokeWidthDp: Float = 6f
    ) : EditorOverlay()
}

data class CropRectNorm(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f
)

data class ImageEditState(
    val rotation90Count: Int = 0,
    val straightenDegrees: Float = 0f,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val perspectiveSkewX: Float = 0f, // -0.25..0.25 trapezoid correction
    val perspectiveSkewY: Float = 0f,
    val cropRect: CropRectNorm = CropRectNorm(),
    val filter: ImageFilter = ImageFilter.NONE,
    val adjustments: ImageAdjustments = ImageAdjustments(),
    val borderWidthPx: Int = 0,
    val borderColor: Int = Color.WHITE,
    val watermarkText: String = "",
    val overlays: List<EditorOverlay> = emptyList()
)

enum class MergeLayoutMode(val label: String) {
    HORIZONTAL_2("2 Side-by-Side"),
    HORIZONTAL_3("3 Horizontal"),
    HORIZONTAL_ALL("All Horizontal"),
    VERTICAL_ALL("Vertical Strip"),
    GRID_2X2("2 × 2 Grid"),
    GRID_3X3("3 × 3 Grid"),
    CUSTOM_GRID("Custom Grid")
}

data class ImageMergeConfig(
    val layoutMode: MergeLayoutMode = MergeLayoutMode.GRID_2X2,
    val customRows: Int = 2,
    val customCols: Int = 2,
    val spacingPx: Int = 16,
    val borderWidthPx: Int = 4,
    val borderColor: Int = Color.WHITE,
    val backgroundColor: Int = Color.parseColor("#F1F5F9"),
    val maintainAspectRatio: Boolean = true,
    val outputFormat: ImageFormatOption = ImageFormatOption.JPEG,
    val quality: Int = 92
)
