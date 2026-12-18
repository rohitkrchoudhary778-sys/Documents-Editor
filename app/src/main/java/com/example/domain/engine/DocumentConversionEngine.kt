package com.example.domain.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Xml
import androidx.core.text.HtmlCompat
import com.example.core.model.DocConversionReport
import com.example.core.model.DocConversionType
import com.example.core.model.ImageFormatOption
import com.example.data.local.DocuPixFileStorage
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.FileOutputStream
import java.io.StringReader
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

class DocumentConversionEngine(
    private val context: Context,
    private val fileStorage: DocuPixFileStorage,
    private val offlineOcrEngine: OfflineOcrEngine
) {

    suspend fun convertDocument(
        uri: Uri,
        conversionType: DocConversionType,
        outputPrefix: String = "DocuPix",
        folderName: String = "Exports",
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): DocConversionReport = withContext(Dispatchers.IO) {
        val tempIn = fileStorage.copyUriToTemp(uri, conversionType.inputExtensions.first())
        val baseName = fileStorage.getDisplayName(uri).substringBeforeLast('.')

        try {
            when (conversionType) {
                DocConversionType.DOCX_TO_PDF -> {
                    requireNotLegacyOle2(tempIn, "DOC", "DOCX")
                    convertDocxToPdf(tempIn, baseName, outputPrefix, folderName, onProgress)
                }
                DocConversionType.XLSX_TO_PDF -> {
                    requireNotLegacyOle2(tempIn, "XLS", "XLSX")
                    convertXlsxToPdf(tempIn, baseName, outputPrefix, folderName, onProgress)
                }
                DocConversionType.PPTX_TO_PDF -> {
                    requireNotLegacyOle2(tempIn, "PPT", "PPTX")
                    convertPptxToPdf(tempIn, baseName, outputPrefix, folderName, onProgress)
                }
                DocConversionType.PDF_TO_DOCX -> convertPdfToDocx(tempIn, baseName, outputPrefix, folderName, onProgress)
                DocConversionType.PDF_TO_XLSX -> convertPdfToXlsx(tempIn, baseName, outputPrefix, folderName, onProgress)
                DocConversionType.PDF_TO_PPTX -> convertPdfToPptx(tempIn, baseName, outputPrefix, folderName, onProgress)
                DocConversionType.TEXT_TO_PDF -> convertTextToPdf(tempIn, baseName, outputPrefix, folderName, onProgress)
                DocConversionType.HTML_TO_PDF -> convertHtmlToPdf(tempIn, baseName, outputPrefix, folderName, onProgress)
            }
        } finally {
            tempIn.delete()
        }
    }

    private fun requireNotLegacyOle2(file: File, legacyExt: String, modernExt: String) {
        val header = ByteArray(4)
        file.inputStream().use { it.read(header) }
        val isOle2 = header[0] == 0xD0.toByte() && header[1] == 0xCF.toByte() &&
            header[2] == 0x11.toByte() && header[3] == 0xE0.toByte()
        if (isOle2) {
            throw UnsupportedOperationException(
                "Legacy binary .$legacyExt (OLE2) files are not supported offline without losing complex formatting. Please save the file as .$modernExt and try again."
            )
        }
    }

    // ==================== DOCX -> PDF ====================

    private data class DocxRun(val text: String, val bold: Boolean, val italic: Boolean, val sizePt: Float)
    private sealed class DocxBlock {
        data class Paragraph(val runs: List<DocxRun>, val isHeading: Boolean, val center: Boolean) : DocxBlock()
        data class Table(val rows: List<List<String>>) : DocxBlock()
        data class ImageRef(val mediaPath: String) : DocxBlock()
    }

    private fun convertDocxToPdf(
        file: File,
        baseName: String,
        prefix: String,
        folder: String,
        onProgress: (Float, String) -> Unit
    ): DocConversionReport {
        onProgress(0.15f, "Parsing DOCX XML & embedded media...")
        val blocks = mutableListOf<DocxBlock>()
        val rels = mutableMapOf<String, String>()
        val mediaBytes = mutableMapOf<String, ByteArray>()

        ZipFile(file).use { zip ->
            zip.getEntry("word/_rels/document.xml.rels")?.let { entry ->
                parseRels(zip.getInputStream(entry).bufferedReader().readText(), rels, "word/")
            }
            zip.entries().asSequence().forEach { entry ->
                if (entry.name.startsWith("word/media/")) {
                    mediaBytes[entry.name] = zip.getInputStream(entry).readBytes()
                }
            }
            val docEntry = zip.getEntry("word/document.xml")
                ?: throw IllegalArgumentException("Invalid DOCX archive: missing word/document.xml")
            parseDocxDocumentXml(zip.getInputStream(docEntry).bufferedReader().readText(), rels, blocks)
        }

        onProgress(0.55f, "Rendering searchable PDF pages...")
        val outFile = fileStorage.buildOutputFile(prefix, "${baseName}_docx", "pdf", folder)
        var pageCount = 0

        PDDocument().use { doc ->
            val pageRect = PDRectangle.A4
            val margin = 44f
            val contentW = pageRect.width - 2 * margin
            var page = PDPage(pageRect).also { doc.addPage(it); pageCount++ }
            var cs = PDPageContentStream(doc, page)
            var cursorY = pageRect.height - margin

            fun ensureSpace(needed: Float) {
                if (cursorY - needed < margin) {
                    cs.close()
                    page = PDPage(pageRect).also { doc.addPage(it); pageCount++ }
                    cs = PDPageContentStream(doc, page)
                    cursorY = pageRect.height - margin
                }
            }

            blocks.forEach { block ->
                when (block) {
                    is DocxBlock.Paragraph -> {
                        val text = sanitizePdfText(block.runs.joinToString("") { it.text }.trim())
                        if (text.isEmpty()) {
                            cursorY -= 10f
                        } else {
                            val first = block.runs.firstOrNull()
                            val size = if (block.isHeading) 16f else (first?.sizePt ?: 11.5f)
                            val font = when {
                                block.isHeading || first?.bold == true -> PDType1Font.HELVETICA_BOLD
                                first?.italic == true -> PDType1Font.HELVETICA_OBLIQUE
                                else -> PDType1Font.HELVETICA
                            }
                            val lines = wrapText(text, font, size, contentW)
                            val lineH = size * 1.35f
                            lines.forEach { line ->
                                ensureSpace(lineH)
                                val lw = (font.getStringWidth(line) / 1000f) * size
                                val x = if (block.center) margin + (contentW - lw) / 2f else margin
                                cs.setNonStrokingColor(20, 28, 42)
                                cs.beginText()
                                cs.setFont(font, size)
                                cs.newLineAtOffset(x, cursorY - size)
                                cs.showText(line)
                                cs.endText()
                                cursorY -= lineH
                            }
                            cursorY -= if (block.isHeading) 8f else 4f
                        }
                    }
                    is DocxBlock.Table -> {
                        block.rows.forEachIndexed { rIdx, row ->
                            val cols = row.size.coerceAtLeast(1)
                            val colW = contentW / cols
                            val rowH = 22f
                            ensureSpace(rowH)
                            val font = if (rIdx == 0) PDType1Font.HELVETICA_BOLD else PDType1Font.HELVETICA
                            row.forEachIndexed { cIdx, cell ->
                                val rx = margin + cIdx * colW
                                val ry = cursorY - rowH
                                if (rIdx == 0) {
                                    cs.setNonStrokingColor(235, 242, 252)
                                    cs.addRect(rx, ry, colW, rowH)
                                    cs.fill()
                                }
                                cs.setStrokingColor(180, 190, 205)
                                cs.setLineWidth(0.7f)
                                cs.addRect(rx, ry, colW, rowH)
                                cs.stroke()

                                val cellTxt = sanitizePdfText(cell).take(32)
                                cs.setNonStrokingColor(20, 28, 42)
                                cs.beginText()
                                cs.setFont(font, 9.5f)
                                cs.newLineAtOffset(rx + 4f, ry + 7f)
                                cs.showText(cellTxt)
                                cs.endText()
                            }
                            cursorY -= rowH
                        }
                        cursorY -= 8f
                    }
                    is DocxBlock.ImageRef -> {
                        mediaBytes[block.mediaPath]?.let { bytes ->
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { bmp ->
                                val scale = min(contentW / bmp.width, 260f / bmp.height).coerceAtMost(1f)
                                val dw = bmp.width * scale
                                val dh = bmp.height * scale
                                ensureSpace(dh + 8f)
                                val pdImg = JPEGFactory.createFromImage(doc, bmp, 0.88f)
                                cs.drawImage(pdImg, margin, cursorY - dh, dw, dh)
                                cursorY -= dh + 10f
                                bmp.recycle()
                            }
                        }
                    }
                }
            }
            cs.close()
            doc.save(outFile)
        }

        onProgress(1.0f, "Conversion complete")
        return DocConversionReport(
            outputPath = outFile.absolutePath,
            fileName = outFile.name,
            conversionType = DocConversionType.DOCX_TO_PDF,
            pageCountOrSheets = pageCount
        )
    }

    private fun parseRels(xml: String, out: MutableMap<String, String>, baseDir: String) {
        val parser = Xml.newPullParser()
        parser.setInput(StringReader(xml))
        var ev = parser.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG && parser.name.endsWith("Relationship")) {
                val id = parser.getAttributeValue(null, "Id")
                val target = parser.getAttributeValue(null, "Target")
                if (id != null && target != null) {
                    val cleaned = target.removePrefix("../").removePrefix("/")
                    out[id] = if (cleaned.startsWith(baseDir) || target.startsWith("../")) {
                        if (target.startsWith("../")) "${baseDir.substringBefore('/')}/$cleaned" else cleaned
                    } else "$baseDir$cleaned"
                }
            }
            ev = parser.next()
        }
    }

    private fun parseDocxDocumentXml(
        xml: String,
        rels: Map<String, String>,
        blocks: MutableList<DocxBlock>
    ) {
        val parser = Xml.newPullParser()
        parser.setInput(StringReader(xml))
        var ev = parser.eventType

        var inTable = false
        val currentTableRows = mutableListOf<MutableList<String>>()
        var currentRow: MutableList<String>? = null
        var currentCellText = StringBuilder()
        var inCell = false

        var inPara = false
        val currentRuns = mutableListOf<DocxRun>()
        var isHeading = false
        var center = false

        var inRun = false
        var runBold = false
        var runItalic = false
        var runSize = 11.5f
        val runText = StringBuilder()

        while (ev != XmlPullParser.END_DOCUMENT) {
            val tag = parser.name?.substringAfter(':') ?: ""
            when (ev) {
                XmlPullParser.START_TAG -> when (tag) {
                    "tbl" -> {
                        inTable = true
                        currentTableRows.clear()
                    }
                    "tr" -> if (inTable) currentRow = mutableListOf()
                    "tc" -> if (inTable) {
                        inCell = true
                        currentCellText = StringBuilder()
                    }
                    "p" -> if (!inTable) {
                        inPara = true
                        currentRuns.clear()
                        isHeading = false
                        center = false
                    }
                    "pStyle" -> if (inPara && parser.attributeCount > 0) {
                        val v = parser.getAttributeValue(null, "val") ?: parser.getAttributeValue(0) ?: ""
                        if (v.contains("Heading", true) || v.contains("Title", true)) isHeading = true
                    }
                    "jc" -> if (inPara && parser.attributeCount > 0) {
                        val v = parser.getAttributeValue(0) ?: ""
                        if (v.equals("center", true)) center = true
                    }
                    "r" -> if (inPara) {
                        inRun = true
                        runBold = false
                        runItalic = false
                        runSize = 11.5f
                        runText.clear()
                    }
                    "b" -> if (inRun) runBold = true
                    "i" -> if (inRun) runItalic = true
                    "sz" -> if (inRun && parser.attributeCount > 0) {
                        val halfPt = parser.getAttributeValue(0)?.toFloatOrNull()
                        if (halfPt != null) runSize = (halfPt / 2f).coerceIn(8f, 28f)
                    }
                    "blip" -> {
                        for (i in 0 until parser.attributeCount) {
                            if (parser.getAttributeName(i).endsWith("embed")) {
                                val rId = parser.getAttributeValue(i)
                                rels[rId]?.let { blocks.add(DocxBlock.ImageRef(it)) }
                            }
                        }
                    }
                    "t" -> {
                        val txt = parser.nextText()
                        if (inCell) currentCellText.append(txt).append(' ')
                        else if (inRun) runText.append(txt)
                    }
                }
                XmlPullParser.END_TAG -> when (tag) {
                    "r" -> if (inRun) {
                        if (runText.isNotEmpty()) {
                            currentRuns.add(DocxRun(runText.toString(), runBold, runItalic, runSize))
                        }
                        inRun = false
                    }
                    "p" -> if (inPara && !inTable) {
                        blocks.add(DocxBlock.Paragraph(currentRuns.toList(), isHeading, center))
                        inPara = false
                    }
                    "tc" -> if (inCell) {
                        currentRow?.add(currentCellText.toString().trim())
                        inCell = false
                    }
                    "tr" -> if (inTable && currentRow != null) {
                        currentTableRows.add(currentRow)
                        currentRow = null
                    }
                    "tbl" -> if (inTable) {
                        blocks.add(DocxBlock.Table(currentTableRows.map { it.toList() }))
                        inTable = false
                    }
                }
            }
            ev = parser.next()
        }
    }

    // ==================== XLSX -> PDF ====================

    private fun convertXlsxToPdf(
        file: File,
        baseName: String,
        prefix: String,
        folder: String,
        onProgress: (Float, String) -> Unit
    ): DocConversionReport {
        onProgress(0.15f, "Parsing XLSX shared strings & worksheets...")
        val sharedStrings = mutableListOf<String>()
        val sheets = mutableListOf<Pair<String, List<List<String>>>>()

        ZipFile(file).use { zip ->
            zip.getEntry("xl/sharedStrings.xml")?.let { entry ->
                parseSharedStrings(zip.getInputStream(entry).bufferedReader().readText(), sharedStrings)
            }
            val sheetEntries = zip.entries().asSequence()
                .filter { it.name.startsWith("xl/worksheets/sheet") && it.name.endsWith(".xml") }
                .sortedBy { it.name }
                .toList()
            sheetEntries.forEachIndexed { idx, entry ->
                val xml = zip.getInputStream(entry).bufferedReader().readText()
                sheets.add("Sheet ${idx + 1}" to parseWorksheet(xml, sharedStrings))
            }
        }
        require(sheets.isNotEmpty()) { "No worksheets found in XLSX file." }

        onProgress(0.55f, "Laying out paginated spreadsheet tables...")
        val outFile = fileStorage.buildOutputFile(prefix, "${baseName}_xlsx", "pdf", folder)
        val landscapeA4 = PDRectangle(PDRectangle.A4.height, PDRectangle.A4.width)
        val margin = 32f
        val availW = landscapeA4.width - 2 * margin
        var pageCount = 0

        PDDocument().use { doc ->
            sheets.forEach { (sheetName, rows) ->
                var page = PDPage(landscapeA4).also { doc.addPage(it); pageCount++ }
                var cs = PDPageContentStream(doc, page)
                var y = landscapeA4.height - margin

                cs.setNonStrokingColor(24, 52, 110)
                cs.beginText()
                cs.setFont(PDType1Font.HELVETICA_BOLD, 14f)
                cs.newLineAtOffset(margin, y - 14f)
                cs.showText(sanitizePdfText(sheetName))
                cs.endText()
                y -= 26f

                val maxCols = (rows.maxOfOrNull { it.size } ?: 1).coerceIn(1, 12)
                val colW = availW / maxCols
                val rowH = 20f

                rows.forEachIndexed { rIdx, row ->
                    if (y - rowH < margin) {
                        cs.close()
                        page = PDPage(landscapeA4).also { doc.addPage(it); pageCount++ }
                        cs = PDPageContentStream(doc, page)
                        y = landscapeA4.height - margin
                    }
                    val font = if (rIdx == 0) PDType1Font.HELVETICA_BOLD else PDType1Font.HELVETICA
                    for (c in 0 until maxCols) {
                        val rx = margin + c * colW
                        val ry = y - rowH
                        if (rIdx == 0) {
                            cs.setNonStrokingColor(228, 238, 252)
                            cs.addRect(rx, ry, colW, rowH)
                            cs.fill()
                        }
                        cs.setStrokingColor(190, 200, 215)
                        cs.setLineWidth(0.7f)
                        cs.addRect(rx, ry, colW, rowH)
                        cs.stroke()

                        val txt = sanitizePdfText(row.getOrElse(c) { "" }).take(26)
                        cs.setNonStrokingColor(25, 32, 45)
                        cs.beginText()
                        cs.setFont(font, 9f)
                        cs.newLineAtOffset(rx + 4f, ry + 6f)
                        cs.showText(txt)
                        cs.endText()
                    }
                    y -= rowH
                }
                cs.close()
            }
            doc.save(outFile)
        }

        onProgress(1.0f, "Conversion complete")
        return DocConversionReport(
            outputPath = outFile.absolutePath,
            fileName = outFile.name,
            conversionType = DocConversionType.XLSX_TO_PDF,
            pageCountOrSheets = pageCount
        )
    }

    private fun parseSharedStrings(xml: String, out: MutableList<String>) {
        val parser = Xml.newPullParser()
        parser.setInput(StringReader(xml))
        var ev = parser.eventType
        var inSi = false
        val buf = StringBuilder()
        while (ev != XmlPullParser.END_DOCUMENT) {
            val tag = parser.name?.substringAfter(':') ?: ""
            when (ev) {
                XmlPullParser.START_TAG -> when (tag) {
                    "si" -> { inSi = true; buf.clear() }
                    "t" -> if (inSi) buf.append(parser.nextText())
                }
                XmlPullParser.END_TAG -> if (tag == "si") {
                    out.add(buf.toString())
                    inSi = false
                }
            }
            ev = parser.next()
        }
    }

    private fun parseWorksheet(xml: String, sharedStrings: List<String>): List<List<String>> {
        val parser = Xml.newPullParser()
        parser.setInput(StringReader(xml))
        var ev = parser.eventType
        val rows = mutableListOf<List<String>>()
        var currentRow: MutableList<String>? = null
        var currentColIdx = 0
        var cellType = ""
        var cellVal = ""

        while (ev != XmlPullParser.END_DOCUMENT) {
            val tag = parser.name?.substringAfter(':') ?: ""
            when (ev) {
                XmlPullParser.START_TAG -> when (tag) {
                    "row" -> currentRow = mutableListOf()
                    "c" -> {
                        val ref = parser.getAttributeValue(null, "r") ?: ""
                        currentColIdx = columnRefToIndex(ref)
                        cellType = parser.getAttributeValue(null, "t") ?: ""
                        cellVal = ""
                    }
                    "v", "t" -> cellVal = parser.nextText()
                }
                XmlPullParser.END_TAG -> when (tag) {
                    "c" -> currentRow?.let { row ->
                        while (row.size < currentColIdx) row.add("")
                        val resolved = when (cellType) {
                            "s" -> cellVal.toIntOrNull()?.let { sharedStrings.getOrNull(it) } ?: ""
                            else -> cellVal
                        }
                        row.add(resolved)
                    }
                    "row" -> currentRow?.let { rows.add(it) }
                }
            }
            ev = parser.next()
        }
        return rows
    }

    private fun columnRefToIndex(ref: String): Int {
        val letters = ref.takeWhile { it.isLetter() }.uppercase()
        var idx = 0
        for (ch in letters) {
            idx = idx * 26 + (ch - 'A' + 1)
        }
        return (idx - 1).coerceAtLeast(0)
    }

    // ==================== PPTX -> PDF ====================

    private fun convertPptxToPdf(
        file: File,
        baseName: String,
        prefix: String,
        folder: String,
        onProgress: (Float, String) -> Unit
    ): DocConversionReport {
        onProgress(0.2f, "Parsing PPTX slides & media...")
        val slides = mutableListOf<Pair<List<String>, List<ByteArray>>>()
        ZipFile(file).use { zip ->
            val mediaMap = mutableMapOf<String, ByteArray>()
            zip.entries().asSequence().filter { it.name.startsWith("ppt/media/") }.forEach {
                mediaMap[it.name] = zip.getInputStream(it).readBytes()
            }
            val slideEntries = zip.entries().asSequence()
                .filter { it.name.matches(Regex("ppt/slides/slide\\d+\\.xml")) }
                .sortedBy { it.name.removePrefix("ppt/slides/slide").removeSuffix(".xml").toIntOrNull() ?: 0 }
                .toList()

            slideEntries.forEach { entry ->
                val xml = zip.getInputStream(entry).bufferedReader().readText()
                val texts = parseSlideTexts(xml)
                val slideName = entry.name.substringAfterLast('/')
                val relEntry = zip.getEntry("ppt/slides/_rels/$slideName.rels")
                val slideImages = mutableListOf<ByteArray>()
                if (relEntry != null) {
                    val relMap = mutableMapOf<String, String>()
                    parseRels(zip.getInputStream(relEntry).bufferedReader().readText(), relMap, "ppt/")
                    relMap.values.forEach { target ->
                        mediaMap[target]?.let { slideImages.add(it) }
                    }
                }
                slides.add(texts to slideImages)
            }
        }
        require(slides.isNotEmpty()) { "No slides found in PPTX file." }

        val outFile = fileStorage.buildOutputFile(prefix, "${baseName}_pptx", "pdf", folder)
        val landscapeA4 = PDRectangle(PDRectangle.A4.height, PDRectangle.A4.width)

        PDDocument().use { doc ->
            slides.forEachIndexed { idx, (texts, images) ->
                onProgress(0.4f + (idx.toFloat() / slides.size) * 0.5f, "Rendering slide ${idx + 1}...")
                val page = PDPage(landscapeA4).also { doc.addPage(it) }
                PDPageContentStream(doc, page).use { cs ->
                    val title = sanitizePdfText(texts.firstOrNull() ?: "Slide ${idx + 1}")
                    var y = landscapeA4.height - 54f
                    val titleLines = wrapText(title, PDType1Font.HELVETICA_BOLD, 20f, landscapeA4.width - 96f)
                    titleLines.forEach { line ->
                        cs.setNonStrokingColor(18, 38, 84)
                        cs.beginText()
                        cs.setFont(PDType1Font.HELVETICA_BOLD, 20f)
                        cs.newLineAtOffset(48f, y)
                        cs.showText(line)
                        cs.endText()
                        y -= 26f
                    }
                    y -= 10f

                    val maxTextW = if (images.isNotEmpty()) landscapeA4.width * 0.48f else (landscapeA4.width - 96f)
                    texts.drop(1).forEach { bullet ->
                        val bLines = wrapText("• ${sanitizePdfText(bullet)}", PDType1Font.HELVETICA, 13f, maxTextW)
                        bLines.forEach { line ->
                            if (y > 48f) {
                                cs.setNonStrokingColor(40, 48, 62)
                                cs.beginText()
                                cs.setFont(PDType1Font.HELVETICA, 13f)
                                cs.newLineAtOffset(48f, y)
                                cs.showText(line)
                                cs.endText()
                                y -= 18f
                            }
                        }
                        y -= 4f
                    }

                    images.firstOrNull()?.let { bytes ->
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { bmp ->
                            val boxW = landscapeA4.width * 0.38f
                            val boxH = landscapeA4.height - 140f
                            val scale = min(boxW / bmp.width, boxH / bmp.height)
                            val dw = bmp.width * scale
                            val dh = bmp.height * scale
                            val pdImg = JPEGFactory.createFromImage(doc, bmp, 0.88f)
                            cs.drawImage(pdImg, landscapeA4.width * 0.57f, landscapeA4.height - 100f - dh, dw, dh)
                            bmp.recycle()
                        }
                    }
                }
            }
            doc.save(outFile)
        }

        onProgress(1.0f, "Conversion complete")
        return DocConversionReport(
            outputPath = outFile.absolutePath,
            fileName = outFile.name,
            conversionType = DocConversionType.PPTX_TO_PDF,
            pageCountOrSheets = slides.size
        )
    }

    private fun parseSlideTexts(xml: String): List<String> {
        val parser = Xml.newPullParser()
        parser.setInput(StringReader(xml))
        var ev = parser.eventType
        val paragraphs = mutableListOf<String>()
        val buf = StringBuilder()
        var inPara = false
        while (ev != XmlPullParser.END_DOCUMENT) {
            val tag = parser.name?.substringAfter(':') ?: ""
            when (ev) {
                XmlPullParser.START_TAG -> when (tag) {
                    "p" -> { inPara = true; buf.clear() }
                    "t" -> if (inPara) buf.append(parser.nextText())
                }
                XmlPullParser.END_TAG -> if (tag == "p") {
                    val t = buf.toString().trim()
                    if (t.isNotEmpty()) paragraphs.add(t)
                    inPara = false
                }
            }
            ev = parser.next()
        }
        return paragraphs
    }

    // ==================== TXT / HTML -> PDF ====================

    private fun convertTextToPdf(
        file: File,
        baseName: String,
        prefix: String,
        folder: String,
        onProgress: (Float, String) -> Unit
    ): DocConversionReport {
        onProgress(0.3f, "Reading text & paginating...")
        val content = file.readText()
        return renderLinesToPdf(content, baseName, "txt", prefix, folder, DocConversionType.TEXT_TO_PDF, onProgress)
    }

    private fun convertHtmlToPdf(
        file: File,
        baseName: String,
        prefix: String,
        folder: String,
        onProgress: (Float, String) -> Unit
    ): DocConversionReport {
        onProgress(0.3f, "Parsing HTML content & layout...")
        val html = file.readText()
        val spanned = HtmlCompat.fromHtml(html, HtmlCompat.FROM_HTML_MODE_LEGACY).toString()
        return renderLinesToPdf(spanned, baseName, "html", prefix, folder, DocConversionType.HTML_TO_PDF, onProgress)
    }

    private fun renderLinesToPdf(
        rawText: String,
        baseName: String,
        tag: String,
        prefix: String,
        folder: String,
        type: DocConversionType,
        onProgress: (Float, String) -> Unit
    ): DocConversionReport {
        val outFile = fileStorage.buildOutputFile(prefix, "${baseName}_$tag", "pdf", folder)
        val margin = 44f
        val pageRect = PDRectangle.A4
        val contentW = pageRect.width - 2 * margin
        val font = PDType1Font.HELVETICA
        val size = 11.5f
        val lineH = 16f
        var pageCount = 0

        val allLines = rawText.lines().flatMap { para ->
            val safe = sanitizePdfText(para)
            if (safe.isBlank()) listOf("") else wrapText(safe, font, size, contentW)
        }.ifEmpty { listOf("") }

        PDDocument().use { doc ->
            var page = PDPage(pageRect).also { doc.addPage(it); pageCount++ }
            var cs = PDPageContentStream(doc, page)
            var y = pageRect.height - margin

            allLines.forEach { line ->
                if (y - lineH < margin) {
                    cs.close()
                    page = PDPage(pageRect).also { doc.addPage(it); pageCount++ }
                    cs = PDPageContentStream(doc, page)
                    y = pageRect.height - margin
                }
                if (line.isNotEmpty()) {
                    cs.setNonStrokingColor(20, 28, 42)
                    cs.beginText()
                    cs.setFont(font, size)
                    cs.newLineAtOffset(margin, y - size)
                    cs.showText(line)
                    cs.endText()
                }
                y -= lineH
            }
            cs.close()
            doc.save(outFile)
        }

        onProgress(1.0f, "Conversion complete")
        return DocConversionReport(
            outputPath = outFile.absolutePath,
            fileName = outFile.name,
            conversionType = type,
            pageCountOrSheets = pageCount
        )
    }

    // ==================== PDF -> DOCX (with Scanned PDF Detection & Offline OCR) ====================

    private suspend fun convertPdfToDocx(
        file: File,
        baseName: String,
        prefix: String,
        folder: String,
        onProgress: (Float, String) -> Unit
    ): DocConversionReport {
        onProgress(0.15f, "Inspecting PDF text streams...")
        val pageParagraphs = mutableListOf<List<String>>()
        var scannedDetected = false
        var usedOcr = false

        PDDocument.load(file).use { doc ->
            val total = doc.numberOfPages.coerceAtLeast(1)
            val stripper = PDFTextStripper()

            for (i in 1..total) {
                onProgress(0.15f + (i.toFloat() / total) * 0.65f, "Extracting page $i of $total...")
                stripper.startPage = i
                stripper.endPage = i
                val rawText = stripper.getText(doc).trim()

                if (rawText.length >= 15) {
                    pageParagraphs.add(rawText.lines().map { it.trim() }.filter { it.isNotEmpty() })
                } else {
                    scannedDetected = true
                    val rendered = renderSinglePdfPage(file, i - 1, 1400)
                    val ocrText = if (rendered != null) {
                        usedOcr = true
                        val text = offlineOcrEngine.recognizeText(rendered)
                        rendered.recycle()
                        text
                    } else ""
                    pageParagraphs.add(
                        ocrText.lines().map { it.trim() }.filter { it.isNotEmpty() }
                            .ifEmpty { listOf("[Page $i: No recognizable text detected]") }
                    )
                }
            }
        }

        onProgress(0.88f, "Packaging valid DOCX archive...")
        val outFile = fileStorage.buildOutputFile(prefix, "${baseName}_word", "docx", folder)
        writeValidDocxArchive(outFile, pageParagraphs)
        onProgress(1.0f, "Conversion complete")

        return DocConversionReport(
            outputPath = outFile.absolutePath,
            fileName = outFile.name,
            conversionType = DocConversionType.PDF_TO_DOCX,
            pageCountOrSheets = pageParagraphs.size,
            usedOfflineOcr = usedOcr,
            scannedPdfDetected = scannedDetected,
            limitationNote = if (scannedDetected) {
                "Scanned/image-based PDF detected; offline on-device OCR extracted text into editable DOCX paragraphs."
            } else null
        )
    }

    private fun renderSinglePdfPage(file: File, pageIndex: Int, targetWidth: Int): Bitmap? {
        return runCatching {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { renderer ->
                    if (pageIndex !in 0 until renderer.pageCount) return null
                    renderer.openPage(pageIndex).use { page ->
                        val aspect = page.height.toFloat() / page.width.coerceAtLeast(1)
                        val w = targetWidth
                        val h = (w * aspect).roundToInt().coerceAtLeast(100)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bmp
                    }
                }
            }
        }.getOrNull()
    }

    private fun writeValidDocxArchive(outFile: File, pages: List<List<String>>) {
        val docBody = buildString {
            pages.forEachIndexed { pIdx, paras ->
                paras.forEach { line ->
                    append("<w:p><w:r><w:t xml:space=\"preserve\">")
                    append(escapeXml(line))
                    append("</w:t></w:r></w:p>")
                }
                if (pIdx < pages.lastIndex) {
                    append("<w:p><w:r><w:br w:type=\"page\"/></w:r></w:p>")
                }
            }
        }
        val documentXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
<w:body>$docBody<w:sectPr><w:pgSz w:w="11906" w:h="16838"/></w:sectPr></w:body>
</w:document>"""

        val contentTypes = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Default Extension="xml" ContentType="application/xml"/>
<Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
</Types>"""

        val rels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>"""

        ZipOutputStream(FileOutputStream(outFile)).use { zip ->
            zip.writeEntry("[Content_Types].xml", contentTypes)
            zip.writeEntry("_rels/.rels", rels)
            zip.writeEntry("word/document.xml", documentXml)
        }
    }

    // ==================== PDF -> XLSX ====================

    private suspend fun convertPdfToXlsx(
        file: File,
        baseName: String,
        prefix: String,
        folder: String,
        onProgress: (Float, String) -> Unit
    ): DocConversionReport {
        onProgress(0.2f, "Extracting tabular X/Y coordinates from PDF...")
        val allRows = mutableListOf<List<String>>()
        var scannedDetected = false
        var usedOcr = false

        PDDocument.load(file).use { doc ->
            val total = doc.numberOfPages.coerceAtLeast(1)
            for (p in 1..total) {
                onProgress(0.2f + (p.toFloat() / total) * 0.6f, "Analyzing table grid on page $p...")
                val stripper = PositionalTableStripper().apply {
                    startPage = p
                    endPage = p
                }
                stripper.getText(doc)
                val pageRows = stripper.buildRows()
                if (pageRows.isNotEmpty()) {
                    allRows.addAll(pageRows)
                } else {
                    scannedDetected = true
                    renderSinglePdfPage(file, p - 1, 1400)?.let { bmp ->
                        usedOcr = true
                        val ocr = offlineOcrEngine.recognizeText(bmp)
                        bmp.recycle()
                        ocr.lines().filter { it.isNotBlank() }.forEach { line ->
                            allRows.add(line.split(Regex("\\s{2,}|\\t")).map { it.trim() })
                        }
                    }
                }
            }
        }

        if (allRows.isEmpty()) {
            allRows.add(listOf("No tabular text detected in PDF"))
        }

        onProgress(0.88f, "Generating valid XLSX workbook...")
        val outFile = fileStorage.buildOutputFile(prefix, "${baseName}_excel", "xlsx", folder)
        writeValidXlsxArchive(outFile, allRows)
        onProgress(1.0f, "Conversion complete")

        return DocConversionReport(
            outputPath = outFile.absolutePath,
            fileName = outFile.name,
            conversionType = DocConversionType.PDF_TO_XLSX,
            pageCountOrSheets = 1,
            usedOfflineOcr = usedOcr,
            scannedPdfDetected = scannedDetected,
            limitationNote = if (scannedDetected) {
                "Scanned PDF detected; offline OCR reconstructed spreadsheet rows."
            } else null
        )
    }

    private class PositionalTableStripper : PDFTextStripper() {
        private data class Token(val x: Float, val y: Float, val text: String)
        private val tokens = mutableListOf<Token>()

        override fun writeString(text: String?, textPositions: MutableList<TextPosition>?) {
            val clean = text?.trim()
            if (!clean.isNullOrEmpty() && !textPositions.isNullOrEmpty()) {
                val first = textPositions.first()
                tokens.add(Token(first.xDirAdj, first.yDirAdj, clean))
            }
        }

        fun buildRows(): List<List<String>> {
            if (tokens.isEmpty()) return emptyList()
            val sorted = tokens.sortedWith(compareBy<Token> { it.y }.thenBy { it.x })
            val rows = mutableListOf<MutableList<Token>>()
            for (tok in sorted) {
                val lastRow = rows.lastOrNull()
                if (lastRow != null && abs(lastRow.first().y - tok.y) <= 5.5f) {
                    lastRow.add(tok)
                } else {
                    rows.add(mutableListOf(tok))
                }
            }
            return rows.map { row ->
                row.sortedBy { it.x }.map { it.text }
            }
        }
    }

    private fun writeValidXlsxArchive(outFile: File, rows: List<List<String>>) {
        val sharedMap = LinkedHashMap<String, Int>()
        fun getSharedIdx(str: String): Int = sharedMap.getOrPut(str) { sharedMap.size }

        val sheetRowsXml = buildString {
            rows.forEachIndexed { rIdx, cols ->
                val rowNum = rIdx + 1
                append("<row r=\"$rowNum\">")
                cols.forEachIndexed { cIdx, value ->
                    val colRef = indexToColumnRef(cIdx) + rowNum
                    val num = value.toDoubleOrNull()
                    if (num != null && !value.startsWith("0")) {
                        append("<c r=\"$colRef\"><v>$num</v></c>")
                    } else {
                        val idx = getSharedIdx(value)
                        append("<c r=\"$colRef\" t=\"s\"><v>$idx</v></c>")
                    }
                }
                append("</row>")
            }
        }

        val sharedStringsXml = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" count="${sharedMap.size}" uniqueCount="${sharedMap.size}">""")
            sharedMap.keys.forEach { s ->
                append("<si><t xml:space=\"preserve\">${escapeXml(s)}</t></si>")
            }
            append("</sst>")
        }

        val sheetXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
