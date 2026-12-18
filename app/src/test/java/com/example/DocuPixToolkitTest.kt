package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.BUILTIN_PASSPORT_PRESETS
import com.example.core.model.CompressionConfig
import com.example.core.model.DocConversionType
import com.example.core.model.ImageEditState
import com.example.core.model.ImageFilter
import com.example.core.model.ImageFormatOption
import com.example.core.model.ImageMergeConfig
import com.example.core.model.ImageToPdfConfig
import com.example.core.model.InterpolationMethod
import com.example.core.model.MergeLayoutMode
import com.example.core.model.PaperSizePreset
import com.example.core.model.PassportEditParams
import com.example.core.model.PassportSheetConfig
import com.example.core.model.PdfCompressionConfig
import com.example.core.model.PdfDocumentEdits
import com.example.core.model.PdfOverlayElement
import com.example.core.model.PdfPageItem
import com.example.core.model.PdfSplitMode
import com.example.core.model.ResizeConfig
import com.example.core.model.ResizeMode
import com.example.data.local.DocuPixFileStorage
import com.example.domain.engine.BitmapUtils
import com.example.domain.engine.DocumentConversionEngine
import com.example.domain.engine.ImageCompressionEngine
import com.example.domain.engine.ImageEditorEngine
import com.example.domain.engine.ImageMergerEngine
import com.example.domain.engine.ImageResizerAndConverterEngine
import com.example.domain.engine.OfflineOcrEngine
import com.example.domain.engine.PassportPhotoEngine
import com.example.domain.engine.PdfEditorEngine
import com.example.domain.engine.PdfEngine
import com.example.ui.theme.DocuPixTheme
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DocuPixToolkitTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var storage: DocuPixFileStorage

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        PDFBoxResourceLoader.init(context)
        storage = DocuPixFileStorage(context)
    }

    private fun createSampleImageFile(width: Int = 1400, height: Int = 1000, name: String = "sample.png"): File {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)
        val paint = Paint().apply { color = Color.rgb(30, 80, 180) }
        for (i in 0 until 25) {
            c.drawCircle((i * 53f) % width, (i * 71f) % height, 40f, paint)
        }
        val file = File(storage.tempDir, name)
        FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        return file
    }

    @Test
    fun `image compression meets target KB size accurately`() = runTest {
        val engine = ImageCompressionEngine(context, storage)
        val src = createSampleImageFile(1600, 1200, "big_photo.png")
        val targetBytes = 60L * 1024L
        val res = engine.compressToTargetSize(
            uri = Uri.fromFile(src),
            config = CompressionConfig(targetBytes = targetBytes, outputFormat = ImageFormatOption.JPEG)
        )
        val out = File(res.outputPath)
        assertTrue(out.exists())
        assertTrue("Expected compressed bytes <= 60KB, got ${out.length()}", out.length() <= targetBytes)
    }

    @Test
    fun `image resizer and bmp converter produce valid outputs`() = runTest {
        val engine = ImageResizerAndConverterEngine(context, storage)
        val src = createSampleImageFile(800, 600, "src_resize.png")

        val resized = engine.resizeImage(
            Uri.fromFile(src),
            ResizeConfig(
                mode = ResizeMode.BY_DIMENSIONS,
                targetWidth = 300,
                targetHeight = 300,
                maintainAspectRatio = false,
                interpolation = InterpolationMethod.BICUBIC
            )
        )
        assertEquals(300, resized.width)
        assertEquals(300, resized.height)
        assertTrue(resized.outputFile.exists())

        val bmpOutcome = engine.convertImageFormat(
            Uri.fromFile(src),
            ImageFormatOption.BMP
        )
        val bytes = bmpOutcome.outputFile.readBytes()
        assertEquals('B'.code.toByte(), bytes[0])
        assertEquals('M'.code.toByte(), bytes[1])
    }

    @Test
    fun `passport photo studio renders preset dimensions and printable PDF sheet`() = runTest {
        val compEngine = ImageCompressionEngine(context, storage)
        val passportEngine = PassportPhotoEngine(context, storage, compEngine)
        val src = createSampleImageFile(900, 1100, "face.png")

        val params = PassportEditParams(
            preset = BUILTIN_PASSPORT_PRESETS.first(), // India 35x45mm
            dpi = 300,
            replaceBackground = true,
            backgroundColor = Color.WHITE
        )
        val photoFile = passportEngine.exportPassportPhoto(Uri.fromFile(src), params)
        assertTrue(photoFile.exists())
        val decoded = BitmapFactory.decodeFile(photoFile.absolutePath)
        assertEquals(params.preset.widthPx(300), decoded.width)
        assertEquals(params.preset.heightPx(300), decoded.height)

        val sheetPdf = passportEngine.generatePrintableSheet(
            decoded,
            params,
            PassportSheetConfig(paperSize = PaperSizePreset.A4, copiesCount = 6, exportAsPdf = true)
        )
        decoded.recycle()
        assertTrue(sheetPdf.exists())
        assertTrue(sheetPdf.length() > 1000L)
    }

    @Test
    fun `image editor and merger produce edited and collage images`() = runTest {
        val editor = ImageEditorEngine(context, storage)
        val merger = ImageMergerEngine(context, storage)
        val img1 = createSampleImageFile(400, 300, "ed1.png")
        val img2 = createSampleImageFile(400, 300, "ed2.png")

        val edited = editor.exportEditedImage(
            Uri.fromFile(img1),
            ImageEditState(rotation90Count = 1, filter = ImageFilter.SEPIA, watermarkText = "DOCUPIX"),
            ImageFormatOption.JPEG
        )
        assertTrue(edited.exists())

        val collage = merger.exportMergedImage(
            listOf(Uri.fromFile(img1), Uri.fromFile(img2)),
            ImageMergeConfig(layoutMode = MergeLayoutMode.HORIZONTAL_2)
        )
        assertTrue(collage.exists())
    }

    @Test
    fun `pdf engine merges splits compresses manages pages and protects with password`() = runTest {
        val pdfEngine = PdfEngine(context, storage)
        val editorEngine = PdfEditorEngine(context, storage)
        val img1 = createSampleImageFile(600, 800, "p1.png")
        val img2 = createSampleImageFile(600, 800, "p2.png")

        val pdfA = pdfEngine.imagesToPdf(listOf(Uri.fromFile(img1)), ImageToPdfConfig())
        val pdfB = pdfEngine.imagesToPdf(listOf(Uri.fromFile(img2)), ImageToPdfConfig())

        val merged = pdfEngine.mergePdfs(listOf(Uri.fromFile(pdfA), Uri.fromFile(pdfB)))
        PDDocument.load(merged).use { doc ->
            assertEquals(2, doc.numberOfPages)
        }

        val splits = pdfEngine.splitPdf(Uri.fromFile(merged), PdfSplitMode.ALL_PAGES)
        assertEquals(2, splits.size)

        val compressed = pdfEngine.compressPdf(Uri.fromFile(merged), PdfCompressionConfig(imageQuality = 50))
        assertTrue(File(compressed.outputPath).exists())

        val managed = pdfEngine.applyPageManagerChanges(
            Uri.fromFile(merged),
            listOf(
                PdfPageItem(originalPageIndex = 1, rotationAdded = 90),
                PdfPageItem(originalPageIndex = -1, isBlankInserted = true)
            )
        )
        PDDocument.load(managed).use { doc ->
            assertEquals(2, doc.numberOfPages)
        }

        val protectedPdf = pdfEngine.protectPdf(
            Uri.fromFile(merged),
            userPassword = "secret123",
            ownerPassword = "owner123",
            allowPrint = true,
            allowModify = false,
            allowExtract = false,
            allowFillForms = true
        )
        val secInfo = pdfEngine.getPdfInfo(Uri.fromFile(protectedPdf), "secret123")
        assertTrue(secInfo.isEncrypted)

        val unlocked = pdfEngine.unlockPdf(Uri.fromFile(protectedPdf), "secret123")
        val unlockedInfo = pdfEngine.getPdfInfo(Uri.fromFile(unlocked))
        assertFalse(unlockedInfo.isEncrypted)

        val annotated = editorEngine.saveEditedPdf(
            Uri.fromFile(merged),
            PdfDocumentEdits(
                overlays = listOf(
                    PdfOverlayElement.TextItem("t1", 0, "Approved", 0.2f, 0.2f)
                ),
                watermarkText = "CONFIDENTIAL",
                addPageNumbers = true
            )
        )
        assertTrue(annotated.exists())
    }

    @Test
    fun `document converter handles txt, html, docx to pdf and pdf to docx xlsx`() = runTest {
        val converter = DocumentConversionEngine(context, storage, OfflineOcrEngine())
        val txtFile = File(storage.tempDir, "notes.txt").apply {
            writeText("DocuPix Offline Toolkit\nLine 1: Invoice Total 1250\nLine 2: Tax 150")
        }
        val txtPdfReport = converter.convertDocument(Uri.fromFile(txtFile), DocConversionType.TEXT_TO_PDF)
        val txtPdf = File(txtPdfReport.outputPath)
        assertTrue(txtPdf.exists())

        val htmlFile = File(storage.tempDir, "page.html").apply {
            writeText("<h1>Report</h1><p>Offline HTML conversion test.</p>")
        }
        val htmlReport = converter.convertDocument(Uri.fromFile(htmlFile), DocConversionType.HTML_TO_PDF)
        assertTrue(File(htmlReport.outputPath).exists())

        // Create a valid sample DOCX archive
        val docxFile = File(storage.tempDir, "sample.docx")
        ZipOutputStream(FileOutputStream(docxFile)).use { zip ->
            zip.putNextEntry(ZipEntry("[Content_Types].xml"))
            zip.write("""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="xml" ContentType="application/xml"/></Types>""".toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("word/document.xml"))
            zip.write("""<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body><w:p><w:r><w:t>Hello DocuPix Word</w:t></w:r></w:p></w:body></w:document>""".toByteArray())
            zip.closeEntry()
        }
        val docxPdfReport = converter.convertDocument(Uri.fromFile(docxFile), DocConversionType.DOCX_TO_PDF)
        val docxPdf = File(docxPdfReport.outputPath)
        assertTrue(docxPdf.exists())

        val backToDocx = converter.convertDocument(Uri.fromFile(docxPdf), DocConversionType.PDF_TO_DOCX)
        assertTrue(File(backToDocx.outputPath).exists())

        val backToXlsx = converter.convertDocument(Uri.fromFile(txtPdf), DocConversionType.PDF_TO_XLSX)
        assertTrue(File(backToXlsx.outputPath).exists())
    }

    @Test
    fun `home dashboard renders quick actions and navigates to compressor`() {
        composeRule.setContent {
            DocuPixTheme {
                DocuPixRoot()
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("DocuPix Studio").assertIsDisplayed()
        composeRule.onNodeWithTag("quick_action_compress_image").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("1. Select Images (Single or Batch)").assertIsDisplayed()
    }

    @Test
    fun `settings about section mentions built by Rohit Choudhary`() {
        composeRule.setContent {
            DocuPixTheme {
                DocuPixRoot()
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Settings").performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Built by Rohit Choudhary"))
        composeRule.onNodeWithText("Privacy & About DocuPix").assertIsDisplayed()
        composeRule.onNodeWithText("Built by Rohit Choudhary").assertIsDisplayed()
    }
}
