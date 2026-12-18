package com.example

import android.app.Application
import com.example.data.local.DocuPixFileStorage
import com.example.data.local.SettingsDataStore
import com.example.data.local.db.DocuPixDatabase
import com.example.data.repository.ToolkitRepository
import com.example.domain.engine.DocumentConversionEngine
import com.example.domain.engine.ImageCompressionEngine
import com.example.domain.engine.ImageEditorEngine
import com.example.domain.engine.ImageMergerEngine
import com.example.domain.engine.ImageResizerAndConverterEngine
import com.example.domain.engine.OfflineOcrEngine
import com.example.domain.engine.PassportPhotoEngine
import com.example.domain.engine.PdfEditorEngine
import com.example.domain.engine.PdfEngine
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class AppContainer(context: ContextWrapper) {
    private val appContext = context.applicationContext

    val database by lazy { DocuPixDatabase.getInstance(appContext) }
    val settingsStore by lazy { SettingsDataStore(appContext) }
    val fileStorage by lazy { DocuPixFileStorage(appContext) }
    val repository by lazy { ToolkitRepository(database, settingsStore, fileStorage) }

    val imageCompressionEngine by lazy { ImageCompressionEngine(appContext, fileStorage) }
    val imageResizerEngine by lazy { ImageResizerAndConverterEngine(appContext, fileStorage) }
    val passportPhotoEngine by lazy { PassportPhotoEngine(appContext, fileStorage, imageCompressionEngine) }
    val imageEditorEngine by lazy { ImageEditorEngine(appContext, fileStorage) }
    val imageMergerEngine by lazy { ImageMergerEngine(appContext, fileStorage) }
    val pdfEngine by lazy { PdfEngine(appContext, fileStorage) }
    val pdfEditorEngine by lazy { PdfEditorEngine(appContext, fileStorage) }
    val offlineOcrEngine by lazy { OfflineOcrEngine() }
    val documentConversionEngine by lazy {
        DocumentConversionEngine(appContext, fileStorage, offlineOcrEngine)
    }
}

typealias ContextWrapper = android.content.Context

class DocuPixApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(applicationContext)
        container = AppContainer(this)
    }
}
