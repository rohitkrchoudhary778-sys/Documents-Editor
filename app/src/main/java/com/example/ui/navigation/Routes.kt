package com.example.ui.navigation

import com.example.core.model.DocConversionType
import com.example.core.model.ToolId
import kotlinx.serialization.Serializable

@Serializable object HomeRoute
@Serializable object ToolsHubRoute
@Serializable object BatchQueueRoute
@Serializable object FileManagerRoute
@Serializable object SettingsRoute

@Serializable object ImageCompressorRoute
@Serializable object ImageResizerRoute
@Serializable object ImageConverterRoute
@Serializable object PassportStudioRoute
@Serializable object ImageEditorRoute
@Serializable object ImageMergerRoute

@Serializable object PdfMergerRoute
@Serializable object PdfSplitterRoute
@Serializable object PdfCompressorRoute
@Serializable object PdfToImageRoute
@Serializable object ImageToPdfRoute
@Serializable object PdfPageManagerRoute
@Serializable object PdfProtectionRoute
@Serializable object PdfEditorRoute

@Serializable data class DocumentConverterRoute(val initialTypeName: String = DocConversionType.DOCX_TO_PDF.name)

fun ToolId.toRoute(): Any = when (this) {
    ToolId.COMPRESS_IMAGE -> ImageCompressorRoute
    ToolId.RESIZE_IMAGE -> ImageResizerRoute
    ToolId.CONVERT_IMAGE -> ImageConverterRoute
    ToolId.PASSPORT_PHOTO -> PassportStudioRoute
    ToolId.IMAGE_TO_PDF -> ImageToPdfRoute
    ToolId.PDF_TO_IMAGE -> PdfToImageRoute
    ToolId.MERGE_PDF -> PdfMergerRoute
    ToolId.MERGE_IMAGES -> ImageMergerRoute
    ToolId.WORD_TO_PDF -> DocumentConverterRoute(DocConversionType.DOCX_TO_PDF.name)
    ToolId.EXCEL_TO_PDF -> DocumentConverterRoute(DocConversionType.XLSX_TO_PDF.name)
    ToolId.PDF_EDITOR -> PdfEditorRoute
    ToolId.IMAGE_EDITOR -> ImageEditorRoute
    ToolId.SPLIT_PDF -> PdfSplitterRoute
    ToolId.COMPRESS_PDF -> PdfCompressorRoute
    ToolId.PDF_PAGE_MANAGER -> PdfPageManagerRoute
    ToolId.PDF_PROTECTION -> PdfProtectionRoute
    ToolId.DOCUMENT_CONVERTER -> DocumentConverterRoute(DocConversionType.DOCX_TO_PDF.name)
    ToolId.BATCH_QUEUE -> BatchQueueRoute
    ToolId.FILE_MANAGER -> FileManagerRoute
}
