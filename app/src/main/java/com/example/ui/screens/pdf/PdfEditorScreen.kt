package com.example.ui.screens.pdf

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.NavigateBefore
import androidx.compose.material.icons.automirrored.filled.NavigateNext
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.core.model.AppResult
import com.example.core.model.PdfDocumentEdits
import com.example.core.model.PdfEditorToolMode
import com.example.core.model.PdfFormFieldInfo
import com.example.core.model.PdfOverlayElement
import com.example.core.model.TextAlignOption
import com.example.core.model.ToolId
import com.example.data.repository.ToolkitRepository
import com.example.domain.engine.PdfEditorEngine
import com.example.domain.engine.PdfEngine
import com.example.ui.appViewModel
import com.example.ui.components.AdaptiveStudioLayout
import com.example.ui.components.ColorSwatchRow
import com.example.ui.components.DocuPixTopBar
import com.example.ui.components.OutputFileResultCard
import com.example.ui.components.ProcessingProgressCard
import com.example.ui.components.SignaturePadDialog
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
import java.util.UUID

class PdfEditorViewModel(
    val repository: ToolkitRepository,
    private val pdfEngine: PdfEngine,
    private val editorEngine: PdfEditorEngine
) : ViewModel() {

    val pdfUri = MutableStateFlow<Uri?>(null)
    val pageCount = MutableStateFlow(0)
    val currentPageIndex = MutableStateFlow(0)
    val currentPageBitmap = MutableStateFlow<Bitmap?>(null)
    val edits = MutableStateFlow(PdfDocumentEdits())
    val pageRotations = MutableStateFlow<Map<Int, Int>>(emptyMap())
    val deletedPages = MutableStateFlow<Set<Int>>(emptySet())
    val cropInsetNorm = MutableStateFlow(0f)
    val formFields = MutableStateFlow<List<PdfFormFieldInfo>>(emptyList())
    val saveState = MutableStateFlow<AppResult<File>>(AppResult.Idle)

    val isFavourite: StateFlow<Boolean> = repository.favouriteToolIds
        .map { ToolId.PDF_EDITOR in it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    fun toggleFavourite(current: Boolean) {
        viewModelScope.launch { repository.toggleFavouriteTool(ToolId.PDF_EDITOR, current) }
    }

    fun openPdf(uri: Uri) {
        pdfUri.value = uri
        currentPageIndex.value = 0
        edits.value = PdfDocumentEdits()
        pageRotations.value = emptyMap()
        deletedPages.value = emptySet()
        cropInsetNorm.value = 0f
        saveState.value = AppResult.Idle
        viewModelScope.launch {
            runCatching {
                val info = pdfEngine.getPdfInfo(uri)
                pageCount.value = info.pageCount
                formFields.value = editorEngine.inspectFormFields(uri)
                loadPage(0)
            }.onFailure {
                saveState.value = AppResult.Error(it.message ?: "Cannot open PDF.")
            }
        }
    }

    fun loadPage(idx: Int) {
        val uri = pdfUri.value ?: return
        val clamped = idx.coerceIn(0, (pageCount.value - 1).coerceAtLeast(0))
        currentPageIndex.value = clamped
        viewModelScope.launch {
            runCatching { pdfEngine.renderPageBitmap(uri, clamped, targetWidth = 960) }
                .onSuccess { currentPageBitmap.value = it }
        }
    }

    fun addOverlay(element: PdfOverlayElement) {
        edits.value = edits.value.copy(overlays = edits.value.overlays + element)
    }

    fun undoLastOverlay() {
        val list = edits.value.overlays
        if (list.isNotEmpty()) {
            edits.value = edits.value.copy(overlays = list.dropLast(1))
        }
    }

    fun rotateCurrentPage() {
        val p = currentPageIndex.value
        val map = pageRotations.value.toMutableMap()
        map[p] = ((map[p] ?: 0) + 90) % 360
        pageRotations.value = map
    }

    fun toggleDeleteCurrentPage() {
        val p = currentPageIndex.value
        val set = deletedPages.value.toMutableSet()
        if (p in set) set.remove(p) else if (set.size < pageCount.value - 1) set.add(p)
        deletedPages.value = set
    }

    fun updateEdits(transform: (PdfDocumentEdits) -> PdfDocumentEdits) {
        edits.value = transform(edits.value)
    }

    fun savePdf() {
        val uri = pdfUri.value ?: return
        viewModelScope.launch {
            saveState.value = AppResult.Loading(0.4f, "Baking annotations, overlays & form fields...")
            try {
                val s = repository.settings.first()
                val out = editorEngine.saveEditedPdf(
                    uri = uri,
                    edits = edits.value,
                    pageRotations = pageRotations.value,
                    deletedPages = deletedPages.value,
                    cropInsetNorm = cropInsetNorm.value,
                    outputPrefix = s.fileNamePrefix,
                    folderName = s.defaultOutputFolderName
                )
                repository.recordOutputFile(
                    ToolId.PDF_EDITOR,
                    repository.fileStorage.getDisplayName(uri),
                    out,
                    repository.fileStorage.getFileSize(uri),
                    "Edited PDF (${edits.value.overlays.size} annotations)"
                )
                saveState.value = AppResult.Success(out)
            } catch (e: Exception) {
                saveState.value = AppResult.Error(e.message ?: "Failed to save edited PDF.", e)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PdfEditorScreen(onBack: () -> Unit) {
    val vm: PdfEditorViewModel = appViewModel {
        PdfEditorViewModel(it.repository, it.pdfEngine, it.pdfEditorEngine)
    }
    val uri by vm.pdfUri.collectAsStateWithLifecycle()
    val pageCount by vm.pageCount.collectAsStateWithLifecycle()
    val pageIdx by vm.currentPageIndex.collectAsStateWithLifecycle()
    val pageBmp by vm.currentPageBitmap.collectAsStateWithLifecycle()
    val edits by vm.edits.collectAsStateWithLifecycle()
    val rotations by vm.pageRotations.collectAsStateWithLifecycle()
    val deleted by vm.deletedPages.collectAsStateWithLifecycle()
    val cropInset by vm.cropInsetNorm.collectAsStateWithLifecycle()
    val formFields by vm.formFields.collectAsStateWithLifecycle()
    val saveState by vm.saveState.collectAsStateWithLifecycle()
    val isFav by vm.isFavourite.collectAsStateWithLifecycle()

    var sectionTab by remember { mutableIntStateOf(0) }
    var activeTool by remember { mutableStateOf(PdfEditorToolMode.PAN_VIEW) }
    var activeColor by remember { mutableIntStateOf(Color(0xFF1D4ED8).toArgb()) }
    var textSizePt by remember { mutableFloatStateOf(14f) }
    var isBold by remember { mutableStateOf(false) }
    var isItalic by remember { mutableStateOf(false) }
    var isUnderline by remember { mutableStateOf(false) }
    var textAlign by remember { mutableStateOf(TextAlignOption.LEFT) }

    var pendingTapNorm by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    var textPromptInput by remember { mutableStateOf("") }
    var showSignaturePad by remember { mutableStateOf(false) }
    var pendingImageStampPath by remember { mutableStateOf<String?>(null) }

    var canvasSize by remember { mutableStateOf(IntSize(600, 800)) }
    val activeDragPoints = remember { mutableStateListOf<Pair<Float, Float>>() }
    var dragStartNorm by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    var dragEndNorm by remember { mutableStateOf<Pair<Float, Float>?>(null) }

    val pdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) vm.openPdf(it)
    }

    val stampImgPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { imgUri ->
        if (imgUri != null) {
            val f = vm.repository.fileStorage.copyUriToTemp(imgUri, "png")
            pendingImageStampPath = f.absolutePath
            activeTool = PdfEditorToolMode.INSERT_IMAGE
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            DocuPixTopBar(
                title = "PDF Editor",
                subtitle = "Annotations, text, signatures & forms",
                onBack = onBack,
                isFavourite = isFav,
                onToggleFavourite = { vm.toggleFavourite(isFav) },
                actions = {
                    IconButton(onClick = { vm.undoLastOverlay() }, enabled = edits.overlays.isNotEmpty()) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo annotation")
                    }
                }
            )
        }
    ) { padding ->
        AdaptiveStudioLayout(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            previewPaneContent = { previewHeight ->
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.18f))
                    ) {
                        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                            Icon(Icons.Filled.Info, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "Adds overlay text, boxes, annotations, signatures, stamps, and fills interactive AcroForm fields without altering underlying PDF font streams.",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }

                item {
                    if (uri == null) {
                        StudioDropZoneCard(
                            icon = Icons.Filled.EditNote,
                            title = "Open PDF to Annotate & Sign",
                            subtitle = "Tap or drag directly on pages to place text, highlights, freehand ink, signatures & watermarks.",
                            supportedFormats = listOf("TEXT", "SIGNATURE", "HIGHLIGHT", "FORMS"),
                            accentColor = AccentPdf
                        ) {
                            Button(onClick = { pdfPicker.launch(arrayOf("application/pdf")) }) {
                                Icon(Icons.Filled.PictureAsPdf, null)
                                Spacer(Modifier.width(8.dp))
                                Text("Open PDF Document")
                            }
                        }
                    } else if (pageCount > 0) {
                        StudioSectionCard(
                            title = vm.repository.fileStorage.getDisplayName(uri!!),
                            subtitle = "Tool: ${activeTool.label} • ${edits.overlays.size} annotation(s)",
                            trailing = {
                                OutlinedButton(onClick = { pdfPicker.launch(arrayOf("application/pdf")) }) {
                                    Text("Change")
                                }
                            }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(onClick = { vm.loadPage(pageIdx - 1) }, enabled = pageIdx > 0) {
                                        Icon(Icons.AutoMirrored.Filled.NavigateBefore, "Previous page")
                                    }
                                    Text(
                                        "Page ${pageIdx + 1} / $pageCount" + if (pageIdx in deleted) " (Del)" else "",
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    IconButton(onClick = { vm.loadPage(pageIdx + 1) }, enabled = pageIdx < pageCount - 1) {
                                        Icon(Icons.AutoMirrored.Filled.NavigateNext, "Next page")
                                    }
                                }
                                Row {
                                    IconButton(onClick = { vm.rotateCurrentPage() }) {
                                        Icon(Icons.Filled.RotateRight, "Rotate page")
                                    }
                                    IconButton(onClick = { vm.toggleDeleteCurrentPage() }) {
                                        Icon(
                                            Icons.Filled.Delete,
                                            "Mark page deleted",
                                            tint = if (pageIdx in deleted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            val bmp = pageBmp
                            val aspect = if (bmp != null && bmp.height > 0) bmp.width.toFloat() / bmp.height.toFloat() else 0.707f
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .heightIn(min = 210.dp, max = previewHeight.coerceAtLeast(300.dp))
                                        .aspectRatio(aspect.coerceIn(0.55f, 1.7f))
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color.White)
                                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                                        .onSizeChanged { canvasSize = it }
                                        .pointerInput(activeTool, pageIdx) {
                                            detectTapGestures { pos ->
                                                val nx = (pos.x / canvasSize.width.coerceAtLeast(1)).coerceIn(0.02f, 0.95f)
                                                val ny = (pos.y / canvasSize.height.coerceAtLeast(1)).coerceIn(0.02f, 0.95f)
                                                when (activeTool) {
                                                    PdfEditorToolMode.ADD_TEXT,
                                                    PdfEditorToolMode.TEXT_BOX,
                                                    PdfEditorToolMode.STICKY_NOTE -> {
                                                        pendingTapNorm = nx to ny
                                                        textPromptInput = ""
                                                    }
                                                    PdfEditorToolMode.SIGNATURE,
                                                    PdfEditorToolMode.INSERT_IMAGE -> {
                                                        pendingImageStampPath?.let { imgPath ->
                                                            vm.addOverlay(
                                                                PdfOverlayElement.ImageStampItem(
                                                                    id = UUID.randomUUID().toString(),
                                                                    pageIndex = pageIdx,
                                                                    imagePath = imgPath,
                                                                    xNorm = nx,
                                                                    yNorm = ny,
                                                                    isSignature = activeTool == PdfEditorToolMode.SIGNATURE
                                                                )
                                                            )
                                                        }
                                                    }
                                                    else -> Unit
                                                }
                                            }
                                        }
                                        .then(
                                            if (activeTool in listOf(
                                                    PdfEditorToolMode.FREEHAND,
                                                    PdfEditorToolMode.HIGHLIGHT,
                                                    PdfEditorToolMode.UNDERLINE,
                                                    PdfEditorToolMode.STRIKETHROUGH,
                                                    PdfEditorToolMode.SHAPE_RECT,
                                                    PdfEditorToolMode.SHAPE_ARROW,
                                                    PdfEditorToolMode.SHAPE_LINE
                                                )
                                            ) {
                                                Modifier.pointerInput(activeTool, pageIdx, activeColor) {
                                                    detectDragGestures(
                                                        onDragStart = { pos ->
                                                            val nx = (pos.x / canvasSize.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                                            val ny = (pos.y / canvasSize.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                                            activeDragPoints.clear()
                                                            activeDragPoints.add(nx to ny)
                                                            dragStartNorm = nx to ny
                                                            dragEndNorm = nx to ny
                                                        },
                                                        onDrag = { change, _ ->
                                                            change.consume()
                                                            val nx = (change.position.x / canvasSize.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                                            val ny = (change.position.y / canvasSize.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                                            activeDragPoints.add(nx to ny)
                                                            dragEndNorm = nx to ny
                                                        },
                                                        onDragEnd = {
                                                            val s = dragStartNorm
                                                            val e = dragEndNorm
                                                            if (activeTool == PdfEditorToolMode.FREEHAND && activeDragPoints.size >= 2) {
                                                                vm.addOverlay(
                                                                    PdfOverlayElement.FreehandItem(
                                                                        id = UUID.randomUUID().toString(),
                                                                        pageIndex = pageIdx,
                                                                        pointsNorm = activeDragPoints.toList(),
                                                                        color = activeColor
                                                                    )
                                                                )
                                                            } else if (s != null && e != null) {
                                                                when (activeTool) {
                                                                    PdfEditorToolMode.HIGHLIGHT,
                                                                    PdfEditorToolMode.UNDERLINE,
                                                                    PdfEditorToolMode.STRIKETHROUGH -> {
                                                                        vm.addOverlay(
                                                                            PdfOverlayElement.MarkupItem(
                                                                                id = UUID.randomUUID().toString(),
                                                                                pageIndex = pageIdx,
                                                                                mode = activeTool,
                                                                                startXNorm = s.first,
                                                                                startYNorm = s.second,
                                                                                endXNorm = e.first,
                                                                                endYNorm = e.second,
                                                                                color = activeColor
                                                                            )
                                                                        )
                                                                    }
                                                                    PdfEditorToolMode.SHAPE_RECT,
                                                                    PdfEditorToolMode.SHAPE_ARROW,
                                                                    PdfEditorToolMode.SHAPE_LINE -> {
                                                                        vm.addOverlay(
                                                                            PdfOverlayElement.ShapeItem(
                                                                                id = UUID.randomUUID().toString(),
                                                                                pageIndex = pageIdx,
                                                                                mode = activeTool,
                                                                                startXNorm = s.first,
                                                                                startYNorm = s.second,
                                                                                endXNorm = e.first,
                                                                                endYNorm = e.second,
                                                                                color = activeColor
                                                                            )
                                                                        )
                                                                    }
                                                                    else -> Unit
                                                                }
                                                            }
                                                            activeDragPoints.clear()
                                                            dragStartNorm = null
                                                            dragEndNorm = null
                                                        }
                                                    )
                                                }
                                            } else Modifier
                                        )
                                ) {
                                    bmp?.let {
                                        Image(
                                            bitmap = it.asImageBitmap(),
                                            contentDescription = "PDF page canvas",
                                            contentScale = ContentScale.FillBounds,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .rotate((rotations[pageIdx] ?: 0).toFloat())
                                        )
                                    }

                                    Canvas(modifier = Modifier.fillMaxSize()) {
                                        val w = size.width
                                        val h = size.height
                                        edits.overlays.filter { it.pageIndex == pageIdx }.forEach { ov ->
                                            when (ov) {
                                                is PdfOverlayElement.FreehandItem -> if (ov.pointsNorm.size >= 2) {
                                                    val p = Path().apply {
                                                        moveTo(ov.pointsNorm.first().first * w, ov.pointsNorm.first().second * h)
                                                        ov.pointsNorm.drop(1).forEach { lineTo(it.first * w, it.second * h) }
                                                    }
                                                    drawPath(p, Color(ov.color), style = Stroke(width = 5f, cap = StrokeCap.Round))
                                                }
                                                is PdfOverlayElement.MarkupItem -> {
                                                    val x1 = minOf(ov.startXNorm, ov.endXNorm) * w
                                                    val x2 = maxOf(ov.startXNorm, ov.endXNorm) * w
                                                    val y1 = minOf(ov.startYNorm, ov.endYNorm) * h
                                                    val y2 = maxOf(ov.startYNorm, ov.endYNorm) * h
                                                    when (ov.mode) {
                                                        PdfEditorToolMode.HIGHLIGHT -> drawRect(
                                                            Color(ov.color).copy(alpha = 0.35f),
                                                            topLeft = Offset(x1, y1),
                                                            size = Size((x2 - x1).coerceAtLeast(16f), (y2 - y1).coerceAtLeast(18f))
                                                        )
                                                        PdfEditorToolMode.UNDERLINE -> drawLine(Color(ov.color), Offset(x1, y2), Offset(x2, y2), 4f)
                                                        PdfEditorToolMode.STRIKETHROUGH -> drawLine(Color(ov.color), Offset(x1, (y1 + y2) / 2f), Offset(x2, (y1 + y2) / 2f), 4f)
                                                        else -> Unit
                                                    }
                                                }
                                                is PdfOverlayElement.ShapeItem -> {
                                                    val x1 = ov.startXNorm * w
                                                    val y1 = ov.startYNorm * h
                                                    val x2 = ov.endXNorm * w
                                                    val y2 = ov.endYNorm * h
                                                    when (ov.mode) {
                                                        PdfEditorToolMode.SHAPE_RECT -> drawRect(
                                                            Color(ov.color),
                                                            topLeft = Offset(minOf(x1, x2), minOf(y1, y2)),
                                                            size = Size(kotlin.math.abs(x2 - x1), kotlin.math.abs(y2 - y1)),
                                                            style = Stroke(4f)
                                                        )
                                                        else -> drawLine(Color(ov.color), Offset(x1, y1), Offset(x2, y2), 4f)
                                                    }
                                                }
                                                is PdfOverlayElement.TextItem -> {
                                                    drawCircle(Color(ov.color), radius = 7f, center = Offset(ov.xNorm * w, ov.yNorm * h))
                                                }
                                                is PdfOverlayElement.StickyNoteItem -> {
                                                    drawRect(Color(0xFFFDE047), topLeft = Offset(ov.xNorm * w, ov.yNorm * h), size = Size(24f, 24f))
                                                }
                                                is PdfOverlayElement.ImageStampItem -> {
                                                    drawRect(
                                                        Color(0xFF2563EB),
                                                        topLeft = Offset(ov.xNorm * w, ov.yNorm * h),
                                                        size = Size(ov.widthNorm * w, ov.heightNorm * h),
                                                        style = Stroke(3f)
                                                    )
                                                }
                                            }
                                        }
                                        // Active in-progress drag preview
                                        if (activeTool == PdfEditorToolMode.FREEHAND && activeDragPoints.size >= 2) {
                                            val p = Path().apply {
                                                moveTo(activeDragPoints.first().first * w, activeDragPoints.first().second * h)
                                                activeDragPoints.drop(1).forEach { lineTo(it.first * w, it.second * h) }
                                            }
                                            drawPath(p, Color(activeColor), style = Stroke(width = 5f, cap = StrokeCap.Round))
                                        } else if (dragStartNorm != null && dragEndNorm != null) {
                                            val x1 = dragStartNorm!!.first * w
                                            val y1 = dragStartNorm!!.second * h
                                            val x2 = dragEndNorm!!.first * w
                                            val y2 = dragEndNorm!!.second * h
                                            drawRect(
                                                Color(activeColor).copy(alpha = 0.25f),
                                                topLeft = Offset(minOf(x1, x2), minOf(y1, y2)),
                                                size = Size(kotlin.math.abs(x2 - x1), kotlin.math.abs(y2 - y1))
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            controlsPaneContent = {
                if (uri != null && pageCount > 0) {
                    item {
                        TabRow(selectedTabIndex = sectionTab) {
                            Tab(selected = sectionTab == 0, onClick = { sectionTab = 0 }, text = { Text("Annotate") })
                            Tab(selected = sectionTab == 1, onClick = { sectionTab = 1 }, text = { Text("Document") })
                            Tab(selected = sectionTab == 2, onClick = { sectionTab = 2 }, text = { Text("Forms (${formFields.size})") })
                        }
                    }

                    item {
                        StudioSectionCard {
                            when (sectionTab) {
                                0 -> {
                                    Text("Select Tool & Tap/Drag on Page", style = MaterialTheme.typography.titleSmall)
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        PdfEditorToolMode.entries.forEach { mode ->
                                            FilterChip(
                                                selected = activeTool == mode,
                                                onClick = {
                                                    when (mode) {
                                                        PdfEditorToolMode.SIGNATURE -> showSignaturePad = true
                                                        PdfEditorToolMode.INSERT_IMAGE -> stampImgPicker.launch(
                                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                                        )
                                                        else -> activeTool = mode
                                                    }
                                                },
                                                label = { Text(mode.label) }
                                            )
                                        }
                                    }
                                    ColorSwatchRow(
                                        colors = listOf(Color(0xFF1D4ED8), Color.Red, Color(0xFFEAB308), Color(0xFF16A34A), Color.Black),
                                        selectedColor = activeColor,
                                        onSelect = { activeColor = it }
                                    )
                                    if (activeTool == PdfEditorToolMode.ADD_TEXT || activeTool == PdfEditorToolMode.TEXT_BOX) {
                                        Text("Text Size: ${textSizePt.toInt()}pt", style = MaterialTheme.typography.labelMedium)
                                        Slider(value = textSizePt, onValueChange = { textSizePt = it }, valueRange = 8f..36f)
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            FilterChip(selected = isBold, onClick = { isBold = !isBold }, label = { Text("Bold") })
                                            FilterChip(selected = isItalic, onClick = { isItalic = !isItalic }, label = { Text("Italic") })
                                            FilterChip(selected = isUnderline, onClick = { isUnderline = !isUnderline }, label = { Text("Underline") })
                                        }
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            TextAlignOption.entries.forEach { al ->
                                                FilterChip(selected = textAlign == al, onClick = { textAlign = al }, label = { Text(al.label) })
                                            }
                                        }
                                    }
                                }

                                1 -> {
                                    OutlinedTextField(
                                        value = edits.watermarkText,
                                        onValueChange = { w -> vm.updateEdits { it.copy(watermarkText = w) } },
                                        label = { Text("Diagonal Watermark (All Pages)") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    OutlinedTextField(
                                        value = edits.headerText,
                                        onValueChange = { h -> vm.updateEdits { it.copy(headerText = h) } },
                                        label = { Text("Header Text") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    OutlinedTextField(
                                        value = edits.footerText,
                                        onValueChange = { f -> vm.updateEdits { it.copy(footerText = f) } },
                                        label = { Text("Footer Text") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Add Page Numbers", style = MaterialTheme.typography.bodyMedium)
                                        Switch(
                                            checked = edits.addPageNumbers,
                                            onCheckedChange = { pn -> vm.updateEdits { it.copy(addPageNumbers = pn) } }
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Add Date & Time Stamp", style = MaterialTheme.typography.bodyMedium)
                                        Switch(
                                            checked = edits.addDateTimeStamp,
                                            onCheckedChange = { dt -> vm.updateEdits { it.copy(addDateTimeStamp = dt) } }
                                        )
                                    }
                                    Text("Crop Margin Inset: ${(cropInset * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
                                    Slider(
                                        value = cropInset,
                                        onValueChange = { vm.cropInsetNorm.value = it },
                                        valueRange = 0f..0.2f
                                    )
                                }

                                2 -> {
                                    if (formFields.isEmpty()) {
                                        Text(
                                            "No interactive AcroForm fields detected in this PDF. Use 'Text Box' in Annotate to place overlay text onto static forms.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else {
                                        formFields.forEach { field ->
                                            if (field.isCheckbox) {
                                                val checked = edits.checkboxValues[field.fullyQualifiedName] ?: field.isChecked
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Checkbox(
                                                        checked = checked,
                                                        onCheckedChange = { chk ->
                                                            vm.updateEdits {
                                                                it.copy(checkboxValues = it.checkboxValues + (field.fullyQualifiedName to chk))
                                                            }
                                                        }
                                                    )
                                                    Text(field.fullyQualifiedName, style = MaterialTheme.typography.bodyMedium)
                                                }
                                            } else {
                                                val v = edits.formValues[field.fullyQualifiedName] ?: field.currentValue
                                                OutlinedTextField(
                                                    value = v,
                                                    onValueChange = { txt ->
                                                        vm.updateEdits {
                                                            it.copy(formValues = it.formValues + (field.fullyQualifiedName to txt))
                                                        }
                                                    },
                                                    label = { Text(field.fullyQualifiedName) },
                                                    singleLine = true,
                                                    shape = RoundedCornerShape(14.dp),
                                                    modifier = Modifier.fillMaxWidth()
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            Button(
                                onClick = { vm.savePdf() },
                                enabled = saveState !is AppResult.Loading,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                            ) {
                                Icon(Icons.Filled.Save, null)
                                Spacer(Modifier.width(8.dp))
                                Text("Save Edited PDF")
                            }
                        }
                    }
                }

                when (val r = saveState) {
                    is AppResult.Loading -> item { ProcessingProgressCard(r.progress, r.statusMessage) }
                    is AppResult.Error -> item { Text(r.message, color = MaterialTheme.colorScheme.error) }
                    is AppResult.Success -> item {
                        OutputFileResultCard(
                            file = r.data,
                            originalBytes = uri?.let { vm.repository.fileStorage.getFileSize(it) },
                            headline = "Edited PDF Saved",
                            fileStorage = vm.repository.fileStorage
                        )
                    }
                    AppResult.Idle -> Unit
                }
            }
        )
    }

    pendingTapNorm?.let { (nx, ny) ->
        AlertDialog(
            onDismissRequest = { pendingTapNorm = null },
            title = { Text(if (activeTool == PdfEditorToolMode.STICKY_NOTE) "Add Sticky Note" else "Enter Text") },
            text = {
                OutlinedTextField(
                    value = textPromptInput,
                    onValueChange = { textPromptInput = it },
                    label = { Text("Content") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            dismissButton = { TextButton(onClick = { pendingTapNorm = null }) { Text("Cancel") } },
            confirmButton = {
                Button(
                    enabled = textPromptInput.isNotBlank(),
                    onClick = {
                        if (activeTool == PdfEditorToolMode.STICKY_NOTE) {
                            vm.addOverlay(
                                PdfOverlayElement.StickyNoteItem(
                                    id = UUID.randomUUID().toString(),
                                    pageIndex = pageIdx,
                                    xNorm = nx,
                                    yNorm = ny,
                                    comment = textPromptInput
                                )
                            )
                        } else {
                            vm.addOverlay(
                                PdfOverlayElement.TextItem(
                                    id = UUID.randomUUID().toString(),
                                    pageIndex = pageIdx,
                                    text = textPromptInput,
                                    xNorm = nx,
                                    yNorm = ny,
                                    fontSizePt = textSizePt,
                                    color = activeColor,
                                    isBold = isBold,
                                    isItalic = isItalic,
                                    isUnderline = isUnderline,
                                    align = textAlign,
                                    isBoxed = activeTool == PdfEditorToolMode.TEXT_BOX
                                )
                            )
                        }
                        pendingTapNorm = null
                    }
                ) { Text("Place") }
            }
        )
    }

    if (showSignaturePad) {
        SignaturePadDialog(
            fileStorage = vm.repository.fileStorage,
            onDismiss = { showSignaturePad = false },
            onSignatureSaved = { sigFile ->
                pendingImageStampPath = sigFile.absolutePath
                activeTool = PdfEditorToolMode.SIGNATURE
                showSignaturePad = false
            }
        )
    }
}
