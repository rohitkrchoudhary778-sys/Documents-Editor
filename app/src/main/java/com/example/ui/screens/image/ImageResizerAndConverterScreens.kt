package com.example.ui.screens.image

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.core.model.AppResult
import com.example.core.model.DEFAULT_RESIZE_PRESETS
import com.example.core.model.ImageFormatOption
import com.example.core.model.InterpolationMethod
import com.example.core.model.ResizeConfig
import com.example.core.model.ResizeMode
import com.example.core.model.ToolId
import com.example.data.local.formatByteSize
import com.example.data.repository.ToolkitRepository
import com.example.domain.engine.BitmapUtils
import com.example.domain.engine.ImageProcessOutcome
import com.example.domain.engine.ImageResizerAndConverterEngine
import com.example.ui.appViewModel
import com.example.ui.components.ColorSwatchRow
import com.example.ui.components.DocuPixTopBar
import com.example.ui.components.OutputFileResultCard
import com.example.ui.components.ProcessingProgressCard
import com.example.ui.components.ResponsiveScrollPane
import com.example.ui.components.StudioDropZoneCard
import com.example.ui.components.StudioSectionCard
import com.example.ui.theme.AccentImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ResizerConverterViewModel(
    val repository: ToolkitRepository,
    private val engine: ImageResizerAndConverterEngine
) : ViewModel() {

    val selected = MutableStateFlow<List<SelectedImageSummary>>(emptyList())
    val resultState = MutableStateFlow<AppResult<List<ImageProcessOutcome>>>(AppResult.Idle)

    fun isFav(toolId: ToolId): StateFlow<Boolean> = repository.favouriteToolIds
        .map { toolId in it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    fun toggleFav(toolId: ToolId, current: Boolean) {
        viewModelScope.launch { repository.toggleFavouriteTool(toolId, current) }
    }

    fun loadImages(context: Context, uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            selected.value = withContext(Dispatchers.IO) {
                uris.map { uri ->
                    val meta = BitmapUtils.readImageMetadata(context, uri)
                    SelectedImageSummary(
                        uri = uri,
                        name = repository.fileStorage.getDisplayName(uri),
                        sizeBytes = repository.fileStorage.getFileSize(uri),
                        width = meta.width,
                        height = meta.height
                    )
                }
            }
            resultState.value = AppResult.Idle
        }
    }

    fun runResize(config: ResizeConfig) {
        val list = selected.value
        if (list.isEmpty()) return
        viewModelScope.launch {
            try {
                val settings = repository.settings.first()
                val outcomes = mutableListOf<ImageProcessOutcome>()
                list.forEachIndexed { idx, img ->
                    resultState.value = AppResult.Loading(
                        idx.toFloat() / list.size,
                        "Resizing ${img.name} (${idx + 1}/${list.size})..."
                    )
                    val out = engine.resizeImage(
                        uri = img.uri,
                        config = config,
                        outputPrefix = settings.fileNamePrefix,
                        folderName = settings.defaultOutputFolderName
                    )
                    repository.recordOutputFile(
                        toolId = ToolId.RESIZE_IMAGE,
                        inputFileName = img.name,
                        outputFile = out.outputFile,
                        originalBytes = out.originalBytes,
                        summaryNote = "Resized to ${out.width}×${out.height}px"
                    )
                    outcomes.add(out)
                }
                resultState.value = AppResult.Success(outcomes)
            } catch (e: Exception) {
                resultState.value = AppResult.Error(e.message ?: "Resize failed.", e)
            }
        }
    }

    fun runConvert(format: ImageFormatOption, quality: Int, bgColor: Int) {
        val list = selected.value
        if (list.isEmpty()) return
        viewModelScope.launch {
            try {
                val settings = repository.settings.first()
                val outcomes = mutableListOf<ImageProcessOutcome>()
                list.forEachIndexed { idx, img ->
                    resultState.value = AppResult.Loading(
                        idx.toFloat() / list.size,
                        "Converting ${img.name} to ${format.name}..."
                    )
                    val out = engine.convertImageFormat(
                        uri = img.uri,
                        targetFormat = format,
                        quality = quality,
                        opaqueBackgroundColor = bgColor,
                        outputPrefix = settings.fileNamePrefix,
                        folderName = settings.defaultOutputFolderName
                    )
                    repository.recordOutputFile(
                        toolId = ToolId.CONVERT_IMAGE,
                        inputFileName = img.name,
                        outputFile = out.outputFile,
                        originalBytes = out.originalBytes,
                        summaryNote = "Converted to ${format.name} (${formatByteSize(out.outputBytes)})"
                    )
                    outcomes.add(out)
                }
                resultState.value = AppResult.Success(outcomes)
            } catch (e: Exception) {
                resultState.value = AppResult.Error(e.message ?: "Conversion failed.", e)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ImageResizerScreen(onBack: () -> Unit) {
    val vm: ResizerConverterViewModel = appViewModel {
        ResizerConverterViewModel(it.repository, it.imageResizerEngine)
    }
    val context = LocalContext.current
    val selected by vm.selected.collectAsStateWithLifecycle()
    val state by vm.resultState.collectAsStateWithLifecycle()
    val isFav by remember { vm.isFav(ToolId.RESIZE_IMAGE) }.collectAsStateWithLifecycle()

    var mode by remember { mutableStateOf(ResizeMode.BY_DIMENSIONS) }
    var widthText by remember { mutableStateOf("1024") }
    var heightText by remember { mutableStateOf("1024") }
    var percent by remember { mutableFloatStateOf(50f) }
    var printWText by remember { mutableStateOf("100") }
    var printHText by remember { mutableStateOf("150") }
    var dpi by remember { mutableIntStateOf(300) }
    var maintainAspect by remember { mutableStateOf(true) }
    var interpolation by remember { mutableStateOf(InterpolationMethod.BICUBIC) }
    var format by remember { mutableStateOf(ImageFormatOption.JPEG) }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(40)
    ) { vm.loadImages(context, it) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            DocuPixTopBar(
                title = "Resize Image",
                subtitle = "Pixel, percentage & print dimensions",
                onBack = onBack,
                isFavourite = isFav,
                onToggleFavourite = { vm.toggleFav(ToolId.RESIZE_IMAGE, isFav) }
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
                if (selected.isEmpty()) {
                    StudioDropZoneCard(
                        icon = Icons.Filled.AspectRatio,
                        title = "Select Images to Resize",
                        subtitle = "Batch resize by pixel dimensions, percentage, or millimeter print specs at 300 DPI.",
                        supportedFormats = listOf("PX", "%", "MM @ DPI", "BICUBIC"),
                        accentColor = AccentImage
                    ) {
                        Button(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                            Icon(Icons.Filled.PhotoLibrary, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Select from Gallery")
                        }
                    }
                } else {
                    val first = selected.first()
                    StudioSectionCard(
                        title = "${selected.size} Image(s) Ready",
                        stepNumber = "01",
                        subtitle = "First image: ${first.width}×${first.height}px (${formatByteSize(first.sizeBytes)})",
                        trailing = {
                            OutlinedButton(onClick = {
                                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            }) {
                                Text("Change")
                            }
                        }
                    ) {}
                }
            }

            item {
                StudioSectionCard(
                    title = "Resize Mode & Dimensions",
                    stepNumber = "02"
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ResizeMode.entries.forEach { m ->
                            FilterChip(
                                selected = mode == m,
                                onClick = { mode = m },
                                label = { Text(m.label) }
                            )
                        }
                    }

                    if (mode == ResizeMode.BY_DIMENSIONS) {
                        Text("Quick Dimension Presets", style = MaterialTheme.typography.labelLarge)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            DEFAULT_RESIZE_PRESETS.forEach { p ->
                                FilterChip(
                                    selected = widthText == p.width.toString() && heightText == p.height.toString(),
                                    onClick = {
                                        widthText = p.width.toString()
                                        heightText = p.height.toString()
                                    },
                                    label = { Text(p.label) }
                                )
                            }
                        }
                    }

                    when (mode) {
                        ResizeMode.BY_DIMENSIONS, ResizeMode.BY_WIDTH, ResizeMode.BY_HEIGHT -> {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (mode != ResizeMode.BY_HEIGHT) {
                                    OutlinedTextField(
                                        value = widthText,
                                        onValueChange = { widthText = it.filter { c -> c.isDigit() } },
                                        label = { Text("Width (px)") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (mode != ResizeMode.BY_WIDTH) {
                                    OutlinedTextField(
                                        value = heightText,
                                        onValueChange = { heightText = it.filter { c -> c.isDigit() } },
                                        label = { Text("Height (px)") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                        ResizeMode.BY_PERCENTAGE -> {
                            Text("Scale: ${percent.toInt()}%", style = MaterialTheme.typography.labelLarge)
                            Slider(
                                value = percent,
                                onValueChange = { percent = it },
                                valueRange = 10f..200f
                            )
                        }
                        ResizeMode.BY_PRINT_SIZE -> {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(
                                    value = printWText,
                                    onValueChange = { printWText = it.filter { c -> c.isDigit() || c == '.' } },
                                    label = { Text("Width (mm)") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = printHText,
                                    onValueChange = { printHText = it.filter { c -> c.isDigit() || c == '.' } },
                                    label = { Text("Height (mm)") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(150, 300, 600).forEach { d ->
                                    FilterChip(selected = dpi == d, onClick = { dpi = d }, label = { Text("$d DPI") })
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Maintain Aspect Ratio", style = MaterialTheme.typography.titleSmall)
                        Switch(checked = maintainAspect, onCheckedChange = { maintainAspect = it })
                    }

                    Text("Scaling Algorithm", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        InterpolationMethod.entries.forEach { method ->
                            FilterChip(
                                selected = interpolation == method,
                                onClick = { interpolation = method },
                                label = { Text(method.label) }
                            )
                        }
                    }

                    Text("Output Format", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ImageFormatOption.entries.forEach { fmt ->
                            FilterChip(
                                selected = format == fmt,
                                onClick = { format = fmt },
                                label = { Text(fmt.name) }
                            )
                        }
                    }

                    Button(
                        onClick = {
                            vm.runResize(
                                ResizeConfig(
                                    mode = mode,
                                    targetWidth = widthText.toIntOrNull() ?: 1024,
                                    targetHeight = heightText.toIntOrNull() ?: 1024,
                                    percentage = percent,
                                    printWidthMm = printWText.toFloatOrNull() ?: 100f,
                                    printHeightMm = printHText.toFloatOrNull() ?: 150f,
                                    dpi = dpi,
                                    maintainAspectRatio = maintainAspect,
                                    interpolation = interpolation,
                                    outputFormat = format
                                )
                            )
                        },
                        enabled = selected.isNotEmpty() && state !is AppResult.Loading,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                    ) {
                        Icon(Icons.Filled.AspectRatio, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Resize & Export")
                    }
                }
            }

            when (val r = state) {
                is AppResult.Loading -> item { ProcessingProgressCard(r.progress, r.statusMessage) }
                is AppResult.Error -> item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                        Text(r.message, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.padding(16.dp))
                    }
                }
                is AppResult.Success -> items(r.data) { out ->
                    OutputFileResultCard(
                        file = out.outputFile,
                        originalBytes = out.originalBytes,
                        headline = "Resized: ${out.width}×${out.height}px",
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
fun ImageConverterScreen(onBack: () -> Unit) {
    val vm: ResizerConverterViewModel = appViewModel {
        ResizerConverterViewModel(it.repository, it.imageResizerEngine)
    }
    val context = LocalContext.current
    val selected by vm.selected.collectAsStateWithLifecycle()
    val state by vm.resultState.collectAsStateWithLifecycle()
    val isFav by remember { vm.isFav(ToolId.CONVERT_IMAGE) }.collectAsStateWithLifecycle()

    var format by remember { mutableStateOf(ImageFormatOption.PNG) }
    var quality by remember { mutableIntStateOf(92) }
    var bgColor by remember { mutableIntStateOf(Color.White.toArgb()) }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(40)
    ) { vm.loadImages(context, it) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            DocuPixTopBar(
                title = "Convert Image",
                subtitle = "JPEG, PNG, WEBP & BMP",
                onBack = onBack,
                isFavourite = isFav,
                onToggleFavourite = { vm.toggleFav(ToolId.CONVERT_IMAGE, isFav) }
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
                if (selected.isEmpty()) {
                    StudioDropZoneCard(
                        icon = Icons.Filled.SwapHoriz,
                        title = "Select Images to Convert",
                        subtitle = "Batch convert photos with lossless alpha flattening when converting PNG/WEBP to JPEG/BMP.",
                        supportedFormats = listOf("JPEG", "PNG", "WEBP", "BMP"),
                        accentColor = AccentImage
                    ) {
                        Button(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                            Icon(Icons.Filled.PhotoLibrary, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Select Images")
                        }
                    }
                } else {
                    StudioSectionCard(
                        title = "${selected.size} Image(s) Selected",
                        stepNumber = "01",
                        subtitle = "Total input: ${formatByteSize(selected.sumOf { it.sizeBytes })}",
                        trailing = {
                            OutlinedButton(onClick = {
                                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            }) {
                                Text("Change")
                            }
                        }
                    ) {}
                }
            }

            item {
                StudioSectionCard(
                    title = "Target Format & Options",
                    stepNumber = "02"
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ImageFormatOption.entries.forEach { fmt ->
                            FilterChip(
                                selected = format == fmt,
                                onClick = { format = fmt },
                                label = { Text(fmt.name) }
                            )
                        }
                    }
                    if (format.supportsLossyQuality) {
                        Text("Quality: $quality%", style = MaterialTheme.typography.labelLarge)
                        Slider(
                            value = quality.toFloat(),
                            onValueChange = { quality = it.toInt() },
                            valueRange = 20f..100f
                        )
                    }
                    if (!format.supportsAlpha) {
                        Text(
                            "Transparency Fill Color (for PNG/WEBP → ${format.name})",
                            style = MaterialTheme.typography.labelLarge
                        )
                        ColorSwatchRow(
                            colors = listOf(Color.White, Color.Black, Color(0xFFF1F5F9), Color(0xFFDBEAFE), Color(0xFFFEE2E2)),
                            selectedColor = bgColor,
                            onSelect = { bgColor = it }
                        )
                    }
                    Button(
                        onClick = { vm.runConvert(format, quality, bgColor) },
                        enabled = selected.isNotEmpty() && state !is AppResult.Loading,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                    ) {
                        Icon(Icons.Filled.SwapHoriz, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Convert to ${format.name}")
                    }
                }
            }

            when (val r = state) {
                is AppResult.Loading -> item { ProcessingProgressCard(r.progress, r.statusMessage) }
                is AppResult.Error -> item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                        Text(r.message, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.padding(16.dp))
                    }
                }
                is AppResult.Success -> items(r.data) { out ->
                    OutputFileResultCard(
                        file = out.outputFile,
                        originalBytes = out.originalBytes,
                        headline = "Converted to ${format.name} (${out.width}×${out.height}px)",
                        fileStorage = vm.repository.fileStorage
                    )
                }
                AppResult.Idle -> Unit
            }
        }
    }
}
