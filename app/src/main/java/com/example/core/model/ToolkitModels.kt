package com.example.core.model

sealed class AppResult<out T> {
    data object Idle : AppResult<Nothing>()
    data class Loading(val progress: Float = 0f, val statusMessage: String = "") : AppResult<Nothing>()
    data class Success<T>(val data: T) : AppResult<T>()
    data class Error(val message: String, val throwable: Throwable? = null) : AppResult<Nothing>()
}

enum class ToolCategory(val title: String, val subtitle: String) {
    IMAGE_TOOLS("Image Studio", "Compress, resize, convert, edit & merge"),
    PDF_TOOLS("PDF Suite", "Merge, split, compress, manage, protect & edit"),
    DOCUMENT_CONVERTER("Doc Converter", "Word, Excel, PowerPoint, HTML, Text & PDF"),
    PASSPORT_STUDIO("Passport Studio", "Biometric framing, background & print sheets"),
    FILE_MANAGER("File Vault", "Organize, rename, share, batch queue & stats")
}

enum class ToolId(
    val title: String,
    val shortTitle: String,
    val description: String,
    val category: ToolCategory
) {
    COMPRESS_IMAGE(
        title = "Compress Image",
        shortTitle = "Compress",
        description = "Target exact KB/MB file size with binary-search precision",
        category = ToolCategory.IMAGE_TOOLS
    ),
    RESIZE_IMAGE(
        title = "Resize Image",
        shortTitle = "Resize",
        description = "Scale by pixels, percentage, aspect ratio or print size",
        category = ToolCategory.IMAGE_TOOLS
    ),
    CONVERT_IMAGE(
        title = "Convert Image",
        shortTitle = "Convert",
        description = "Convert JPEG, PNG, WEBP & BMP with alpha handling",
        category = ToolCategory.IMAGE_TOOLS
    ),
    PASSPORT_PHOTO(
        title = "Passport Photo",
        shortTitle = "Passport",
        description = "ID crop, background replacement & multi-copy A4 sheets",
        category = ToolCategory.PASSPORT_STUDIO
    ),
    IMAGE_TO_PDF(
        title = "Image to PDF",
        shortTitle = "Img → PDF",
        description = "Combine multiple photos into sized, margined PDF pages",
        category = ToolCategory.PDF_TOOLS
    ),
    PDF_TO_IMAGE(
        title = "PDF to Image",
        shortTitle = "PDF → Img",
        description = "Export individual or all PDF pages to JPEG/PNG",
        category = ToolCategory.PDF_TOOLS
    ),
    MERGE_PDF(
        title = "Merge PDF",
        shortTitle = "Merge PDF",
        description = "Reorder and join multiple PDF documents cleanly",
        category = ToolCategory.PDF_TOOLS
    ),
    MERGE_IMAGES(
        title = "Merge Images",
        shortTitle = "Collage",
        description = "Horizontal, vertical strips & custom grid collages",
        category = ToolCategory.IMAGE_TOOLS
    ),
    WORD_TO_PDF(
        title = "Word to PDF",
        shortTitle = "Word → PDF",
        description = "Convert DOCX, HTML & Text documents to crisp PDF",
        category = ToolCategory.DOCUMENT_CONVERTER
    ),
    EXCEL_TO_PDF(
        title = "Excel to PDF",
        shortTitle = "Excel → PDF",
        description = "Render XLSX spreadsheets into paginated PDF tables",
        category = ToolCategory.DOCUMENT_CONVERTER
    ),
    PDF_EDITOR(
        title = "PDF Editor",
        shortTitle = "PDF Editor",
        description = "Annotate, sign, draw, watermark, text & fill forms",
        category = ToolCategory.PDF_TOOLS
    ),
    IMAGE_EDITOR(
        title = "Image Editor",
        shortTitle = "Img Editor",
        description = "Crop, adjust, filter, draw, text, borders & watermarks",
        category = ToolCategory.IMAGE_TOOLS
    ),
    SPLIT_PDF(
        title = "Split PDF",
        shortTitle = "Split PDF",
        description = "Extract page ranges, individual pages or fixed chunks",
        category = ToolCategory.PDF_TOOLS
    ),
    COMPRESS_PDF(
        title = "Compress PDF",
        shortTitle = "Shrink PDF",
        description = "Optimize embedded images & strip redundant metadata",
        category = ToolCategory.PDF_TOOLS
    ),
    PDF_PAGE_MANAGER(
        title = "PDF Page Manager",
        shortTitle = "Pages",
        description = "Rotate, reorder, duplicate, delete & insert blank pages",
        category = ToolCategory.PDF_TOOLS
    ),
    PDF_PROTECTION(
        title = "PDF Protection",
        shortTitle = "Protect",
        description = "Encrypt with password, permissions & authorized unlock",
        category = ToolCategory.PDF_TOOLS
    ),
    DOCUMENT_CONVERTER(
        title = "Document Converter",
        shortTitle = "Converters",
        description = "DOCX, XLSX, PPTX, PDF (with Offline OCR), HTML & TXT",
        category = ToolCategory.DOCUMENT_CONVERTER
    ),
    BATCH_QUEUE(
        title = "Batch Studio",
        shortTitle = "Batch",
        description = "Process dozens of images or documents in background",
        category = ToolCategory.FILE_MANAGER
    ),
    FILE_MANAGER(
        title = "File Vault",
        shortTitle = "Files",
        description = "Browse, rename, organize folders, share & view stats",
        category = ToolCategory.FILE_MANAGER
    )
}
