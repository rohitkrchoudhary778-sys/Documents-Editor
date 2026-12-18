package com.example.ui.screens.pdf

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CallSplit
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Merge
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.core.model.AppResult
import com.example.core.model.ImageFormatOption
import com.example.core.model.ImageToPdfConfig
import com.example.core.model.PdfCompressionConfig
import com.example.core.model.PdfCompressionResult
import com.example.core.model.PdfImageFitMode
import com.example.core.model.PdfPageSizeOption
import com.example.core.model.PdfSplitMode
import com.example.core.model.ToolId
import com.example.data.local.formatByteSize
import com.example.data.repository.ToolkitRepository
import com.example.domain.engine.PdfEngine
import com.example.ui.appViewModel
import com.example.ui.components.DocuPixTopBar
import com.example.ui.components.OutputFileResultCard
import com.example.ui.components.ProcessingProgressCard
import com.example.ui.components.ResponsiveScrollPane
import com.example.ui.components.StudioDropZoneCard
import com.example.ui.components.StudioSectionCard
import com.example.ui.theme.AccentPdf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

class PdfBasicViewModel(
    val repository: ToolkitRepository,
    val pdfEngine: PdfEngine
) : ViewModel() {

    val multiUris = MutableStateFlow<List<Uri>>(emptyList())
    val singleUri = MutableStateFlow<Uri?>(null)
    val pageCount = MutableStateFlow(0)
    val thumbnails = MutableStateFlow<List<Bitmap>>(emptyList())
    val filesResult = MutableStateFlow<AppResult<List<File>>>(AppResult.Idle)
    val compressResult = MutableStateFlow<AppResult<PdfCompressionResult>>(AppResult.Idle)

    fun isFav(toolId: ToolId): StateFlow<Boolean> = repository.favouriteToolIds
        .map { toolId in it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    fun toggleFav(toolId: ToolId, current: Boolean) {
        viewModelScope.launch { repository.toggleFavouriteTool(toolId, current) }
    }

    fun addMultipleUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        multiUris.value = multiUris.value + uris
        filesResult.value = AppResult.Idle
    }

    fun moveMulti(idx: Int, delta: Int) {
        val list = multiUris.value.toMutableList()
        val target = idx + delta
        if (idx in list.indices && target in list.indices) {
            val item = list.removeAt(idx)
            list.add(target, item)
            multiUris.value = list
        }
    }

    fun removeMulti(idx: Int) {
        val list = multiUris.value.toMutableList()
        if (idx in list.indices) {
            list.removeAt(idx)
            multiUris.value = list
        }
    }

    fun loadSinglePdf(uri: Uri, loadThumbs: Boolean = true) {
        singleUri.value = uri
        filesResult.value = AppResult.Idle
        compressResult.value = AppResult.Idle
        viewModelScope.launch {
            runCatching {
                val info = pdfEngine.getPdfInfo(uri)
                pageCount.value = info.pageCount
                if (loadThumbs) {
                    thumbnails.value = pdfEngine.renderThumbnails(uri, maxPages = 30, thumbWidth = 180)
                }
            }.onFailure {
                filesResult.value = AppResult.Error(it.message ?: "Unable to read PDF.")
            }
        }
    }

    fun mergePdfs() {
        val uris = multiUris.value
        if (uris.size < 2) return
        viewModelScope.launch {
            filesResult.value = AppResult.Loading(0.1f, "Merging ${uris.size} PDFs...")
            try {
                val s = repository.settings.first()
                val out = pdfEngine.mergePdfs(uris, s.fileNamePrefix, s.defaultOutputFolderName) { p ->
                    filesResult.value = AppResult.Loading(p, "Merging ${uris.size} PDFs...")
                }
                repository.recordOutputFile(
                    ToolId.MERGE_PDF,
                    "${uris.size} PDFs",
                    out,
                    uris.sumOf { repository.fileStorage.getFileSize(it) },
                    "Merged ${uris.size} PDFs"
                )
                filesResult.value = AppResult.Success(listOf(out))
            } catch (e: Exception) {
                filesResult.value = AppResult.Error(e.message ?: "Merge failed.", e)
            }
        }
    }

    fun splitPdf(mode: PdfSplitMode, ranges: String, everyN: Int, selectedPages: Set<Int>) {
        val uri = singleUri.value ?: return
        viewModelScope.launch {
            filesResult.value = AppResult.Loading(0.3f, "Splitting PDF...")
            try {
                val s = repository.settings.first()
                val outs = pdfEngine.splitPdf(
                    uri, mode, ranges, everyN, selectedPages, s.fileNamePrefix, s.defaultOutputFolderName
                )
                val inName = repository.fileStorage.getDisplayName(uri)
                val inSize = repository.fileStorage.getFileSize(uri)
                outs.forEach { f ->
                    repository.recordOutputFile(ToolId.SPLIT_PDF, inName, f, inSize, "Split PDF (${mode.label})")
                }
                filesResult.value = AppResult.Success(outs)
            } catch (e: Exception) {
                filesResult.value = AppResult.Error(e.message ?: "Split failed.", e)
            }
        }
    }

    fun compressPdf(config: PdfCompressionConfig) {
        val uri = singleUri.value ?: return
        viewModelScope.launch {
            compressResult.value = AppResult.Loading(0.1f, "Optimizing PDF embedded images...")
            try {
                val s = repository.settings.first()
                val res = pdfEngine.compressPdf(uri, config, s.fileNamePrefix, s.defaultOutputFolderName) { p ->
                    compressResult.value = AppResult.Loading(p, "Recompressing PDF streams...")
                }
                repository.recordOutputFile(
                    ToolId.COMPRESS_PDF,
                    repository.fileStorage.getDisplayName(uri),
                    File(res.outputPath),
                    res.originalBytes,
                    "Compressed PDF ${formatByteSize(res.originalBytes)} → ${formatByteSize(res.compressedBytes)}"
                )
                compressResult.value = AppResult.Success(res)
            } catch (e: Exception) {
                compressResult.value = AppResult.Error(e.message ?: "Compression failed.", e)
            }
        }
    }

    fun pdfToImages(selectedIndices0: List<Int>?, format: ImageFormatOption, dpi: Int) {
        val uri = singleUri.value ?: return
        viewModelScope.launch {
            filesResult.value = AppResult.Loading(0.1f, "Rendering PDF pages to ${format.name}...")
            try {
                val s = repository.settings.first()
                val outs = pdfEngine.pdfToImages(
                    uri, selectedIndices0, format, dpi, s.fileNamePrefix, s.defaultOutputFolderName
                ) { p ->
                    filesResult.value = AppResult.Loading(p, "Exporting pages (${(p * 100).toInt()}%)...")
                }
                val inName = repository.fileStorage.getDisplayName(uri)
                val inSize = repository.fileStorage.getFileSize(uri)
                outs.forEach { f ->
                    repository.recordOutputFile(ToolId.PDF_TO_IMAGE, inName, f, inSize, "Exported PDF page @ $dpi DPI")
                }
                filesResult.value = AppResult.Success(outs)
            } catch (e: Exception) {
                filesResult.value = AppResult.Error(e.message ?: "Export failed.", e)
            }
        }
    }

    fun imagesToPdf(config: ImageToPdfConfig) {
        val uris = multiUris.value
        if (uris.isEmpty()) return
        viewModelScope.launch {
            filesResult.value = AppResult.Loading(0.1f, "Building PDF from ${uris.size} images...")
            try {
                val s = repository.settings.first()
                val out = pdfEngine.imagesToPdf(uris, config, s.fileNamePrefix, s.defaultOutputFolderName) { p ->
                    filesResult.value = AppResult.Loading(p, "Embedding images (${(p * 100).toInt()}%)...")
                }
                repository.recordOutputFile(
                    ToolId.IMAGE_TO_PDF,
                    "${uris.size} images",
                    out,
                    uris.sumOf { repository.fileStorage.getFileSize(it) },
                    "Image to PDF (${uris.size} pages, ${config.pageSize.name})"
                )
                filesResult.value = AppResult.Success(listOf(out))
            } catch (e: Exception) {
                filesResult.value = AppResult.Error(e.message ?: "Image to PDF failed.", e)
            }
        }
    }
}