<sheetData>$sheetRowsXml</sheetData>
</worksheet>"""

        val workbookXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
<sheets><sheet name="ExtractedData" sheetId="1" r:id="rId1"/></sheets>
</workbook>"""

        val workbookRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/sharedStrings" Target="sharedStrings.xml"/>
</Relationships>"""

        val rootRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""

        val contentTypes = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Default Extension="xml" ContentType="application/xml"/>
<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
<Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
<Override PartName="/xl/sharedStrings.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sharedStrings+xml"/>
</Types>"""

        ZipOutputStream(FileOutputStream(outFile)).use { zip ->
            zip.writeEntry("[Content_Types].xml", contentTypes)
            zip.writeEntry("_rels/.rels", rootRels)
            zip.writeEntry("xl/workbook.xml", workbookXml)
            zip.writeEntry("xl/_rels/workbook.xml.rels", workbookRels)
            zip.writeEntry("xl/sharedStrings.xml", sharedStringsXml)
            zip.writeEntry("xl/worksheets/sheet1.xml", sheetXml)
        }
    }

    private fun indexToColumnRef(index: Int): String {
        var n = index
        val sb = StringBuilder()
        while (n >= 0) {
            sb.insert(0, ('A'.code + (n % 26)).toChar())
            n = n / 26 - 1
        }
        return sb.toString()
    }

    // ==================== PDF -> PPTX ====================

    private fun convertPdfToPptx(
        file: File,
        baseName: String,
        prefix: String,
        folder: String,
        onProgress: (Float, String) -> Unit
    ): DocConversionReport {
        onProgress(0.15f, "Rendering PDF pages into PPTX slides...")
        val slideImageBytes = mutableListOf<ByteArray>()
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { renderer ->
                val count = renderer.pageCount.coerceAtLeast(1)
                for (i in 0 until count) {
                    onProgress(0.15f + (i.toFloat() / count) * 0.7f, "Rendering slide ${i + 1} of $count...")
                    renderer.openPage(i).use { page ->
                        val w = 1280
                        val h = (w * (page.height.toFloat() / page.width.coerceAtLeast(1))).roundToInt()
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        val bytes = BitmapUtils.encodeBitmapToBytes(bmp, ImageFormatOption.JPEG, 88)
                        bmp.recycle()
                        slideImageBytes.add(bytes)
                    }
                }
            }
        }

        val outFile = fileStorage.buildOutputFile(prefix, "${baseName}_slides", "pptx", folder)
        writeValidPptxArchive(outFile, slideImageBytes)
        onProgress(1.0f, "Conversion complete")

        return DocConversionReport(
            outputPath = outFile.absolutePath,
            fileName = outFile.name,
            conversionType = DocConversionType.PDF_TO_PPTX,
            pageCountOrSheets = slideImageBytes.size,
            limitationNote = "Each PDF page is embedded as a crisp slide visual inside a standard PPTX deck."
        )
    }

    private fun writeValidPptxArchive(outFile: File, slideImages: List<ByteArray>) {
        val slideIdsXml = buildString {
            slideImages.indices.forEach { idx ->
                val id = 256 + idx
                val rId = "rId${idx + 1}"
                append("""<p:sldId id="$id" r:id="$rId"/>""")
            }
        }
        val presRelsXml = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
            slideImages.indices.forEach { idx ->
                append("""<Relationship Id="rId${idx + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide" Target="slides/slide${idx + 1}.xml"/>""")
            }
            append("</Relationships>")
        }
        val contentTypesXml = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""")
            append("""<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""")
            append("""<Default Extension="xml" ContentType="application/xml"/>""")
            append("""<Default Extension="jpg" ContentType="image/jpeg"/>""")
            append("""<Override PartName="/ppt/presentation.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml"/>""")
            slideImages.indices.forEach { idx ->
                append("""<Override PartName="/ppt/slides/slide${idx + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slide+xml"/>""")
            }
            append("</Types>")
        }
        val presentationXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:presentation xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
<p:sldIdLst>$slideIdsXml</p:sldIdLst>
<p:sldSz cx="9144000" cy="6858000" type="screen4x3"/>
</p:presentation>"""
        val rootRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="ppt/presentation.xml"/>
