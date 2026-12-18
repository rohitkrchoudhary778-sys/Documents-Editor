package com.example.ui.screens.image

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.core.model.AppResult
import com.example.core.model.CropRectNorm
import com.example.core.model.EditorOverlay
import com.example.core.model.EditorShapeType
import com.example.core.model.ImageEditState
import com.example.core.model.ImageFilter
import com.example.core.model.ImageFormatOption
import com.example.core.model.ToolId
import com.example.data.repository.ToolkitRepository
import com.example.domain.engine.BitmapUtils
import com.example.domain.engine.ImageEditorEngine
import com.example.ui.appViewModel
import com.example.ui.components.AdaptiveStudioLayout
import com.example.ui.components.ColorSwatchRow
import com.example.ui.components.DocuPixTopBar
import com.example.ui.components.OutputFileResultCard
import com.example.ui.components.ProcessingProgressCard
import com.example.ui.components.StudioDropZoneCard
import com.example.ui.components.StudioSectionCard
import com.example.ui.theme.AccentImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class ImageEditorViewModel(
    val repository: ToolkitRepository,
    private val engine: ImageEditorEngine
) : ViewModel() {

    val sourceUri = MutableStateFlow<Uri?>(null)
    val editState = MutableStateFlow(ImageEditState())
    val originalPreview = MutableStateFlow<Bitmap?>(null)
    val editedPreview = MutableStateFlow<Bitmap?>(null)
    val exportState = MutableStateFlow<AppResult<File>>(AppResult.Idle)

    private val undoStack = mutableListOf<ImageEditState>()
    private val redoStack = mutableListOf<ImageEditState>()
    val canUndo = MutableStateFlow(false)
    val canRedo = MutableStateFlow(false)

    private var previewJob: Job? = null

    val isFavourite: StateFlow<Boolean> = repository.favouriteToolIds
        .map { ToolId.IMAGE_EDITOR in it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    fun toggleFavourite(current: Boolean) {
        viewModelScope.launch { repository.toggleFavouriteTool(ToolId.IMAGE_EDITOR, current) }
    }

    fun loadImage(context: Context, uri: Uri) {
        sourceUri.value = uri
        undoStack.clear()
        redoStack.clear()
        canUndo.value = false
        canRedo.value = false
        editState.value = ImageEditState()
        exportState.value = AppResult.Idle
        viewModelScope.launch {
            originalPreview.value = withContext(Dispatchers.IO) {
                BitmapUtils.decodeOrientedBitmap(context, uri, maxDimension = 1000)
            }
            scheduleRenderPreview()
        }
    }

    fun applyChange(transform: (ImageEditState) -> ImageEditState) {
        undoStack.add(editState.value)
        if (undoStack.size > 25) undoStack.removeAt(0)
        redoStack.clear()
        editState.value = transform(editState.value)
        canUndo.value = undoStack.isNotEmpty()
        canRedo.value = false
        scheduleRenderPreview()
    }

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        redoStack.add(editState.value)
        editState.value = prev
        canUndo.value = undoStack.isNotEmpty()
        canRedo.value = redoStack.isNotEmpty()
        scheduleRenderPreview()
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.add(editState.value)
        editState.value = next
        canUndo.value = undoStack.isNotEmpty()
        canRedo.value = redoStack.isNotEmpty()
        scheduleRenderPreview()
    }

    private fun scheduleRenderPreview() {
        val uri = sourceUri.value ?: return
        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            delay(40)
            runCatching { engine.renderPreview(uri, editState.value, maxDimension = 900) }
                .onSuccess { editedPreview.value = it }
        }
    }

    fun export(format: ImageFormatOption) {
        val uri = sourceUri.value ?: return
        viewModelScope.launch {
            exportState.value = AppResult.Loading(0.4f, "Baking non-destructive edits...")
            try {
                val settings = repository.settings.first()
                val out = engine.exportEditedImage(
                    uri = uri,
                    state = editState.value,
                    format = format,
                    quality = settings.defaultCompressionQuality,
                    outputPrefix = settings.fileNamePrefix,
                    folderName = settings.defaultOutputFolderName
                )
                repository.recordOutputFile(
                    toolId = ToolId.IMAGE_EDITOR,
                    inputFileName = repository.fileStorage.getDisplayName(uri),
                    outputFile = out,
                    originalBytes = repository.fileStorage.getFileSize(uri),
                    summaryNote = "Edited (${editState.value.filter.label})"
                )
                exportState.value = AppResult.Success(out)
            } catch (e: Exception) {
                exportState.value = AppResult.Error(e.message ?: "Export failed.", e)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ImageEditorScreen(onBack: () -> Unit) {
    val vm: ImageEditorViewModel = appViewModel {
        ImageEditorViewModel(it.repository, it.imageEditorEngine)
    }
    val context = LocalContext.current
    val sourceUri by vm.sourceUri.collectAsStateWithLifecycle()
    val state by vm.editState.collectAsStateWithLifecycle()
    val origBmp by vm.originalPreview.collectAsStateWithLifecycle()
    val editBmp by vm.editedPreview.collectAsStateWithLifecycle()
    val exportState by vm.exportState.collectAsStateWithLifecycle()
    val canUndo by vm.canUndo.collectAsStateWithLifecycle()
    val canRedo by vm.canRedo.collectAsStateWithLifecycle()
    val isFav by vm.isFavourite.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableIntStateOf(0) }
    var compareOriginal by remember { mutableStateOf(false) }
    var drawModeEnabled by remember { mutableStateOf(false) }
    var drawColor by remember { mutableIntStateOf(Color.Red.toArgb()) }
    var overlayText by remember { mutableStateOf("") }
    var watermarkInput by remember { mutableStateOf(state.watermarkText) }
    var exportFormat by remember { mutableStateOf(ImageFormatOption.JPEG) }

    var canvasSize by remember { mutableStateOf(IntSize(600, 400)) }
    val activeStroke = remember { mutableStateListOf<Pair<Float, Float>>() }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) vm.loadImage(context, uri) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            DocuPixTopBar(
                title = "Image Editor",
                subtitle = "Non-destructive studio",
                onBack = onBack,
                isFavourite = isFav,
                onToggleFavourite = { vm.toggleFavourite(isFav) },
                actions = {
                    IconButton(onClick = { vm.undo() }, enabled = canUndo) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo")
                    }
                    IconButton(onClick = { vm.redo() }, enabled = canRedo) {
                        Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Redo")
                    }
                    IconButton(onClick = { compareOriginal = !compareOriginal }, enabled = sourceUri != null) {
                        Icon(Icons.Filled.Compare, contentDescription = "Toggle before/after")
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
                    if (sourceUri == null) {
                        StudioDropZoneCard(
                            icon = Icons.Filled.AutoFixHigh,
                            title = "Select Photo to Edit",
                            subtitle = "Crop, perspective keystone, 9 tone sliders, filters, freehand draw, text & watermarks.",
                            supportedFormats = listOf("CROP", "FILTERS", "DRAW", "TEXT"),
                            accentColor = AccentImage
                        ) {
                            Button(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                                Icon(Icons.Filled.PhotoLibrary, null)
                                Spacer(Modifier.width(8.dp))
                                Text("Select Image")
                            }
                        }
                    } else {
                        StudioSectionCard {
                            val displayBmp = if (compareOriginal) origBmp else (editBmp ?: origBmp)
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(previewHeight)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0xFF0B1324))
                                    .onSizeChanged { canvasSize = it }
                                    .then(
                                        if (drawModeEnabled) {
                                            Modifier.pointerInput(drawColor) {
                                                detectDragGestures(
                                                    onDragStart = { pos ->
                                                        activeStroke.clear()
                                                        activeStroke.add(
                                                            (pos.x / canvasSize.width.coerceAtLeast(1)) to
                                                                (pos.y / canvasSize.height.coerceAtLeast(1))
                                                        )
                                                    },
                                                    onDrag = { change, _ ->
                                                        change.consume()
                                                        activeStroke.add(
                                                            (change.position.x / canvasSize.width.coerceAtLeast(1)) to
                                                                (change.position.y / canvasSize.height.coerceAtLeast(1))
                                                        )
                                                    },
                                                    onDragEnd = {
                                                        if (activeStroke.size >= 2) {
                                                            vm.applyChange { cur ->
                                                                cur.copy(
                                                                    overlays = cur.overlays + EditorOverlay.DrawStroke(
                                                                        id = UUID.randomUUID().toString(),
                                                                        pointsNorm = activeStroke.toList(),
                                                                        color = drawColor
                                                                    )
                                                                )
                                                            }
                                                        }
                                                        activeStroke.clear()
                                                    }
                                                )
                                            }
                                        } else Modifier
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                displayBmp?.let {
                                    Image(
                                        bitmap = it.asImageBitmap(),
                                        contentDescription = "Edited image preview",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                if (activeStroke.size >= 2) {
                                    Canvas(modifier = Modifier.fillMaxSize()) {
                                        val p = Path().apply {
                                            moveTo(activeStroke.first().first * size.width, activeStroke.first().second * size.height)
                                            activeStroke.drop(1).forEach { lineTo(it.first * size.width, it.second * size.height) }
                                        }
                                        drawPath(
                                            path = p,
                                            color = Color(drawColor),
                                            style = Stroke(width = 7f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                        )
                                    }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                                    modifier = Modifier.weight(1f)
                                ) { Text("Change Photo", maxLines = 1) }
                                OutlinedButton(
                                    onClick = { compareOriginal = !compareOriginal },
                                    modifier = Modifier.weight(1f)
                                ) { Text(if (compareOriginal) "Viewing Original" else "Compare Original", maxLines = 1) }
                            }
                        }
                    }
                }
            },
            controlsPaneContent = {
                if (sourceUri != null) {
                    item {
                        TabRow(selectedTabIndex = selectedTab) {
                            listOf("Transform", "Adjust", "Filters", "Markup").forEachIndexed { idx, label ->
                                Tab(
                                    selected = selectedTab == idx,
                                    onClick = {
                                        selectedTab = idx
                                        drawModeEnabled = false
                                    },
                                    text = { Text(label, maxLines = 1) }
                                )
                            }
                        }
                    }

                    item {
                        StudioSectionCard {
                            when (selectedTab) {
                                0 -> {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        OutlinedButton(
                                            onClick = { vm.applyChange { it.copy(rotation90Count = (it.rotation90Count + 1) % 4) } }
                                        ) {
                                            Icon(Icons.Filled.RotateRight, null)
                                            Spacer(Modifier.width(4.dp))
                                            Text("Rotate 90°")
                                        }
                                        OutlinedButton(
                                            onClick = { vm.applyChange { it.copy(flipHorizontal = !it.flipHorizontal) } }
                                        ) {
                                            Icon(Icons.Filled.Flip, null)
                                            Spacer(Modifier.width(4.dp))
                                            Text("Flip H")
                                        }
                                        OutlinedButton(
                                            onClick = { vm.applyChange { it.copy(flipVertical = !it.flipVertical) } }
                                        ) {
                                            Text("Flip V")
                                        }
                                    }
                                    Text("Crop Frame", style = MaterialTheme.typography.labelLarge)
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        listOf(
                                            "Full" to CropRectNorm(0f, 0f, 1f, 1f),
                                            "Center 80%" to CropRectNorm(0.1f, 0.1f, 0.9f, 0.9f),
                                            "Square 1:1" to CropRectNorm(0.15f, 0.15f, 0.85f, 0.85f),
                                            "16:9 Strip" to CropRectNorm(0f, 0.22f, 1f, 0.78f)
                                        ).forEach { (label, rect) ->
                                            FilterChip(
                                                selected = state.cropRect == rect,
                                                onClick = { vm.applyChange { it.copy(cropRect = rect) } },
                                                label = { Text(label) }
                                            )
                                        }
                                    }
                                    Text("Straighten: ${state.straightenDegrees.toInt()}°", style = MaterialTheme.typography.labelMedium)
                                    Slider(
                                        value = state.straightenDegrees,
                                        onValueChange = { d -> vm.applyChange { it.copy(straightenDegrees = d) } },
                                        valueRange = -25f..25f
                                    )
                                    Text("Perspective Keystone X / Y", style = MaterialTheme.typography.labelMedium)
                                    Slider(
                                        value = state.perspectiveSkewX,
                                        onValueChange = { x -> vm.applyChange { it.copy(perspectiveSkewX = x) } },
                                        valueRange = -0.2f..0.2f
                                    )
                                    Slider(
                                        value = state.perspectiveSkewY,
                                        onValueChange = { y -> vm.applyChange { it.copy(perspectiveSkewY = y) } },
                                        valueRange = -0.2f..0.2f
                                    )
                                }

                                1 -> {
                                    AdjustmentSlider("Brightness", state.adjustments.brightness, -80f..80f) { v ->
                                        vm.applyChange { it.copy(adjustments = it.adjustments.copy(brightness = v)) }
                                    }
                                    AdjustmentSlider("Contrast", state.adjustments.contrast, 0.4f..1.8f) { v ->
                                        vm.applyChange { it.copy(adjustments = it.adjustments.copy(contrast = v)) }
                                    }
                                    AdjustmentSlider("Saturation", state.adjustments.saturation, 0f..2f) { v ->
                                        vm.applyChange { it.copy(adjustments = it.adjustments.copy(saturation = v)) }
                                    }
                                    AdjustmentSlider("Exposure", state.adjustments.exposure, -0.8f..0.8f) { v ->
                                        vm.applyChange { it.copy(adjustments = it.adjustments.copy(exposure = v)) }
                                    }
                                    AdjustmentSlider("Temperature", state.adjustments.temperature, -40f..40f) { v ->
                                        vm.applyChange { it.copy(adjustments = it.adjustments.copy(temperature = v)) }
                                    }
                                    AdjustmentSlider("Sharpness", state.adjustments.sharpness, 0f..1f) { v ->
                                        vm.applyChange { it.copy(adjustments = it.adjustments.copy(sharpness = v)) }
                                    }
                                    AdjustmentSlider("Highlights", state.adjustments.highlights, -40f..40f) { v ->
                                        vm.applyChange { it.copy(adjustments = it.adjustments.copy(highlights = v)) }
                                    }
                                    AdjustmentSlider("Shadows", state.adjustments.shadows, -40f..40f) { v ->
                                        vm.applyChange { it.copy(adjustments = it.adjustments.copy(shadows = v)) }
                                    }
                                    AdjustmentSlider("Gamma", state.adjustments.gamma, 0.5f..1.8f) { v ->
                                        vm.applyChange { it.copy(adjustments = it.adjustments.copy(gamma = v)) }
                                    }
                                }

                                2 -> {
                                    Row(
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        ImageFilter.entries.forEach { f ->
                                            FilterChip(
                                                selected = state.filter == f,
                                                onClick = { vm.applyChange { it.copy(filter = f) } },
                                                label = { Text(f.label) }
                                            )
                                        }
                                    }
                                }

                                3 -> {
                                    FilterChip(
                                        selected = drawModeEnabled,
                                        onClick = { drawModeEnabled = !drawModeEnabled },
                                        label = { Text(if (drawModeEnabled) "Drawing ON (Drag Preview)" else "Freehand Draw") }
                                    )
                                    ColorSwatchRow(
                                        colors = listOf(Color.Red, Color.Yellow, Color.Blue, Color.Green, Color.White, Color.Black),
                                        selectedColor = drawColor,
                                        onSelect = { drawColor = it }
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedTextField(
                                            value = overlayText,
                                            onValueChange = { overlayText = it },
                                            label = { Text("Add Text Label") },
                                            singleLine = true,
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier.weight(1f)
                                        )
                                        Button(
                                            enabled = overlayText.isNotBlank(),
                                            onClick = {
                                                vm.applyChange { cur ->
                                                    cur.copy(
                                                        overlays = cur.overlays + EditorOverlay.TextOverlay(
                                                            id = UUID.randomUUID().toString(),
                                                            text = overlayText,
                                                            xNorm = 0.15f,
                                                            yNorm = 0.5f,
                                                            color = drawColor
                                                        )
                                                    )
                                                }
                                                overlayText = ""
                                            }
                                        ) { Text("Add") }
                                    }
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        EditorShapeType.entries.forEach { st ->
                                            OutlinedButton(onClick = {
                                                vm.applyChange { cur ->
                                                    cur.copy(
                                                        overlays = cur.overlays + EditorOverlay.ShapeOverlay(
                                                            id = UUID.randomUUID().toString(),
                                                            shapeType = st,
                                                            startXNorm = 0.25f,
                                                            startYNorm = 0.25f,
                                                            endXNorm = 0.75f,
                                                            endYNorm = 0.75f,
                                                            color = drawColor
                                                        )
                                                    )
                                                }
                                            }) { Text("+ ${st.label}") }
                                        }
                                    }
                                    Text("Border Width: ${state.borderWidthPx}px", style = MaterialTheme.typography.labelMedium)
                                    Slider(
                                        value = state.borderWidthPx.toFloat(),
                                        onValueChange = { bw -> vm.applyChange { it.copy(borderWidthPx = bw.toInt()) } },
                                        valueRange = 0f..48f
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedTextField(
                                            value = watermarkInput,
                                            onValueChange = { watermarkInput = it },
                                            label = { Text("Watermark Text") },
                                            singleLine = true,
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier.weight(1f)
                                        )
                                        Button(onClick = {
                                            vm.applyChange { it.copy(watermarkText = watermarkInput) }
                                        }) { Text("Apply") }
                                    }
                                }
                            }
                        }
                    }

                    item {
                        StudioSectionCard(title = "Export Edited Photo") {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ImageFormatOption.entries.forEach { fmt ->
                                    FilterChip(selected = exportFormat == fmt, onClick = { exportFormat = fmt }, label = { Text(fmt.name) })
                                }
                            }
                            Button(
                                onClick = { vm.export(exportFormat) },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                            ) {
                                Icon(Icons.Filled.Save, null)
                                Spacer(Modifier.width(8.dp))
                                Text("Export Edited Image")
                            }
                        }
                    }
                }

                when (val r = exportState) {
                    is AppResult.Loading -> item { ProcessingProgressCard(r.progress, r.statusMessage) }
                    is AppResult.Error -> item { Text(r.message, color = MaterialTheme.colorScheme.error) }
                    is AppResult.Success -> item {
                        OutputFileResultCard(
                            file = r.data,
                            originalBytes = null,
                            headline = "Edited Image Saved",
                            fileStorage = vm.repository.fileStorage
                        )
                    }
                    AppResult.Idle -> Unit
                }
            }
        )
    }
}

@Composable
private fun AdjustmentSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Column {
        Text("$label: ${String.format("%.2f", value)}", style = MaterialTheme.typography.labelMedium)
        Slider(value = value, onValueChange = onChange, valueRange = range)
    }
}