@Composable
fun PdfMergerScreen(onBack: () -> Unit) {
    val vm: PdfBasicViewModel = appViewModel { PdfBasicViewModel(it.repository, it.pdfEngine) }
    val uris by vm.multiUris.collectAsStateWithLifecycle()
    val state by vm.filesResult.collectAsStateWithLifecycle()
    val isFav by remember { vm.isFav(ToolId.MERGE_PDF) }.collectAsStateWithLifecycle()

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {
        vm.addMultipleUris(it)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            DocuPixTopBar(
                title = "Merge PDF",
                subtitle = "Combine & reorder 2–50+ PDFs",
                onBack = onBack,
                isFavourite = isFav,
                onToggleFavourite = { vm.toggleFav(ToolId.MERGE_PDF, isFav) }
            )
        }
    ) { padding ->
        ResponsiveScrollPane(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            maxContentWidth = 840.dp
        ) { _, _ ->
            item {
                if (uris.isEmpty()) {
                    StudioDropZoneCard(
                        icon = Icons.Filled.Merge,
                        title = "Add PDF Files to Merge",
                        subtitle = "Combine multiple PDF documents cleanly while preserving vector fonts and links.",
                        supportedFormats = listOf("PDF", "2–50+ FILES", "REORDER"),
                        accentColor = AccentPdf
                    ) {
                        Button(onClick = { picker.launch(arrayOf("application/pdf")) }) {
                            Icon(Icons.Filled.Add, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Select PDF Files")
                        }
                    }
                } else {
                    OutlinedButton(
                        onClick = { picker.launch(arrayOf("application/pdf")) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Filled.Add, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Add More PDFs (${uris.size} queued)")
                    }
                }
            }

            itemsIndexed(uris) { idx, uri ->
                Card(
                    shape = MaterialTheme.shapes.small,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${idx + 1}. ${vm.repository.fileStorage.getDisplayName(uri)}",
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { vm.moveMulti(idx, -1) }, enabled = idx > 0) {
                            Icon(Icons.Filled.ArrowUpward, "Move up")
                        }
                        IconButton(onClick = { vm.moveMulti(idx, 1) }, enabled = idx < uris.lastIndex) {
                            Icon(Icons.Filled.ArrowDownward, "Move down")
                        }
                        IconButton(onClick = { vm.removeMulti(idx) }) {
                            Icon(Icons.Filled.Delete, "Remove")
                        }
                    }
                }
            }

            if (uris.size >= 2) {
                item {
                    Button(
                        onClick = { vm.mergePdfs() },
                        enabled = state !is AppResult.Loading,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                    ) {
                        Icon(Icons.Filled.Merge, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Merge ${uris.size} PDFs")
                    }
                }
            }

            when (val r = state) {
                is AppResult.Loading -> item { ProcessingProgressCard(r.progress, r.statusMessage) }
                is AppResult.Error -> item { Text(r.message, color = MaterialTheme.colorScheme.error) }
                is AppResult.Success -> items(r.data) { file ->
                    OutputFileResultCard(
                        file = file,
                        originalBytes = uris.sumOf { vm.repository.fileStorage.getFileSize(it) },
                        headline = "Merged PDF Created",
                        fileStorage = vm.repository.fileStorage
                    )
                }
                AppResult.Idle -> Unit
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PdfSplitterScreen(onBack: () -> Unit) {
    val vm: PdfBasicViewModel = appViewModel { PdfBasicViewModel(it.repository, it.pdfEngine) }
    val uri by vm.singleUri.collectAsStateWithLifecycle()
    val pageCount by vm.pageCount.collectAsStateWithLifecycle()
    val state by vm.filesResult.collectAsStateWithLifecycle()
    val isFav by remember { vm.isFav(ToolId.SPLIT_PDF) }.collectAsStateWithLifecycle()

    var mode by remember { mutableStateOf(PdfSplitMode.PAGE_RANGES) }
    var rangesExpr by remember { mutableStateOf("1-2") }
    var everyN by remember { mutableStateOf("2") }
    var selectedPages by remember { mutableStateOf(setOf(1)) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) vm.loadSinglePdf(it, loadThumbs = false)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            DocuPixTopBar(
                title = "Split PDF",
                subtitle = "Ranges, extract & fixed chunks",
                onBack = onBack,
                isFavourite = isFav,
                onToggleFavourite = { vm.toggleFav(ToolId.SPLIT_PDF, isFav) }
            )
        }
    ) { padding ->
        ResponsiveScrollPane(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            maxContentWidth = 840.dp
        ) { _, _ ->
            item {
                if (uri == null) {
                    StudioDropZoneCard(
                        icon = Icons.Filled.CallSplit,
                        title = "Select PDF to Split",
                        subtitle = "Split by page ranges, extract individual pages, or divide into fixed page chunks.",
                        supportedFormats = listOf("RANGES", "EXTRACT", "ALL PAGES"),
                        accentColor = AccentPdf
                    ) {
                        Button(onClick = { picker.launch(arrayOf("application/pdf")) }) {
                            Icon(Icons.Filled.PictureAsPdf, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Open PDF Document")
                        }
                    }
                } else {
                    StudioSectionCard(
                        title = vm.repository.fileStorage.getDisplayName(uri!!),
                        stepNumber = "01",
                        subtitle = "$pageCount pages loaded",
                        trailing = {
                            OutlinedButton(onClick = { picker.launch(arrayOf("application/pdf")) }) {
                                Text("Change")
                            }
                        }
                    ) {}
                }
            }

            if (uri != null && pageCount > 0) {
                item {
                    StudioSectionCard(title = "Split Options", stepNumber = "02") {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            PdfSplitMode.entries.forEach { m ->
                                FilterChip(selected = mode == m, onClick = { mode = m }, label = { Text(m.label) })
                            }
                        }

                        when (mode) {
                            PdfSplitMode.PAGE_RANGES -> {
                                OutlinedTextField(
                                    value = rangesExpr,
                                    onValueChange = { rangesExpr = it },
                                    label = { Text("Page Ranges (e.g. 1-3, 5, 7-9)") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            PdfSplitMode.EVERY_N_PAGES -> {
                                OutlinedTextField(
                                    value = everyN,
                                    onValueChange = { everyN = it.filter { c -> c.isDigit() } },
                                    label = { Text("Pages per split chunk") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            PdfSplitMode.EXTRACT_SELECTED -> {
                                Text("Tap pages to extract:", style = MaterialTheme.typography.labelLarge)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    (1..pageCount).forEach { p ->
                                        val sel = p in selectedPages
                                        FilterChip(
                                            selected = sel,
                                            onClick = {
                                                selectedPages = if (sel) selectedPages - p else selectedPages + p
                                            },
                                            label = { Text("P$p") }
                                        )
                                    }
                                }
                            }
                            PdfSplitMode.ALL_PAGES -> {
                                Text("Creates $pageCount separate single-page PDFs.", style = MaterialTheme.typography.bodySmall)
                            }
                        }

                        Button(
                            onClick = { vm.splitPdf(mode, rangesExpr, everyN.toIntOrNull() ?: 2, selectedPages) },
                            enabled = state !is AppResult.Loading,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                        ) {
                            Icon(Icons.Filled.CallSplit, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Split PDF Now")
                        }
                    }
                }
            }

            when (val r = state) {
                is AppResult.Loading -> item { ProcessingProgressCard(r.progress, r.statusMessage) }
                is AppResult.Error -> item { Text(r.message, color = MaterialTheme.colorScheme.error) }
                is AppResult.Success -> items(r.data) { f ->
                    OutputFileResultCard(
                        file = f,
                        originalBytes = null,
                        headline = "Split Output",
                        fileStorage = vm.repository.fileStorage
                    )
                }
                AppResult.Idle -> Unit
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PdfCompressorScreen(onBack: () -> Unit) {
    val vm: PdfBasicViewModel = appViewModel { PdfBasicViewModel(it.repository, it.pdfEngine) }
    val uri by vm.singleUri.collectAsStateWithLifecycle()
    val pageCount by vm.pageCount.collectAsStateWithLifecycle()
    val state by vm.compressResult.collectAsStateWithLifecycle()
    val isFav by remember { vm.isFav(ToolId.COMPRESS_PDF) }.collectAsStateWithLifecycle()

    var quality by remember { mutableIntStateOf(60) }
    var maxDpi by remember { mutableIntStateOf(150) }
    var stripMeta by remember { mutableStateOf(true) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) vm.loadSinglePdf(it, loadThumbs = false)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            DocuPixTopBar(
                title = "Compress PDF",
                subtitle = "Optimize embedded images safely",
                onBack = onBack,
                isFavourite = isFav,
                onToggleFavourite = { vm.toggleFav(ToolId.COMPRESS_PDF, isFav) }
            )
        }
    ) { padding ->
        ResponsiveScrollPane(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            maxContentWidth = 840.dp
        ) { _, _ ->
            item {
                if (uri == null) {
                    StudioDropZoneCard(
                        icon = Icons.Filled.Compress,
                        title = "Select PDF to Compress",
                        subtitle = "Safely downsamples embedded images and strips optional metadata while preserving sharp vector text.",
                        supportedFormats = listOf("72–200 DPI", "LOSSLESS TEXT", "XMP STRIP"),
                        accentColor = AccentPdf
                    ) {
                        Button(onClick = { picker.launch(arrayOf("application/pdf")) }) {
                            Icon(Icons.Filled.PictureAsPdf, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Select PDF Document")
                        }
                    }
                } else {
                    StudioSectionCard(
                        title = vm.repository.fileStorage.getDisplayName(uri!!),
                        stepNumber = "01",
                        subtitle = "$pageCount pages • ${formatByteSize(vm.repository.fileStorage.getFileSize(uri!!))}",
                        trailing = {
                            OutlinedButton(onClick = { picker.launch(arrayOf("application/pdf")) }) {
                                Text("Change")
                            }
                        }
                    ) {}
                }
            }

            if (uri != null) {
                item {
                    StudioSectionCard(title = "Optimization Settings", stepNumber = "02") {
                        Text("Embedded Image Quality: $quality%", style = MaterialTheme.typography.labelLarge)
                        Slider(value = quality.toFloat(), onValueChange = { quality = it.toInt() }, valueRange = 25f..90f)

                        Text("Max Embedded Image DPI", style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(72, 120, 150, 200).forEach { d ->
                                FilterChip(selected = maxDpi == d, onClick = { maxDpi = d }, label = { Text("$d DPI") })
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Strip Optional Metadata", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Removes author/XMP tags while keeping all fonts & text.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Switch(checked = stripMeta, onCheckedChange = { stripMeta = it })
                        }

                        Button(
                            onClick = { vm.compressPdf(PdfCompressionConfig(quality, maxDpi, stripMeta)) },
                            enabled = state !is AppResult.Loading,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                        ) {
                            Icon(Icons.Filled.Compress, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Compress PDF")
                        }
                    }
                }
            }

            when (val r = state) {
                is AppResult.Loading -> item { ProcessingProgressCard(r.progress, r.statusMessage) }
                is AppResult.Error -> item { Text(r.message, color = MaterialTheme.colorScheme.error) }
                is AppResult.Success -> item {
                    OutputFileResultCard(
                        file = File(r.data.outputPath),
                        originalBytes = r.data.originalBytes,
                        headline = "PDF Compressed (${r.data.recompressedImageCount} embedded images optimized)",
                        limitationNote = if (r.data.recompressedImageCount == 0) {
                            "This PDF contains mostly vector text/fonts with no large raster images; fonts and content were preserved intact."
                        } else null,
                        fileStorage = vm.repository.fileStorage
                    )
                }
                AppResult.Idle -> Unit
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PdfToImageScreen(onBack: () -> Unit) {
    val vm: PdfBasicViewModel = appViewModel { PdfBasicViewModel(it.repository, it.pdfEngine) }
    val uri by vm.singleUri.collectAsStateWithLifecycle()
    val thumbs by vm.thumbnails.collectAsStateWithLifecycle()
    val pageCount by vm.pageCount.collectAsStateWithLifecycle()
    val state by vm.filesResult.collectAsStateWithLifecycle()
    val isFav by remember { vm.isFav(ToolId.PDF_TO_IMAGE) }.collectAsStateWithLifecycle()

    var exportAll by remember { mutableStateOf(true) }
    var selectedIndices0 by remember { mutableStateOf(setOf(0)) }
    var format by remember { mutableStateOf(ImageFormatOption.JPEG) }
    var dpi by remember { mutableIntStateOf(150) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) vm.loadSinglePdf(it, loadThumbs = true)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            DocuPixTopBar(
                title = "PDF to Image",
                subtitle = "Export pages as JPEG or PNG",
                onBack = onBack,
                isFavourite = isFav,
                onToggleFavourite = { vm.toggleFav(ToolId.PDF_TO_IMAGE, isFav) }
            )
        }
    ) { padding ->
        ResponsiveScrollPane(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            maxContentWidth = 840.dp
        ) { _, _ ->
            item {
                if (uri == null) {
                    StudioDropZoneCard(
                        icon = Icons.Filled.Collections,
                        title = "Select PDF to Render",
                        subtitle = "Convert all or selected PDF pages to crisp JPEG or PNG images at up to 300 DPI.",
                        supportedFormats = listOf("JPEG", "PNG", "150–300 DPI"),
                        accentColor = AccentPdf
                    ) {
                        Button(onClick = { picker.launch(arrayOf("application/pdf")) }) {
                            Icon(Icons.Filled.PictureAsPdf, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Select PDF")
                        }
                    }
                } else {
                    StudioSectionCard(
                        title = vm.repository.fileStorage.getDisplayName(uri!!),
                        stepNumber = "01",
                        subtitle = "$pageCount pages ready",
                        trailing = {
                            OutlinedButton(onClick = { picker.launch(arrayOf("application/pdf")) }) {
                                Text("Change")
                            }
                        }
                    ) {}
                }
            }

            if (uri != null && pageCount > 0) {
                item {
                    StudioSectionCard(title = "Pages & Export Quality", stepNumber = "02") {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = exportAll, onClick = { exportAll = true }, label = { Text("All Pages ($pageCount)") })
                            FilterChip(selected = !exportAll, onClick = { exportAll = false }, label = { Text("Select Pages") })
                        }
                        if (!exportAll && thumbs.isNotEmpty()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                itemsIndexed(thumbs) { idx, bmp ->
                                    val isSel = idx in selectedIndices0
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .border(
                                                width = if (isSel) 2.5.dp else 1.dp,
                                                color = if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                                shape = RoundedCornerShape(10.dp)
                                            )
                                            .clickable {
                                                selectedIndices0 = if (isSel) selectedIndices0 - idx else selectedIndices0 + idx
                                            }
                                            .padding(6.dp)
                                    ) {
                                        Image(bmp.asImageBitmap(), "Page ${idx + 1}", modifier = Modifier.size(72.dp, 96.dp))
                                        Text("P${idx + 1}", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(ImageFormatOption.JPEG, ImageFormatOption.PNG).forEach { f ->
                                FilterChip(selected = format == f, onClick = { format = f }, label = { Text(f.name) })
                            }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(72, 150, 300).forEach { d ->
                                FilterChip(selected = dpi == d, onClick = { dpi = d }, label = { Text("$d DPI") })
                            }
                        }
                        Button(
                            onClick = {
                                vm.pdfToImages(
                                    if (exportAll) null else selectedIndices0.sorted(),
                                    format,
                                    dpi
                                )
                            },
                            enabled = state !is AppResult.Loading,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                        ) {
                            Icon(Icons.Filled.Collections, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Export Pages as ${format.name}")
                        }
                    }
                }
            }

            when (val r = state) {
                is AppResult.Loading -> item { ProcessingProgressCard(r.progress, r.statusMessage) }
                is AppResult.Error -> item { Text(r.message, color = MaterialTheme.colorScheme.error) }
                is AppResult.Success -> items(r.data) { file ->
                    OutputFileResultCard(
                        file = file,
                        originalBytes = null,
                        headline = "Rendered Page Image",
                        fileStorage = vm.repository.fileStorage
                    )
                }
                AppResult.Idle -> Unit
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ImageToPdfScreen(onBack: () -> Unit) {
    val vm: PdfBasicViewModel = appViewModel { PdfBasicViewModel(it.repository, it.pdfEngine) }
    val uris by vm.multiUris.collectAsStateWithLifecycle()
    val state by vm.filesResult.collectAsStateWithLifecycle()
    val isFav by remember { vm.isFav(ToolId.IMAGE_TO_PDF) }.collectAsStateWithLifecycle()

    var pageSize by remember { mutableStateOf(PdfPageSizeOption.A4) }
    var landscape by remember { mutableStateOf(false) }
    var marginPt by remember { mutableFloatStateOf(24f) }
    var fitMode by remember { mutableStateOf(PdfImageFitMode.CONTAIN) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(40)) {
        vm.addMultipleUris(it)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            DocuPixTopBar(
                title = "Image to PDF",
                subtitle = "Combine & size photos into PDF",
                onBack = onBack,
                isFavourite = isFav,
                onToggleFavourite = { vm.toggleFav(ToolId.IMAGE_TO_PDF, isFav) }
            )
        }
    ) { padding ->
        ResponsiveScrollPane(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            maxContentWidth = 840.dp
        ) { _, _ ->
            item {
                if (uris.isEmpty()) {
                    StudioDropZoneCard(
                        icon = Icons.Filled.PictureAsPdf,
                        title = "Select Images for PDF",
                        subtitle = "Combine photos into A4, Letter, or Fit-to-Image multi-page PDF documents.",
                        supportedFormats = listOf("A4", "LETTER", "MARGINS", "PORTRAIT / LANDSCAPE"),
                        accentColor = AccentPdf
                    ) {
                        Button(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                            Icon(Icons.Filled.PhotoLibrary, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Select Photos")
                        }
                    }
                } else {
                    OutlinedButton(
                        onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Filled.PhotoLibrary, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Add More Images (${uris.size} selected)")
                    }
                }
            }

            itemsIndexed(uris) { idx, uri ->
                Card(
                    shape = MaterialTheme.shapes.small,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${idx + 1}. ${vm.repository.fileStorage.getDisplayName(uri)}",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { vm.moveMulti(idx, -1) }, enabled = idx > 0) { Icon(Icons.Filled.ArrowUpward, "Up") }
                        IconButton(onClick = { vm.moveMulti(idx, 1) }, enabled = idx < uris.lastIndex) { Icon(Icons.Filled.ArrowDownward, "Down") }
                        IconButton(onClick = { vm.removeMulti(idx) }) { Icon(Icons.Filled.Delete, "Remove") }
                    }
                }
            }

            if (uris.isNotEmpty()) {
                item {
                    StudioSectionCard(title = "PDF Page Layout", stepNumber = "02") {
                        Text("Page Size", style = MaterialTheme.typography.labelLarge)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            PdfPageSizeOption.entries.forEach { ps ->
                                FilterChip(selected = pageSize == ps, onClick = { pageSize = ps }, label = { Text(ps.label) })
                            }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = !landscape, onClick = { landscape = false }, label = { Text("Portrait") })
                            FilterChip(selected = landscape, onClick = { landscape = true }, label = { Text("Landscape") })
                        }
                        Text("Margins: ${marginPt.toInt()} pt", style = MaterialTheme.typography.labelMedium)
                        Slider(value = marginPt, onValueChange = { marginPt = it }, valueRange = 0f..64f)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            PdfImageFitMode.entries.forEach { fm ->
                                FilterChip(selected = fitMode == fm, onClick = { fitMode = fm }, label = { Text(fm.label) })
                            }
                        }
                        Button(
                            onClick = { vm.imagesToPdf(ImageToPdfConfig(pageSize, landscape, marginPt, fitMode)) },
                            enabled = state !is AppResult.Loading,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                        ) {
                            Icon(Icons.Filled.PictureAsPdf, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Generate PDF")
                        }
                    }
                }
            }

            when (val r = state) {
                is AppResult.Loading -> item { ProcessingProgressCard(r.progress, r.statusMessage) }
                is AppResult.Error -> item { Text(r.message, color = MaterialTheme.colorScheme.error) }
                is AppResult.Success -> items(r.data) { f ->
                    OutputFileResultCard(
                        file = f,
                        originalBytes = uris.sumOf { vm.repository.fileStorage.getFileSize(it) },
                        headline = "PDF Created from ${uris.size} Image(s)",
                        fileStorage = vm.repository.fileStorage
                    )
                }
                AppResult.Idle -> Unit
            }
        }
    }
}
