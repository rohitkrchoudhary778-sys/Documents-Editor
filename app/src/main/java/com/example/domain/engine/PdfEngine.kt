package com.example.domain.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.example.core.model.ImageFormatOption
import com.example.core.model.ImageToPdfConfig
import com.example.core.model.PdfCompressionConfig
import com.example.core.model.PdfCompressionResult
import com.example.core.model.PdfImageFitMode
import com.example.core.model.PdfPageItem
import com.example.core.model.PdfPageSizeOption
import com.example.core.model.PdfSecurityInfo
import com.example.core.model.PdfSplitMode
import com.example.data.local.DocuPixFileStorage
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class PdfEngine(
    private val context: Context,
    private val fileStorage: DocuPixFileStorage
) {
    suspend fun getPdfInfo(uri: Uri, password: String? = null): PdfSecurityInfo =
        withContext(Dispatchers.IO) {
            val file = fileStorage.copyUriToTemp(uri, "pdf")
            val name = fileStorage.getDisplayName(uri)
            try {
                val doc = if (password != null) {
                    PDDocument.load(file, password)
                } else {
                    PDDocument.load(file)
                }
                doc.use { pd ->
                    val perm = pd.currentAccessPermission
                    PdfSecurityInfo(
                        fileName = name,
                        pageCount = pd.numberOfPages,
                        isEncrypted = pd.isEncrypted,
                        canPrint = perm?.canPrint() ?: true,
                        canModify = perm?.canModify() ?: true,
                        canExtractContent = perm?.canExtractContent() ?: true,
                        canFillForms = perm?.canFillInForm() ?: true
                    )
                }
            } finally {
                file.delete()
            }
        }

    suspend fun renderPageBitmap(
        uri: Uri,
        pageIndex: Int,
        targetWidth: Int = 900
    ): Bitmap = withContext(Dispatchers.IO) {
        val tempFile = fileStorage.copyUriToTemp(uri, "pdf")
        try {
            renderPageFromFile(tempFile, pageIndex, targetWidth)
        } finally {
            tempFile.delete()
        }
    }

    suspend fun renderThumbnails(
        uri: Uri,
        maxPages: Int = 40,
        thumbWidth: Int = 240
    ): List<Bitmap> = withContext(Dispatchers.IO) {
        val tempFile = fileStorage.copyUriToTemp(uri, "pdf")
        val list = mutableListOf<Bitmap>()
        try {
            val pfd = ParcelFileDescriptor.open(tempFile, ParcelFileDescriptor.MODE_READ_ONLY)
            pfd.use { fd ->
                PdfRenderer(fd).use { renderer ->
                    val count = min(renderer.pageCount, maxPages)
                    for (i in 0 until count) {
                        renderer.openPage(i).use { page ->
                            val aspect = page.height.toFloat() / page.width.coerceAtLeast(1).toFloat()
                            val w = thumbWidth
                            val h = (w * aspect).roundToInt().coerceAtLeast(1)
                            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            list.add(bmp)
                        }
                    }
                }
            }
            list
        } finally {
            tempFile.delete()
        }
    }

    fun renderPageFromFile(file: File, pageIndex: Int, targetWidth: Int): Bitmap {
        val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        return pfd.use { fd ->
            PdfRenderer(fd).use { renderer ->
                val idx = pageIndex.coerceIn(0, (renderer.pageCount - 1).coerceAtLeast(0))
                renderer.openPage(idx).use { page ->
                    val aspect = page.height.toFloat() / page.width.coerceAtLeast(1).toFloat()
                    val w = targetWidth.coerceAtLeast(80)
                    val h = (w * aspect).roundToInt().coerceAtLeast(80)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp
                }
            }
        }
    }

    suspend fun mergePdfs(
        uris: List<Uri>,
        outputPrefix: String = "DocuPix",
        folderName: String = "Exports",
        onProgress: (Float) -> Unit = {}
    ): File = withContext(Dispatchers.IO) {
        require(uris.size >= 2) { "Select at least 2 PDF files to merge." }
        val tempFiles = mutableListOf<File>()
        try {
            val outFile = fileStorage.buildOutputFile(
                prefix = outputPrefix,
                tag = "merged_${uris.size}pdfs",
                extension = "pdf",
                folderName = folderName
            )
            val merger = PDFMergerUtility()
            merger.destinationFileName = outFile.absolutePath
            uris.forEachIndexed { index, uri ->
                onProgress((index.toFloat() / uris.size.toFloat()) * 0.6f)
                val f = fileStorage.copyUriToTemp(uri, "pdf")
                tempFiles.add(f)
                merger.addSource(f)
            }
            onProgress(0.75f)
            merger.mergeDocuments(MemoryUsageSetting.setupTempFileOnly())
            onProgress(1.0f)
            outFile
        } finally {
            tempFiles.forEach { it.delete() }
        }
    }

    suspend fun splitPdf(
        uri: Uri,
        mode: PdfSplitMode,
        rangesExpr: String = "",
        everyN: Int = 2,
        selectedPages1Based: Set<Int> = emptySet(),
        outputPrefix: String = "DocuPix",
        folderName: String = "Exports"
    ): List<File> = withContext(Dispatchers.IO) {
        val tempFile = fileStorage.copyUriToTemp(uri, "pdf")
        val baseName = fileStorage.getDisplayName(uri).substringBeforeLast('.')
        val outFiles = mutableListOf<File>()

        try {
            PDDocument.load(tempFile).use { sourceDoc ->
                val total = sourceDoc.numberOfPages
                require(total > 0) { "PDF has no pages." }

                val groups: List<Pair<String, List<Int>>> = when (mode) {
                    PdfSplitMode.ALL_PAGES -> {
                        (1..total).map { p -> "p$p" to listOf(p) }
                    }
                    PdfSplitMode.EXTRACT_SELECTED -> {
                        val valid = selectedPages1Based.filter { it in 1..total }.sorted()
                        require(valid.isNotEmpty()) { "Select at least one page to extract." }
                        listOf("extracted" to valid)
                    }
                    PdfSplitMode.PAGE_RANGES -> {
                        val parsed = parsePageRanges(rangesExpr, total)
                        require(parsed.isNotEmpty()) { "Enter valid ranges like 1-3, 5, 7-9." }
                        parsed.mapIndexed { idx, pages -> "part${idx + 1}" to pages }
                    }
                    PdfSplitMode.EVERY_N_PAGES -> {
                        val step = everyN.coerceIn(1, total)
                        (1..total).chunked(step).mapIndexed { idx, pages -> "chunk${idx + 1}" to pages }
                    }
                }

                groups.forEach { (tag, pageNumbers) ->
                    PDDocument().use { outDoc ->
                        pageNumbers.forEach { pNum ->
                            val page = sourceDoc.getPage(pNum - 1)
                            outDoc.importPage(page)
                        }
                        val outFile = fileStorage.buildOutputFile(
                            prefix = outputPrefix,
                            tag = "${baseName}_$tag",
                            extension = "pdf",
                            folderName = folderName
                        )
                        outDoc.save(outFile)
                        outFiles.add(outFile)
                    }
                }
            }
            outFiles
        } finally {
            tempFile.delete()
        }
    }

    suspend fun compressPdf(
        uri: Uri,
        config: PdfCompressionConfig,
        outputPrefix: String = "DocuPix",
        folderName: String = "Exports",
        onProgress: (Float) -> Unit = {}
    ): PdfCompressionResult = withContext(Dispatchers.IO) {
        val originalBytes = fileStorage.getFileSize(uri)
        val baseName = fileStorage.getDisplayName(uri).substringBeforeLast('.')
        val tempFile = fileStorage.copyUriToTemp(uri, "pdf")
        var recompressedCount = 0

        try {
            val outFile = fileStorage.buildOutputFile(
                prefix = outputPrefix,
                tag = "compressed_$baseName",
                extension = "pdf",
                folderName = folderName
            )
            PDDocument.load(tempFile).use { doc ->
                val totalPages = doc.numberOfPages.coerceAtLeast(1)
                for (i in 0 until doc.numberOfPages) {
                    onProgress((i.toFloat() / totalPages) * 0.85f)
                    val page = doc.getPage(i)
                    val resources = page.resources ?: continue
                    for (name in resources.xObjectNames) {
                        val xObj = runCatching { resources.getXObject(name) }.getOrNull()
                        if (xObj is PDImageXObject) {
                            val bmp = runCatching { xObj.image }.getOrNull() ?: continue
                            val maxDim = (config.maxImageDpi * 11).coerceIn(600, 3200)
                            val scaled = if (max(bmp.width, bmp.height) > maxDim) {
                                val factor = maxDim.toFloat() / max(bmp.width, bmp.height).toFloat()
                                BitmapUtils.scaleBilinear(
                                    bmp,
                                    (bmp.width * factor).roundToInt(),
                                    (bmp.height * factor).roundToInt()
                                )
                            } else bmp

                            val newImg = JPEGFactory.createFromImage(
                                doc,
                                scaled,
                                (config.imageQuality / 100f).coerceIn(0.2f, 0.95f)
                            )
                            resources.put(name, newImg)
                            recompressedCount++
                            if (scaled !== bmp) scaled.recycle()
                            if (!bmp.isRecycled) bmp.recycle()
                        }
                    }
                }
                if (config.stripMetadata) {
                    doc.documentCatalog.metadata = null
                    doc.documentInformation.author = null
                    doc.documentInformation.keywords = null
                    doc.documentInformation.subject = null
                }
                onProgress(0.92f)
                doc.save(outFile)
                onProgress(1.0f)

                PdfCompressionResult(
                    outputPath = outFile.absolutePath,
                    fileName = outFile.name,
                    originalBytes = originalBytes,
                    compressedBytes = outFile.length(),
                    pageCount = doc.numberOfPages,
                    recompressedImageCount = recompressedCount
                )
            }
        } finally {
            tempFile.delete()
        }
    }

    suspend fun pdfToImages(
        uri: Uri,
        pageIndicesZeroBased: List<Int>?,
        format: ImageFormatOption,
        dpi: Int = 150,
        outputPrefix: String = "DocuPix",
        folderName: String = "Exports",
        onProgress: (Float) -> Unit = {}
    ): List<File> = withContext(Dispatchers.IO) {
        val tempFile = fileStorage.copyUriToTemp(uri, "pdf")
        val baseName = fileStorage.getDisplayName(uri).substringBeforeLast('.')
        val outFiles = mutableListOf<File>()
        try {
            val pfd = ParcelFileDescriptor.open(tempFile, ParcelFileDescriptor.MODE_READ_ONLY)
            pfd.use { fd ->
                PdfRenderer(fd).use { renderer ->
                    val indices = pageIndicesZeroBased?.filter { it in 0 until renderer.pageCount }
                        ?: (0 until renderer.pageCount).toList()
                    require(indices.isNotEmpty()) { "No valid pages selected." }

                    val scaleFactor = (dpi.toFloat() / 72f).coerceIn(1f, 4.2f)
                    indices.forEachIndexed { pos, pageIdx ->
                        onProgress(pos.toFloat() / indices.size.toFloat())
                        renderer.openPage(pageIdx).use { page ->
                            val w = (page.width * scaleFactor).roundToInt().coerceAtLeast(100)
                            val h = (page.height * scaleFactor).roundToInt().coerceAtLeast(100)
                            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                            val outFile = fileStorage.buildOutputFile(
                                prefix = outputPrefix,
                                tag = "${baseName}_page${pageIdx + 1}",
                                extension = format.extension,
                                folderName = folderName
                            )
                            BitmapUtils.writeBitmapToFile(bmp, outFile, format, 92, Color.WHITE)
                            bmp.recycle()
                            outFiles.add(outFile)
                        }
                    }
                }
            }
            onProgress(1.0f)
            outFiles
        } finally {
            tempFile.delete()
        }
    }

    suspend fun imagesToPdf(
        uris: List<Uri>,
        config: ImageToPdfConfig,
        outputPrefix: String = "DocuPix",
        folderName: String = "Exports",
        onProgress: (Float) -> Unit = {}
    ): File = withContext(Dispatchers.IO) {
        require(uris.isNotEmpty()) { "Select at least 1 image." }
        val outFile = fileStorage.buildOutputFile(
            prefix = outputPrefix,
            tag = "images_${uris.size}p",
            extension = "pdf",
            folderName = folderName
        )

        PDDocument().use { doc ->
            uris.forEachIndexed { index, uri ->
                onProgress(index.toFloat() / uris.size.toFloat())
                val bmp = BitmapUtils.decodeOrientedBitmap(context, uri, maxDimension = 3072)
                try {
                    val pageRect = when (config.pageSize) {
                        PdfPageSizeOption.FIT_IMAGE -> PDRectangle(bmp.width.toFloat(), bmp.height.toFloat())
                        else -> {
                            val w = config.pageSize.widthPt
                            val h = config.pageSize.heightPt
                            if (config.landscape) PDRectangle(h, w) else PDRectangle(w, h)
                        }
                    }
                    val page = PDPage(pageRect)
                    doc.addPage(page)

                    val pdImage = if (bmp.hasAlpha()) {
                        LosslessFactory.createFromImage(doc, bmp)
                    } else {
                        JPEGFactory.createFromImage(doc, bmp, (config.jpegQuality / 100f).coerceIn(0.4f, 0.98f))
                    }

                    val margin = if (config.pageSize == PdfPageSizeOption.FIT_IMAGE) 0f else config.marginPt
                    val availW = (pageRect.width - 2f * margin).coerceAtLeast(20f)
                    val availH = (pageRect.height - 2f * margin).coerceAtLeast(20f)

                    val (drawW, drawH) = when (config.fitMode) {
                        PdfImageFitMode.CONTAIN -> {
                            val scale = min(availW / bmp.width, availH / bmp.height)
                            bmp.width * scale to bmp.height * scale
                        }
                        PdfImageFitMode.COVER -> {
                            val scale = max(availW / bmp.width, availH / bmp.height)
                            bmp.width * scale to bmp.height * scale
                        }
                        PdfImageFitMode.CENTER_ORIGINAL -> {
                            min(availW, bmp.width.toFloat()) to min(availH, bmp.height.toFloat())
                        }
                    }
                    val x = margin + (availW - drawW) / 2f
                    val y = margin + (availH - drawH) / 2f

                    PDPageContentStream(doc, page).use { cs ->
                        cs.drawImage(pdImage, x, y, drawW, drawH)
                    }
                } finally {
                    if (!bmp.isRecycled) bmp.recycle()
                }
            }
            onProgress(0.95f)
            doc.save(outFile)
            onProgress(1.0f)
        }
        outFile
    }

    suspend fun applyPageManagerChanges(
        primaryUri: Uri,
        items: List<PdfPageItem>,
        outputPrefix: String = "DocuPix",
        folderName: String = "Exports"
    ): File = withContext(Dispatchers.IO) {
        require(items.isNotEmpty()) { "Document must contain at least 1 page." }
        val tempPrimary = fileStorage.copyUriToTemp(primaryUri, "pdf")
        val extraFiles = mutableMapOf<Uri, File>()
        val extraDocs = mutableMapOf<Uri, PDDocument>()
        val baseName = fileStorage.getDisplayName(primaryUri).substringBeforeLast('.')

        try {
            val outFile = fileStorage.buildOutputFile(
                prefix = outputPrefix,
                tag = "organized_$baseName",
                extension = "pdf",
                folderName = folderName
            )
            PDDocument.load(tempPrimary).use { primaryDoc ->
                PDDocument().use { outDoc ->
                    items.forEach { item ->
                        if (item.isBlankInserted) {
                            outDoc.addPage(PDPage(PDRectangle.A4))
                        } else {
                            val srcDoc = if (item.sourceUri != null && item.sourceUri != primaryUri) {
                                extraDocs.getOrPut(item.sourceUri) {
                                    val f = fileStorage.copyUriToTemp(item.sourceUri, "pdf")
                                    extraFiles[item.sourceUri] = f
                                    PDDocument.load(f)
                                }
                            } else {
                                primaryDoc
                            }
                            if (item.originalPageIndex in 0 until srcDoc.numberOfPages) {
                                val imported = outDoc.importPage(srcDoc.getPage(item.originalPageIndex))
                                if (item.rotationAdded != 0) {
                                    imported.rotation = (imported.rotation + item.rotationAdded) % 360
                                }
                            }
                        }
                    }
                    outDoc.save(outFile)
                }
            }
            outFile
        } finally {
            extraDocs.values.forEach { runCatching { it.close() } }
            extraFiles.values.forEach { it.delete() }
            tempPrimary.delete()
        }
    }

    suspend fun protectPdf(
        uri: Uri,
        userPassword: String,
        ownerPassword: String,
        allowPrint: Boolean,
        allowModify: Boolean,
        allowExtract: Boolean,
        allowFillForms: Boolean,
        outputPrefix: String = "DocuPix",
        folderName: String = "Exports"
    ): File = withContext(Dispatchers.IO) {
        require(userPassword.isNotBlank() || ownerPassword.isNotBlank()) {
            "Enter a user or owner password."
        }
        val tempFile = fileStorage.copyUriToTemp(uri, "pdf")
        val baseName = fileStorage.getDisplayName(uri).substringBeforeLast('.')
        try {
            val outFile = fileStorage.buildOutputFile(
                prefix = outputPrefix,
                tag = "protected_$baseName",
                extension = "pdf",
                folderName = folderName
            )
            PDDocument.load(tempFile).use { doc ->
                val ap = AccessPermission().apply {
                    setCanPrint(allowPrint)
                    setCanModify(allowModify)
                    setCanExtractContent(allowExtract)
                    setCanFillInForm(allowFillForms)
                    setCanModifyAnnotations(allowModify)
                }
                val effectiveOwner = ownerPassword.ifBlank { userPassword }
                val spp = StandardProtectionPolicy(effectiveOwner, userPassword, ap).apply {
                    encryptionKeyLength = 128
                }
                doc.protect(spp)
                doc.save(outFile)
            }
            outFile
        } finally {
            tempFile.delete()
        }
    }

    suspend fun unlockPdf(
        uri: Uri,
        password: String,
        outputPrefix: String = "DocuPix",
        folderName: String = "Exports"
    ): File = withContext(Dispatchers.IO) {
        require(password.isNotEmpty()) { "Enter the document's current password." }
        val tempFile = fileStorage.copyUriToTemp(uri, "pdf")
        val baseName = fileStorage.getDisplayName(uri).substringBeforeLast('.')
        try {
            val outFile = fileStorage.buildOutputFile(
                prefix = outputPrefix,
                tag = "unlocked_$baseName",
                extension = "pdf",
                folderName = folderName
            )
            PDDocument.load(tempFile, password).use { doc ->
                doc.isAllSecurityToBeRemoved = true
                doc.save(outFile)
            }
            outFile
        } finally {
            tempFile.delete()
        }
    }

    fun parsePageRanges(expr: String, totalPages: Int): List<List<Int>> {
        val groups = mutableListOf<List<Int>>()
        expr.split(",").map { it.trim() }.filter { it.isNotEmpty() }.forEach { part ->
            if (part.contains("-")) {
                val bounds = part.split("-").mapNotNull { it.trim().toIntOrNull() }
                if (bounds.size == 2) {
                    val start = bounds[0].coerceIn(1, totalPages)
                    val end = bounds[1].coerceIn(1, totalPages)
                    if (start <= end) groups.add((start..end).toList())
                }
            } else {
                part.toIntOrNull()?.takeIf { it in 1..totalPages }?.let { groups.add(listOf(it)) }
            }
        }
        return groups
    }
}