</Relationships>"""

        ZipOutputStream(FileOutputStream(outFile)).use { zip ->
            zip.writeEntry("[Content_Types].xml", contentTypesXml)
            zip.writeEntry("_rels/.rels", rootRels)
            zip.writeEntry("ppt/presentation.xml", presentationXml)
            zip.writeEntry("ppt/_rels/presentation.xml.rels", presRelsXml)

            slideImages.forEachIndexed { idx, imgBytes ->
                val num = idx + 1
                zip.putNextEntry(ZipEntry("ppt/media/slide$num.jpg"))
                zip.write(imgBytes)
                zip.closeEntry()

                val slideXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
<p:cSld><p:spTree>
<p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/>
<p:pic><p:nvPicPr><p:cNvPr id="2" name="Page $num"/><p:cNvPicPr/><p:nvPr/></p:nvPicPr>
<p:blipFill><a:blip r:embed="rId1"/><a:stretch><a:fillRect/></a:stretch></p:blipFill>
<p:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="9144000" cy="6858000"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></p:spPr>
</p:pic>
</p:spTree></p:cSld></p:sld>"""
                val slideRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="../media/slide$num.jpg"/>
</Relationships>"""
                zip.writeEntry("ppt/slides/slide$num.xml", slideXml)
                zip.writeEntry("ppt/slides/_rels/slide$num.xml.rels", slideRels)
            }
        }
    }

    private fun wrapText(text: String, font: PDFont, fontSize: Float, maxWidth: Float): List<String> {
        val words = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val lines = mutableListOf<String>()
        var current = StringBuilder()
        for (w in words) {
            val candidate = if (current.isEmpty()) w else "$current $w"
            val widthPt = (font.getStringWidth(candidate) / 1000f) * fontSize
            if (widthPt <= maxWidth || current.isEmpty()) {
                current = StringBuilder(candidate)
            } else {
                lines.add(current.toString())
                current = StringBuilder(w)
            }
        }
        if (current.isNotEmpty()) lines.add(current.toString())
        return lines
    }

    private fun sanitizePdfText(raw: String): String {
        return raw.replace(Regex("[^\\x20-\\x7E\\xA0-\\xFF]"), " ")
    }

    private fun ZipOutputStream.writeEntry(name: String, content: String) {
        putNextEntry(ZipEntry(name))
        write(content.toByteArray(Charsets.UTF_8))
        closeEntry()
    }

    private fun escapeXml(s: String): String {
        return s.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
    }
}
