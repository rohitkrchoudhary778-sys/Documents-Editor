package com.example.core.model

import android.graphics.Color
import android.net.Uri

enum class PdfSplitMode(val label: String) {
    ALL_PAGES("Split Every Page"),
    PAGE_RANGES("Custom Ranges (e.g. 1-3, 5)"),
    EXTRACT_SELECTED("Extract Selected Pages"),
    EVERY_N_PAGES("Every N Pages")
}

enum class PdfPageSizeOption(val label: String, val widthPt: Float, val heightPt: Float) {
    A4("A4 (595 × 842 pt)", 595f, 842f),
    LETTER("Letter (612 × 792 pt)", 612f, 792f),
    LEGAL("Legal (612 × 1008 pt)", 612f, 1008f),
    FIT_IMAGE("Fit to Image Size", 0f, 0f)
}

enum class PdfImageFitMode(val label: String) {
    CONTAIN("Fit Inside Margins"),
    COVER("Fill Page"),
    CENTER_ORIGINAL("Center Original")
}

data class ImageToPdfConfig(
    val pageSize: PdfPageSizeOption = PdfPageSizeOption.A4,
    val landscape: Boolean = false,
    val marginPt: Float = 24f,
    val fitMode: PdfImageFitMode = PdfImageFitMode.CONTAIN,
    val jpegQuality: Int = 88
)

data class PdfSecurityInfo(
    val fileName: String,
    val pageCount: Int,
    val isEncrypted: Boolean,
    val canPrint: Boolean,
    val canModify: Boolean,
    val canExtractContent: Boolean,
    val canFillForms: Boolean
)

data class PdfCompressionConfig(
    val imageQuality: Int = 60,
    val maxImageDpi: Int = 150,
    val stripMetadata: Boolean = true
)

data class PdfCompressionResult(
    val outputPath: String,
    val fileName: String,
    val originalBytes: Long,
    val compressedBytes: Long,
    val pageCount: Int,
    val recompressedImageCount: Int
)

enum class PdfEditorToolMode(val label: String) {
    PAN_VIEW("View / Pan"),
    ADD_TEXT("Add Text"),
    TEXT_BOX("Text Box"),
    HIGHLIGHT("Highlight"),
    UNDERLINE("Underline"),
    STRIKETHROUGH("Strike"),
    FREEHAND("Draw"),
    STICKY_NOTE("Note"),
    SHAPE_RECT("Rect"),
    SHAPE_ARROW("Arrow"),
    SHAPE_LINE("Line"),
    SIGNATURE("Signature"),
    INSERT_IMAGE("Image")
}

enum class TextAlignOption(val label: String) {
    LEFT("Left"),
    CENTER("Center"),
    RIGHT("Right")
}

sealed class PdfOverlayElement {
    abstract val id: String
    abstract val pageIndex: Int

    data class TextItem(
        override val id: String,
        override val pageIndex: Int,
        val text: String,
        val xNorm: Float,
        val yNorm: Float,
        val fontSizePt: Float = 14f,
        val color: Int = Color.BLACK,
        val isBold: Boolean = false,
        val isItalic: Boolean = false,
        val isUnderline: Boolean = false,
        val align: TextAlignOption = TextAlignOption.LEFT,
        val isBoxed: Boolean = false,
        val boxFillColor: Int = Color.argb(220, 255, 252, 230)
    ) : PdfOverlayElement()

    data class MarkupItem(
        override val id: String,
        override val pageIndex: Int,
        val mode: PdfEditorToolMode, // HIGHLIGHT, UNDERLINE, STRIKETHROUGH
        val startXNorm: Float,
        val startYNorm: Float,
        val endXNorm: Float,
        val endYNorm: Float,
        val color: Int = Color.argb(110, 255, 235, 59)
    ) : PdfOverlayElement()

    data class FreehandItem(
        override val id: String,
        override val pageIndex: Int,
        val pointsNorm: List<Pair<Float, Float>>,
        val color: Int = Color.BLUE,
        val strokeWidthPt: Float = 2.5f
    ) : PdfOverlayElement()

    data class StickyNoteItem(
        override val id: String,
        override val pageIndex: Int,
        val xNorm: Float,
        val yNorm: Float,
        val comment: String
    ) : PdfOverlayElement()

    data class ShapeItem(
        override val id: String,
        override val pageIndex: Int,
        val mode: PdfEditorToolMode, // SHAPE_RECT, SHAPE_ARROW, SHAPE_LINE
        val startXNorm: Float,
        val startYNorm: Float,
        val endXNorm: Float,
        val endYNorm: Float,
        val color: Int = Color.RED,
        val strokeWidthPt: Float = 2f
    ) : PdfOverlayElement()

    data class ImageStampItem(
        override val id: String,
        override val pageIndex: Int,
        val imagePath: String,
        val xNorm: Float,
        val yNorm: Float,
        val widthNorm: Float = 0.28f,
        val heightNorm: Float = 0.14f,
        val isSignature: Boolean = false
    ) : PdfOverlayElement()
}

data class PdfDocumentEdits(
    val overlays: List<PdfOverlayElement> = emptyList(),
    val watermarkText: String = "",
    val addPageNumbers: Boolean = false,
    val headerText: String = "",
    val footerText: String = "",
    val addDateTimeStamp: Boolean = false,
    val formValues: Map<String, String> = emptyMap(),
    val checkboxValues: Map<String, Boolean> = emptyMap()
)

data class PdfFormFieldInfo(
    val fullyQualifiedName: String,
    val isCheckbox: Boolean,
    val currentValue: String,
    val isChecked: Boolean
)

data class PdfPageItem(
    val originalPageIndex: Int,
    val rotationAdded: Int = 0,
    val isBlankInserted: Boolean = false,
    val sourceUri: Uri? = null
)
