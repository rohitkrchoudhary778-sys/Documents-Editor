package com.example.ui.screens.passport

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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.core.model.AppResult
import com.example.core.model.BUILTIN_PASSPORT_PRESETS
import com.example.core.model.ImageFormatOption
import com.example.core.model.PaperSizePreset
import com.example.core.model.PassportEditParams
import com.example.core.model.PassportPreset
import com.example.core.model.PassportSheetConfig
import com.example.core.model.ToolId
import com.example.data.repository.ToolkitRepository
import com.example.domain.engine.PassportPhotoEngine
import com.example.ui.appViewModel
import com.example.ui.components.AdaptiveStudioLayout
import com.example.ui.components.ColorSwatchRow
import com.example.ui.components.DocuPixTopBar
import com.example.ui.components.OutputFileResultCard
import com.example.ui.components.ProcessingProgressCard
import com.example.ui.components.StudioDropZoneCard
import com.example.ui.components.StudioSectionCard
import com.example.ui.theme.AccentPassport
import com.example.ui.theme.JetBrainsMonoFontFamily
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

class PassportStudioViewModel(
    val repository: ToolkitRepository,
    private val engine: PassportPhotoEngine
) : ViewModel() {

    val presets: StateFlow<List<PassportPreset>> = repository.allPassportPresets.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        BUILTIN_PASSPORT_PRESETS
    )

    val isFavourite: StateFlow<Boolean> = repository.favouriteToolIds
        .map { ToolId.PASSPORT_PHOTO in it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val sourceUri = MutableStateFlow<Uri?>(null)
    val params = MutableStateFlow(PassportEditParams())
    val previewBitmap = MutableStateFlow<Bitmap?>(null)
    val exportState = MutableStateFlow<AppResult<File>>(AppResult.Idle)

    fun toggleFavourite(current: Boolean) {
        viewModelScope.launch { repository.toggleFavouriteTool(ToolId.PASSPORT_PHOTO, current) }
    }

    fun setSource(uri: Uri) {
        sourceUri.value = uri
        exportState.value = AppResult.Idle
        refreshPreview()
    }

    fun updateParams(transform: (PassportEditParams) -> PassportEditParams) {
        params.value = transform(params.value)
        refreshPreview()
    }

    private fun refreshPreview() {
        val uri = sourceUri.value ?: return
        viewModelScope.launch {
            runCatching {
                engine.renderPassportPhotoBitmap(uri, params.value, previewMaxDim = 600)
            }.onSuccess { bmp ->
                previewBitmap.value = bmp
            }
        }
    }

    fun saveCustomPreset(name: String, widthMm: Float, heightMm: Float) {
        viewModelScope.launch {
            repository.saveCustomPassportPreset(name, widthMm, heightMm, "Custom portal dimension")
        }
    }

    fun exportSinglePhoto() {
        val uri = sourceUri.value ?: return
        viewModelScope.launch {
            exportState.value = AppResult.Loading(0.4f, "Rendering passport photograph...")
            try {
                val settings = repository.settings.first()
                val out = engine.exportPassportPhoto(
                    uri = uri,
                    params = params.value,
                    outputPrefix = settings.fileNamePrefix,
                    folderName = settings.defaultOutputFolderName
                )
                repository.recordOutputFile(
                    toolId = ToolId.PASSPORT_PHOTO,
                    inputFileName = repository.fileStorage.getDisplayName(uri),
                    outputFile = out,
                    originalBytes = repository.fileStorage.getFileSize(uri),
                    summaryNote = "Passport ${params.value.preset.name} (${params.value.dpi} DPI)"
                )
                exportState.value = AppResult.Success(out)
            } catch (e: Exception) {
                exportState.value = AppResult.Error(e.message ?: "Export failed.", e)
            }
        }
    }

    fun exportPrintableSheet(sheetConfig: PassportSheetConfig) {
        val uri = sourceUri.value ?: return
        viewModelScope.launch {
            exportState.value = AppResult.Loading(0.3f, "Generating printable photo sheet...")
            try {
                val settings = repository.settings.first()
                val single = engine.renderPassportPhotoBitmap(uri, params.value, previewMaxDim = null)
                val out = engine.generatePrintableSheet(
                    passportPhotoBitmap = single,
                    params = params.value,
                    sheetConfig = sheetConfig,
                    outputPrefix = settings.fileNamePrefix,
                    folderName = settings.defaultOutputFolderName
                )
                single.recycle()
                repository.recordOutputFile(
                    toolId = ToolId.PASSPORT_PHOTO,
                    inputFileName = repository.fileStorage.getDisplayName(uri),
                    outputFile = out,
                    originalBytes = repository.fileStorage.getFileSize(uri),
                    summaryNote = "Passport Sheet ${sheetConfig.copiesCount}x on ${sheetConfig.paperSize.name}"
                )
                exportState.value = AppResult.Success(out)
            } catch (e: Exception) {
                exportState.value = AppResult.Error(e.message ?: "Sheet export failed.", e)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PassportStudioScreen(onBack: () -> Unit) {
    val vm: PassportStudioViewModel = appViewModel {
        PassportStudioViewModel(it.repository, it.passportPhotoEngine)
    }
    val presets by vm.presets.collectAsStateWithLifecycle()
    val sourceUri by vm.sourceUri.collectAsStateWithLifecycle()
    val params by vm.params.collectAsStateWithLifecycle()
    val preview by vm.previewBitmap.collectAsStateWithLifecycle()
    val exportState by vm.exportState.collectAsStateWithLifecycle()
    val isFav by vm.isFavourite.collectAsStateWithLifecycle()

    var showGuideOverlay by remember { mutableStateOf(true) }
    var showCustomDialog by remember { mutableStateOf(false) }
    var customName by remember { mutableStateOf("Visa 50×70 mm") }
    var customW by remember { mutableStateOf("50") }
    var customH by remember { mutableStateOf("70") }
    var targetKbText by remember { mutableStateOf("") }

    var paperSize by remember { mutableStateOf(PaperSizePreset.A4) }
    var copiesCount by remember { mutableIntStateOf(8) }
    var exportSheetPdf by remember { mutableStateOf(true) }
    var cutGuides by remember { mutableStateOf(true) }

    val galleryPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) vm.setSource(uri) }

    var pendingCameraFile by remember { mutableStateOf<File?>(null) }
    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val f = pendingCameraFile
        if (success && f != null && f.exists()) {
            vm.setSource(Uri.fromFile(f))
        }
    }

    LaunchedEffect(targetKbText) {
        val kb = targetKbText.toLongOrNull()
        vm.updateParams { it.copy(targetMaxBytes = kb?.takeIf { k -> k >= 5L }?.times(1024L)) }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            DocuPixTopBar(
                title = "Passport Studio",
                subtitle = "Configurable official ID dimensions & sheets",
                onBack = onBack,
                isFavourite = isFav,
                onToggleFavourite = { vm.toggleFavourite(isFav) }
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
                                "Presets are configurable starting points. Official biometric, head-height, and background rules vary by portal—always verify target requirements before submitting.",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }

                item {
                    if (preview == null) {
                        StudioDropZoneCard(
                            icon = Icons.Filled.Badge,
                            title = "Capture or Import Portrait",
                            subtitle = "Align face inside framing guides, clean plain background, and print A4 / 4×6 sheets.",
                            supportedFormats = listOf("35×45 mm", "2×2 in", "300 DPI", "A4 SHEET"),
                            accentColor = AccentPassport
                        ) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        galleryPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                    }
                                ) {
                                    Icon(Icons.Filled.PhotoLibrary, null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Gallery")
                                }
                                OutlinedButton(
                                    onClick = {
                                        val temp = vm.repository.fileStorage.createTempFile("cam_passport", "jpg")
                                        pendingCameraFile = temp
                                        val camUri = vm.repository.fileStorage.getShareUri(temp)
                                        cameraLauncher.launch(camUri)
                                    }
                                ) {
                                    Icon(Icons.Filled.CameraAlt, null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Camera")
                                }
                            }
                        }
                    } else {
                        StudioSectionCard(
                            title = "Studio Framing Preview",
                            subtitle = "${params.preset.widthPx(params.dpi)} × ${params.preset.heightPx(params.dpi)} px @ ${params.dpi} DPI",
                            trailing = {
                                FilterChip(
                                    selected = showGuideOverlay,
                                    onClick = { showGuideOverlay = !showGuideOverlay },
                                    label = { Text("Guides") }
                                )
                            }
                        ) {
                            val ratio = (params.preset.widthMm / params.preset.heightMm).coerceIn(0.6f, 1.4f)
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .heightIn(min = 190.dp, max = previewHeight)
                                        .height(previewHeight)
                                        .aspectRatio(ratio)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color.White)
                                        .border(1.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Image(
                                        bitmap = preview!!.asImageBitmap(),
                                        contentDescription = "Passport photo preview",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    if (showGuideOverlay) {
                                        Canvas(modifier = Modifier.fillMaxSize()) {
                                            val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                                            // Eye-line & shoulder framing guides
                                            drawLine(
                                                color = Color(0xAA2563EB),
                                                start = Offset(0f, size.height * 0.42f),
                                                end = Offset(size.width, size.height * 0.42f),
                                                strokeWidth = 2f,
                                                pathEffect = dash
                                            )
                                            // Oval head contour guide
                                            drawOval(
                                                color = Color(0xAA7C3AED),
                                                topLeft = Offset(size.width * 0.24f, size.height * 0.14f),
                                                size = Size(size.width * 0.52f, size.height * 0.58f),
                                                style = Stroke(width = 2.5f, pathEffect = dash)
                                            )
                                        }
                                    }
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            galleryPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                        }
                                    ) {
                                        Icon(Icons.Filled.PhotoLibrary, null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Gallery")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            val temp = vm.repository.fileStorage.createTempFile("cam_passport", "jpg")
                                            pendingCameraFile = temp
                                            val camUri = vm.repository.fileStorage.getShareUri(temp)
                                            cameraLauncher.launch(camUri)
                                        }
                                    ) {
                                        Icon(Icons.Filled.CameraAlt, null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Retake")
                                    }
                                }
                            }
                        }
                    }
                }
            },
            controlsPaneContent = {
                item {
                    StudioSectionCard(
                        title = "Dimensions & DPI",
                        stepNumber = "01",
                        trailing = {
                            TextButton(onClick = { showCustomDialog = true }) {
                                Icon(Icons.Filled.Add, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Custom")
                            }
                        }
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            presets.forEach { p ->
                                FilterChip(
                                    selected = params.preset.id == p.id,
                                    onClick = { vm.updateParams { cur -> cur.copy(preset = p) } },
                                    label = { Text(p.name) }
                                )
                            }
                        }

                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(200, 300, 600).forEach { d ->
                                FilterChip(
                                    selected = params.dpi == d,
                                    onClick = { vm.updateParams { cur -> cur.copy(dpi = d) } },
                                    label = { Text("$d DPI") }
                                )
                            }
                        }
                    }
                }

                if (sourceUri != null) {
                    item {
                        StudioSectionCard(title = "Face Framing & Lighting", stepNumber = "02") {
                            Text("Zoom: ${String.format("%.2fx", params.zoom)}", style = MaterialTheme.typography.labelMedium)
                            Slider(value = params.zoom, onValueChange = { z -> vm.updateParams { it.copy(zoom = z) } }, valueRange = 0.6f..2.6f)

                            Text("Horizontal / Vertical Position", style = MaterialTheme.typography.labelMedium)
                            Slider(value = params.panXNorm, onValueChange = { x -> vm.updateParams { it.copy(panXNorm = x) } }, valueRange = -1f..1f)
                            Slider(value = params.panYNorm, onValueChange = { y -> vm.updateParams { it.copy(panYNorm = y) } }, valueRange = -1f..1f)

                            Text("Rotate: ${params.rotationDegrees.toInt()}°", style = MaterialTheme.typography.labelMedium)
                            Slider(value = params.rotationDegrees, onValueChange = { r -> vm.updateParams { it.copy(rotationDegrees = r) } }, valueRange = -45f..45f)

                            Text("Brightness: ${params.brightness.toInt()}", style = MaterialTheme.typography.labelMedium)
                            Slider(value = params.brightness, onValueChange = { b -> vm.updateParams { it.copy(brightness = b) } }, valueRange = -40f..40f)

                            Text("Contrast: ${String.format("%.2f", params.contrast)}", style = MaterialTheme.typography.labelMedium)
                            Slider(value = params.contrast, onValueChange = { c -> vm.updateParams { it.copy(contrast = c) } }, valueRange = 0.7f..1.5f)

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Replace Plain Background", style = MaterialTheme.typography.titleSmall)
                                Switch(
                                    checked = params.replaceBackground,
                                    onCheckedChange = { r -> vm.updateParams { it.copy(replaceBackground = r) } }
                                )
                            }
                            if (params.replaceBackground) {
                                ColorSwatchRow(
                                    colors = listOf(Color.White, Color(0xFFE0F2FE), Color(0xFFF1F5F9), Color(0xFFDBEAFE), Color(0xFFFEF3C7)),
                                    selectedColor = params.backgroundColor,
                                    onSelect = { col -> vm.updateParams { it.copy(backgroundColor = col) } }
                                )
                                Text("Edge Tolerance", style = MaterialTheme.typography.labelMedium)
                                Slider(
                                    value = params.backgroundTolerance,
                                    onValueChange = { tol -> vm.updateParams { it.copy(backgroundTolerance = tol) } },
                                    valueRange = 0.08f..0.48f
                                )
                            }
                        }
                    }

                    item {
                        StudioSectionCard(title = "Export Single Photo", stepNumber = "03") {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(ImageFormatOption.JPEG, ImageFormatOption.PNG).forEach { fmt ->
                                    FilterChip(
                                        selected = params.outputFormat == fmt,
                                        onClick = { vm.updateParams { it.copy(outputFormat = fmt) } },
                                        label = { Text(fmt.name) }
                                    )
                                }
                            }
                            OutlinedTextField(
                                value = targetKbText,
                                onValueChange = { targetKbText = it.filter { c -> c.isDigit() } },
                                label = { Text("Optional Max File Size (KB, e.g. 50)") },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = { vm.exportSinglePhoto() },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                            ) {
                                Icon(Icons.Filled.Save, null)
                                Spacer(Modifier.width(8.dp))
                                Text("Export Passport Photo")
                            }
                        }
                    }

                    item {
                        StudioSectionCard(title = "Printable Photo Sheet Generator", stepNumber = "04") {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                PaperSizePreset.entries.forEach { ps ->
                                    FilterChip(
                                        selected = paperSize == ps,
                                        onClick = { paperSize = ps },
                                        label = { Text(ps.label) }
                                    )
                                }
                            }
                            Text("Copies: $copiesCount", style = MaterialTheme.typography.labelLarge)
                            Slider(
                                value = copiesCount.toFloat(),
                                onValueChange = { copiesCount = it.toInt() },
                                valueRange = 2f..32f
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Draw Cut Guides", style = MaterialTheme.typography.titleSmall)
                                Switch(checked = cutGuides, onCheckedChange = { cutGuides = it })
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(selected = exportSheetPdf, onClick = { exportSheetPdf = true }, label = { Text("PDF Sheet") })
                                FilterChip(selected = !exportSheetPdf, onClick = { exportSheetPdf = false }, label = { Text("JPEG Sheet") })
                            }
                            Button(
                                onClick = {
                                    vm.exportPrintableSheet(
                                        PassportSheetConfig(
                                            paperSize = paperSize,
                                            copiesCount = copiesCount,
                                            drawCutGuides = cutGuides,
                                            exportAsPdf = exportSheetPdf
                                        )
                                    )
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                            ) {
                                Icon(Icons.Filled.GridOn, null)
                                Spacer(Modifier.width(8.dp))
                                Text("Generate ${copiesCount}-Copy Sheet")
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
                            headline = "Passport Studio Output Ready",
                            fileStorage = vm.repository.fileStorage
                        )
                    }
                    AppResult.Idle -> Unit
                }
            }
        )
    }

    if (showCustomDialog) {
        AlertDialog(
            onDismissRequest = { showCustomDialog = false },
            title = { Text("Custom Passport Dimension") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = customName, onValueChange = { customName = it }, label = { Text("Preset Name") })
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = customW,
                            onValueChange = { customW = it.filter { c -> c.isDigit() || c == '.' } },
                            label = { Text("Width (mm)") },
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = customH,
                            onValueChange = { customH = it.filter { c -> c.isDigit() || c == '.' } },
                            label = { Text("Height (mm)") },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            },
            dismissButton = { TextButton(onClick = { showCustomDialog = false }) { Text("Cancel") } },
            confirmButton = {
                Button(onClick = {
                    val w = customW.toFloatOrNull() ?: 35f
                    val h = customH.toFloatOrNull() ?: 45f
                    vm.saveCustomPreset(customName, w, h)
                    vm.updateParams {
                        it.copy(preset = PassportPreset("custom_now", customName, w, h, "Custom", isCustom = true))
                    }
                    showCustomDialog = false
                }) { Text("Save Preset") }
            }
        )
    }
}
