package com.example.core.model

enum class DocConversionType(
    val title: String,
    val inputExtensions: List<String>,
    val outputExtension: String,
    val inputMimeTypes: Array<String>
) {
    DOCX_TO_PDF(
        title = "Word (DOCX) → PDF",
        inputExtensions = listOf("docx", "doc"),
        outputExtension = "pdf",
        inputMimeTypes = arrayOf(
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/msword"
        )
    ),
    XLSX_TO_PDF(
        title = "Excel (XLSX) → PDF",
        inputExtensions = listOf("xlsx", "xls"),
        outputExtension = "pdf",
        inputMimeTypes = arrayOf(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "application/vnd.ms-excel"
        )
    ),
    PPTX_TO_PDF(
        title = "PowerPoint (PPTX) → PDF",
        inputExtensions = listOf("pptx", "ppt"),
        outputExtension = "pdf",
        inputMimeTypes = arrayOf(
            "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            "application/vnd.ms-powerpoint"
        )
    ),
    PDF_TO_DOCX(
        title = "PDF → Word (DOCX)",
        inputExtensions = listOf("pdf"),
        outputExtension = "docx",
        inputMimeTypes = arrayOf("application/pdf")
    ),
    PDF_TO_XLSX(
        title = "PDF → Excel (XLSX)",
        inputExtensions = listOf("pdf"),
        outputExtension = "xlsx",
        inputMimeTypes = arrayOf("application/pdf")
    ),
    PDF_TO_PPTX(
        title = "PDF → PowerPoint (PPTX)",
        inputExtensions = listOf("pdf"),
        outputExtension = "pptx",
        inputMimeTypes = arrayOf("application/pdf")
    ),
    TEXT_TO_PDF(
        title = "Text (TXT) → PDF",
        inputExtensions = listOf("txt", "md", "csv", "log"),
        outputExtension = "pdf",
        inputMimeTypes = arrayOf("text/plain", "text/csv", "text/markdown")
    ),
    HTML_TO_PDF(
        title = "HTML → PDF",
        inputExtensions = listOf("html", "htm"),
        outputExtension = "pdf",
        inputMimeTypes = arrayOf("text/html", "application/xhtml+xml")
    )
}

data class DocConversionReport(
    val outputPath: String,
    val fileName: String,
    val conversionType: DocConversionType,
    val pageCountOrSheets: Int,
    val usedOfflineOcr: Boolean = false,
    val scannedPdfDetected: Boolean = false,
    val limitationNote: String? = null
)
