package com.example.domain.engine

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import com.example.core.model.PdfDocumentEdits
import com.example.core.model.PdfEditorToolMode
import com.example.core.model.PdfFormFieldInfo
import com.example.core.model.PdfOverlayElement
import com.example.core.model.TextAlignOption
import com.example.data.local.DocuPixFileStorage
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationText
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDCheckBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class PdfEditorEngine(
    private val context: Context,
    private val fileStorage: DocuPixFileStorage
) {
    suspend fun inspectFormFields(uri: Uri): List<PdfFormFieldInfo> = withContext(Dispatchers.IO) {
        val tempFile = fileStorage.copyUriToTemp(uri, "pdf")
        try {
            PDDocument.load(tempFile).use { doc ->
                val form = doc.documentCatalog.acroForm ?: return@withContext emptyList()
                form.fieldTree.mapNotNull { field ->
                    when (field) {
                        is PDTextField -> PdfFormFieldInfo(
                            fullyQualifiedName = field.fullyQualifiedName ?: "Field",
                            isCheckbox = false,
                            currentValue = field.value ?: "",
                            isChecked = false
                        )
                        is PDCheckBox -> PdfFormFieldInfo(
                            fullyQualifiedName = field.fullyQualifiedName ?: "Checkbox",
                            isCheckbox = true,
                            currentValue = "",
                            isChecked = field.isChecked
                        )
                        else -> null
                    }
                }
            }
        } finally {
            tempFile.delete()
        }
    }

    suspend fun saveEditedPdf(
        uri: Uri,
        edits: PdfDocumentEdits,
        pageRotations: Map<Int, Int> = emptyMap(),
        deletedPages: Set<Int> = emptySet(),
        cropInsetNorm: Float = 0f,
        outputPrefix: String = "DocuPix",
        folderName: String = "Exports"
    ): File = withContext(Dispatchers.IO) {
        val tempFile = fileStorage.copyUriToTemp(uri, "pdf")
        val baseName = fileStorage.getDisplayName(uri).substringBeforeLast('.')
        try {
            val outFile = fileStorage.buildOutputFile(
                prefix = outputPrefix,
                tag = "edited_$baseName",
                extension = "pdf",
                folderName = folderName
            )
            PDDocument.load(tempFile).use { doc ->
                // 1. Apply AcroForm values if present
                doc.documentCatalog.acroForm?.let { acroForm ->
                    edits.formValues.forEach { (name, value) ->
                        val field = runCatching { acroForm.getField(name) }.getOrNull()
                        if (field is PDTextField) {
                            runCatching { field.value = value }
                        }
                    }
                    edits.checkboxValues.forEach { (name, checked) ->
                        val field = runCatching { acroForm.getField(name) }.getOrNull()
                        if (field is PDCheckBox) {
                            runCatching { if (checked) field.check() else field.unCheck() }
                        }
                    }
                }

                // 2. Apply overlay elements, watermarks, headers/footers, page numbers, crop, rotation
                val totalKeptPages = (0 until doc.numberOfPages).count { it !in deletedPages }.coerceAtLeast(1)
                var visiblePageNumber = 0

                for (pageIdx in 0 until doc.numberOfPages) {
                    if (pageIdx in deletedPages) continue
                    visiblePageNumber++
                    val page = doc.getPage(pageIdx)

                    pageRotations[pageIdx]?.let { added ->
                        if (added != 0) page.rotation = (page.rotation + added) % 360
                    }

                    if (cropInsetNorm > 0.005f) {
                        val box = page.cropBox ?: page.mediaBox
                        val dx = box.width * cropInsetNorm.coerceAtMost(0.25f)
                        val dy = box.height * cropInsetNorm.coerceAtMost(0.25f)
                        page.cropBox = PDRectangle(
                            box.lowerLeftX + dx,
                            box.lowerLeftY + dy,
                            box.width - 2 * dx,
                            box.height - 2 * dy
                        )
                    }

                    val box = page.cropBox ?: page.mediaBox
                    val pw = box.width
                    val ph = box.height
                    val pageOverlays = edits.overlays.filter { it.pageIndex == pageIdx }

                    if (pageOverlays.isNotEmpty() ||
                        edits.watermarkText.isNotBlank() ||
                        edits.addPageNumbers ||
                        edits.headerText.isNotBlank() ||
                        edits.footerText.isNotBlank() ||
                        edits.addDateTimeStamp
                    ) {
                        PDPageContentStream(
                            doc,
                            page,
                            PDPageContentStream.AppendMode.APPEND,
                            true,
                            true
                        ).use { cs ->
                            pageOverlays.forEach { item ->
                                drawOverlayElement(doc, page, cs, item, box)
                            }

                            if (edits.watermarkText.isNotBlank()) {
                                val gs = PDExtendedGraphicsState().apply { nonStrokingAlphaConstant = 0.25f }
                                cs.saveGraphicsState()
                                cs.setGraphicsStateParameters(gs)
                                cs.setNonStrokingColor(120, 120, 130)
                                cs.beginText()
                                cs.setFont(PDType1Font.HELVETICA_BOLD, max(24f, pw * 0.065f))
                                val matrix = com.tom_roush.pdfbox.util.Matrix.getRotateInstance(
                                    Math.toRadians(35.0),
                                    box.lowerLeftX + pw * 0.2f,
                                    box.lowerLeftY + ph * 0.35f
                                )
                                cs.setTextMatrix(matrix)
                                cs.showText(sanitizePdfText(edits.watermarkText))
                                cs.endText()
                                cs.restoreGraphicsState()
                            }

                            if (edits.headerText.isNotBlank()) {
                                drawMetaText(
                                    cs,
                                    edits.headerText,
                                    box.lowerLeftX + 36f,
                                    box.upperRightY - 24f,
                                    10f
                                )
                            }

                            if (edits.footerText.isNotBlank()) {
                                drawMetaText(
                                    cs,
                                    edits.footerText,
                                    box.lowerLeftX + 36f,
                                    box.lowerLeftY + 18f,
                                    10f
                                )
                            }

                            if (edits.addPageNumbers) {
                                drawMetaText(
                                    cs,
                                    "Page $visiblePageNumber of $totalKeptPages",
                                    box.upperRightX - 105f,
                                    box.lowerLeftY + 18f,
                                    10f
                                )
                            }

                            if (edits.addDateTimeStamp) {
                                val dt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
                                drawMetaText(
                                    cs,
                                    dt,
                                    box.upperRightX - 125f,
                                    box.upperRightY - 24f,
                                    9f
                                )
                            }
                        }
                    }
                }

                // Remove deleted pages in reverse order
                deletedPages.sortedDescending().forEach { idx ->
                    if (idx in 0 until doc.numberOfPages && doc.numberOfPages > 1) {
                        doc.removePage(idx)
                    }
                }

                doc.save(outFile)
            }
            outFile
        } finally {
            tempFile.delete()
        }
    }

    private fun drawOverlayElement(
        doc: PDDocument,
        page: PDPage,
        cs: PDPageContentStream,
        item: PdfOverlayElement,
        box: PDRectangle
    ) {
        val pw = box.width
        val ph = box.height
        val ox = box.lowerLeftX
        val oy = box.lowerLeftY

        when (item) {
            is PdfOverlayElement.TextItem -> {
                val safeText = sanitizePdfText(item.text)
                val font = when {
                    item.isBold && item.isItalic -> PDType1Font.HELVETICA_BOLD_OBLIQUE
                    item.isBold -> PDType1Font.HELVETICA_BOLD
                    item.isItalic -> PDType1Font.HELVETICA_OBLIQUE
                    else -> PDType1Font.HELVETICA
                }
                val textWidth = (font.getStringWidth(safeText) / 1000f) * item.fontSizePt
                val baseX = ox + item.xNorm * pw
                val drawX = when (item.align) {
                    TextAlignOption.LEFT -> baseX
                    TextAlignOption.CENTER -> baseX - textWidth / 2f
                    TextAlignOption.RIGHT -> baseX - textWidth
                }
                val drawY = oy + (1f - item.yNorm) * ph

                if (item.isBoxed) {
                    cs.setNonStrokingColor(
                        Color.red(item.boxFillColor),
                        Color.green(item.boxFillColor),
                        Color.blue(item.boxFillColor)
                    )
                    cs.addRect(drawX - 6f, drawY - 4f, textWidth + 12f, item.fontSizePt + 8f)
                    cs.fill()
                    cs.setStrokingColor(160, 160, 170)
                    cs.setLineWidth(0.8f)
                    cs.addRect(drawX - 6f, drawY - 4f, textWidth + 12f, item.fontSizePt + 8f)
                    cs.stroke()
                }

                cs.setNonStrokingColor(
                    Color.red(item.color),
                    Color.green(item.color),
                    Color.blue(item.color)
                )
                cs.beginText()
                cs.setFont(font, item.fontSizePt)
                cs.newLineAtOffset(drawX, drawY)
                cs.showText(safeText)
                cs.endText()

                if (item.isUnderline) {
                    cs.setStrokingColor(
                        Color.red(item.color),
                        Color.green(item.color),
                        Color.blue(item.color)
                    )
                    cs.setLineWidth(1f)
                    cs.moveTo(drawX, drawY - 2f)
                    cs.lineTo(drawX + textWidth, drawY - 2f)
                    cs.stroke()
                }
            }

            is PdfOverlayElement.MarkupItem -> {
                val x1 = ox + min(item.startXNorm, item.endXNorm) * pw
                val x2 = ox + max(item.startXNorm, item.endXNorm) * pw
                val y1 = oy + (1f - max(item.startYNorm, item.endYNorm)) * ph
                val y2 = oy + (1f - min(item.startYNorm, item.endYNorm)) * ph
                val r = Color.red(item.color)
                val g = Color.green(item.color)
                val b = Color.blue(item.color)

                when (item.mode) {
                    PdfEditorToolMode.HIGHLIGHT -> {
                        val gs = PDExtendedGraphicsState().apply { nonStrokingAlphaConstant = 0.35f }
                        cs.saveGraphicsState()
                        cs.setGraphicsStateParameters(gs)
                        cs.setNonStrokingColor(r, g, b)
                        cs.addRect(x1, y1, max(8f, x2 - x1), max(12f, y2 - y1))
                        cs.fill()
                        cs.restoreGraphicsState()
                    }
                    PdfEditorToolMode.UNDERLINE -> {
                        cs.setStrokingColor(r, g, b)
                        cs.setLineWidth(1.8f)
                        cs.moveTo(x1, y1)
                        cs.lineTo(x2, y1)
                        cs.stroke()
                    }
                    PdfEditorToolMode.STRIKETHROUGH -> {
                        val midY = (y1 + y2) / 2f
                        cs.setStrokingColor(r, g, b)
                        cs.setLineWidth(1.8f)
                        cs.moveTo(x1, midY)
                        cs.lineTo(x2, midY)
                        cs.stroke()
                    }
                    else -> Unit
                }
            }

            is PdfOverlayElement.FreehandItem -> {
                if (item.pointsNorm.size >= 2) {
                    cs.setStrokingColor(
                        Color.red(item.color),
                        Color.green(item.color),
                        Color.blue(item.color)
                    )
                    cs.setLineWidth(item.strokeWidthPt)
                    cs.setLineCapStyle(1)
                    cs.setLineJoinStyle(1)
                    val first = item.pointsNorm.first()
                    cs.moveTo(ox + first.first * pw, oy + (1f - first.second) * ph)
                    item.pointsNorm.drop(1).forEach { pt ->
                        cs.lineTo(ox + pt.first * pw, oy + (1f - pt.second) * ph)
                    }
                    cs.stroke()
                }
            }

            is PdfOverlayElement.StickyNoteItem -> {
                val x = ox + item.xNorm * pw
                val y = oy + (1f - item.yNorm) * ph
                val note = PDAnnotationText().apply {
                    contents = item.comment
                    rectangle = PDRectangle(x, y - 18f, 18f, 18f)
                }
                page.annotations.add(note)
                // Also draw visual note badge so all viewers see it
                cs.setNonStrokingColor(253, 224, 71)
                cs.addRect(x, y - 16f, 16f, 16f)
                cs.fill()
                cs.setStrokingColor(180, 130, 0)
                cs.setLineWidth(1f)
                cs.addRect(x, y - 16f, 16f, 16f)
                cs.stroke()
            }

            is PdfOverlayElement.ShapeItem -> {
                val x1 = ox + item.startXNorm * pw
                val y1 = oy + (1f - item.startYNorm) * ph
                val x2 = ox + item.endXNorm * pw
                val y2 = oy + (1f - item.endYNorm) * ph
                cs.setStrokingColor(
                    Color.red(item.color),
                    Color.green(item.color),
                    Color.blue(item.color)
                )
                cs.setNonStrokingColor(
                    Color.red(item.color),
                    Color.green(item.color),
                    Color.blue(item.color)
                )
                cs.setLineWidth(item.strokeWidthPt)

                when (item.mode) {
                    PdfEditorToolMode.SHAPE_RECT -> {
                        cs.addRect(min(x1, x2), min(y1, y2), max(4f, kotlin.math.abs(x2 - x1)), max(4f, kotlin.math.abs(y2 - y1)))
                        cs.stroke()
                    }
                    PdfEditorToolMode.SHAPE_LINE -> {
                        cs.moveTo(x1, y1)
                        cs.lineTo(x2, y2)
                        cs.stroke()
                    }
                    PdfEditorToolMode.SHAPE_ARROW -> {
                        cs.moveTo(x1, y1)
                        cs.lineTo(x2, y2)
                        cs.stroke()
                        val angle = atan2((y2 - y1).toDouble(), (x2 - x1).toDouble())
                        val headLen = 10f
                        val a1 = angle - Math.toRadians(28.0)
                        val a2 = angle + Math.toRadians(28.0)
                        cs.moveTo(x2, y2)
                        cs.lineTo((x2 - headLen * cos(a1)).toFloat(), (y2 - headLen * sin(a1)).toFloat())
                        cs.lineTo((x2 - headLen * cos(a2)).toFloat(), (y2 - headLen * sin(a2)).toFloat())
                        cs.closePath()
                        cs.fill()
                    }
                    else -> Unit
                }
            }

            is PdfOverlayElement.ImageStampItem -> {
                val imgFile = File(item.imagePath)
                if (imgFile.exists()) {
                    val bmp = BitmapFactory.decodeFile(imgFile.absolutePath)
                    if (bmp != null) {
                        val pdImage = LosslessFactory.createFromImage(doc, bmp)
                        val w = item.widthNorm * pw
                        val h = item.heightNorm * ph
                        val x = ox + item.xNorm * pw
                        val y = oy + (1f - item.yNorm) * ph - h
                        cs.drawImage(pdImage, x, y, w, h)
                        bmp.recycle()
                    }
                }
            }
        }
    }

    private fun drawMetaText(
        cs: PDPageContentStream,
        text: String,
        x: Float,
        y: Float,
        size: Float
    ) {
        cs.setNonStrokingColor(80, 90, 105)
        cs.beginText()
        cs.setFont(PDType1Font.HELVETICA, size)
        cs.newLineAtOffset(x, y)
        cs.showText(sanitizePdfText(text))
        cs.endText()
    }

    private fun sanitizePdfText(raw: String): String {
        return raw.replace(Regex("[^\\x20-\\x7E\\xA0-\\xFF]"), " ")
    }
}
