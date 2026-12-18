package com.example.ui.screens.image

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.core.model.AppResult
import com.example.core.model.CompressionConfig
import com.example.core.model.CompressionPreset
import com.example.core.model.CompressionResult
import com.example.core.model.ImageFormatOption
import com.example.core.model.SizeUnit
import com.example.core.model.ToolId
import com.example.data.local.formatByteSize
import com.example.data.repository.ToolkitRepository
import com.example.domain.engine.BitmapUtils
import com.example.domain.engine.ImageCompressionEngine
import com.example.ui.appViewModel
import com.example.ui.components.BeforeAfterComparisonSlider
import com.example.ui.components.DocuPixTopBar
import com.example.ui.components.OutputFileResultCard
import com.example.ui.components.ProcessingProgressCard
import com.example.ui.components.ResponsiveScrollPane
import com.example.ui.components.StudioDropZoneCard
import com.example.ui.components.StudioSectionCard
import com.example.ui.theme.AccentImage
import com.example.ui.theme.JetBrainsMonoFontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class SelectedImageSummary(
    val uri: Uri,
    val name: String,
    val sizeBytes: Long,
    val width: Int,
    val height: Int
)

class ImageCompressorViewModel(
    val repository: ToolkitRepository,
    private val engine: ImageCompressionEngine
) : ViewModel() {

    val selectedImages = MutableStateFlow<List<SelectedImageSummary>>(emptyList())
    val state = MutableStateFlow<AppResult<List<CompressionResult>>>(AppResult.Idle)
    val previewPair = MutableStateFlow<Pair<Bitmap?, Bitmap?>>(null to null)

    val isFavourite: StateFlow<Boolean> = repository.favouriteToolIds
        .map { ToolId.COMPRESS_IMAGE in it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    fun toggleFavourite(currentlyFav: Boolean) {
        viewModelScope.launch { repository.toggleFavouriteTool(ToolId.COMPRESS_IMAGE, currentlyFav) }
    }

    fun setImages(context: Context, uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val summaries = withContext(Dispatchers.IO) {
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
            selectedImages.value = summaries
            state.value = AppResult.Idle
            previewPair.value = null to null
        }
    }

    fun compressAll(
        context: Context,
        targetBytes: Long,
        format: ImageFormatOption,
        allowDimensionReduction: Boolean
    ) {
        val list = selectedImages.value
        if (list.isEmpty()) return
        viewModelScope.launch {
            try {
                val settings = repository.settings.first()
                val results = mutableListOf<CompressionResult>()
                list.forEachIndexed { idx, img ->
                    state.value = AppResult.Loading(
                        progress = idx.toFloat() / list.size.toFloat(),
                        statusMessage = "Compressing ${img.name} (${idx + 1}/${list.size})..."
                    )
                    val res = engine.compressToTargetSize(
                        uri = img.uri,
                        config = CompressionConfig(
                            targetBytes = targetBytes,
                            outputFormat = format,
                            allowDimensionReduction = allowDimensionReduction
                        ),
                        outputPrefix = settings.fileNamePrefix,
                        folderName = settings.defaultOutputFolderName,
                        onProgress = { p, msg ->
                            val overall = (idx + p) / list.size.toFloat()
                            state.value = AppResult.Loading(overall, msg)
                        }
                    )
                    repository.recordOutputFile(
                        toolId = ToolId.COMPRESS_IMAGE,
                        inputFileName = img.name,
                        outputFile = File(res.outputPath),
                        originalBytes = res.originalBytes,
                        summaryNote = "Compressed ${formatByteSize(res.originalBytes)} → ${formatByteSize(res.compressedBytes)} (Q${res.finalQuality}%)"
                    )
                    results.add(res)
                }

                results.firstOrNull()?.let { firstRes ->
                    val before = withContext(Dispatchers.IO) {
                        BitmapUtils.decodeOrientedBitmap(context, firstRes.sourceUri, maxDimension = 900)
                    }
                    val after = withContext(Dispatchers.IO) {
                        BitmapUtils.decodeOrientedBitmap(context, Uri.fromFile(File(firstRes.outputPath)), maxDimension = 900)
                    }
                    previewPair.value = before to after
                }

                state.value = AppResult.Success(results)
            } catch (e: Exception) {
                state.value = AppResult.Error(e.message ?: "Compression failed.", e)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ImageCompressorScreen(onBack: () -> Unit) {
    val vm: ImageCompressorViewModel = appViewModel {
        ImageCompressorViewModel(it.repository, it.imageCompressionEngine)
    }
    val context = LocalContext.current
    val selected by vm.selectedImages.collectAsStateWithLifecycle()
    val uiState by vm.state.collectAsStateWithLifecycle()
    val previewPair by vm.previewPair.collectAsStateWithLifecycle()
    val isFav by vm.isFavourite.collectAsStateWithLifecycle()

    var selectedPreset by remember { mutableStateOf<CompressionPreset?>(CompressionPreset.KB_100) }
    var customValueText by remember { mutableStateOf("100") }
    var customUnit by remember { mutableStateOf(SizeUnit.KB) }
    var outputFormat by remember { mutableStateOf(ImageFormatOption.JPEG) }
    var allowScaling by remember { mutableStateOf(true) }

    val targetBytes = remember(selectedPreset, customValueText, customUnit) {
        selectedPreset?.targetBytes ?: ((customValueText.toDoubleOrNull() ?: 100.0) * customUnit.multiplierBytes).toLong()
            .coerceAtLeast(4096L)
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(50)
    ) { uris ->
        vm.setImages(context, uris)
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        vm.setImages(context, uris)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            DocuPixTopBar(
                title = "Compress Image",
                subtitle = "Exact KB / MB binary-search engine",
                onBack = onBack,
                isFavourite = isFav,
                onToggleFavourite = { vm.toggleFavourite(isFav) }
            )
        }
    ) { padding ->
        ResponsiveScrollPane(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            maxContentWidth = 840.dp
        ) { _, _ ->
            // Import Card / Dropzone
            item {
                if (selected.isEmpty()) {
                    StudioDropZoneCard(
                        icon = Icons.Filled.Compress,
                        title = "1. Select Images (Single or Batch)",
                        subtitle = "Shrink photos to exact KB/MB portal limits with interactive before/after comparison.",
                        supportedFormats = listOf("JPEG", "PNG", "WEBP", "BMP"),
                        accentColor = AccentImage
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                                modifier = Modifier.testTag("compress_pick_photos")
                            ) {
                                Icon(Icons.Filled.PhotoLibrary, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Gallery")
                            }
                            OutlinedButton(
                                onClick = { filePicker.launch(arrayOf("image/*")) }
                            ) {
                                Icon(Icons.Filled.FolderOpen, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Browse Files")
                            }
                        }
                    }
                } else {
                    StudioSectionCard(
                        title = "1. Select Images (Single or Batch)",
                        stepNumber = "01",
                        subtitle = "${selected.size} image(s) • Total ${formatByteSize(selected.sumOf { it.sizeBytes })}"
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                                modifier = Modifier.testTag("compress_pick_photos")
                            ) {
                                Icon(Icons.Filled.PhotoLibrary, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Change Gallery")
                            }
                            OutlinedButton(
                                onClick = { filePicker.launch(arrayOf("image/*")) }
                            ) {
                                Icon(Icons.Filled.FolderOpen, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Files")
                            }
                        }
                        selected.take(4).forEach { img ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "${img.name}  •  ${img.width}×${img.height}px  •  ${formatByteSize(img.sizeBytes)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                )
                            }
                        }
                        if (selected.size > 4) {
                            Text(
                                text = "+ ${selected.size - 4} more images queued",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            // Target Size & Format Controls
            item {
                StudioSectionCard(
                    title = "Target File Size",
                    stepNumber = "02",
                    subtitle = "Estimated goal: ≤ ${formatByteSize(targetBytes)} per image"
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CompressionPreset.entries.forEach { preset ->
                            FilterChip(
                                selected = selectedPreset == preset,
                                onClick = { selectedPreset = preset },
                                label = { Text(preset.label) }
                            )
                        }
                        FilterChip(
                            selected = selectedPreset == null,
                            onClick = { selectedPreset = null },
                            label = { Text("Custom") }
                        )
                    }

                    if (selectedPreset == null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedTextField(
                                value = customValueText,
                                onValueChange = { customValueText = it.filter { c -> c.isDigit() || c == '.' } },
                                label = { Text("Target") },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f)
                            )
                            SizeUnit.entries.forEach { u ->
                                FilterChip(
                                    selected = customUnit == u,
                                    onClick = { customUnit = u },
                                    label = { Text(u.label) }
                                )
                            }
                        }
                    }

                    Text("Output Format", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(ImageFormatOption.JPEG, ImageFormatOption.WEBP, ImageFormatOption.PNG).forEach { fmt ->
                            FilterChip(
                                selected = outputFormat == fmt,
                                onClick = { outputFormat = fmt },
                                label = { Text(fmt.name) }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto-scale dimensions if needed", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Reduces resolution only when quality alone cannot meet target size.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Switch(checked = allowScaling, onCheckedChange = { allowScaling = it })
                    }

                    Button(
                        onClick = { vm.compressAll(context, targetBytes, outputFormat, allowScaling) },
                        enabled = selected.isNotEmpty() && uiState !is AppResult.Loading,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("compress_run_button")
                    ) {
                        Icon(Icons.Filled.Compress, null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (selected.size > 1) "Compress ${selected.size} Images" else "Compress Image")
                    }
                }
            }

            when (val res = uiState) {
                is AppResult.Loading -> {
                    item { ProcessingProgressCard(res.progress, res.statusMessage) }
                }
                is AppResult.Error -> {
                    item {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                            Text(
                                text = res.message,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                }
                is AppResult.Success -> {
                    if (previewPair.first != null && previewPair.second != null) {
                        item {
                            StudioSectionCard(
                                title = "Interactive Wipe Preview",
                                subtitle = "Drag handle left/right to inspect sharpness"
                            ) {
                                BeforeAfterComparisonSlider(
                                    beforeBitmap = previewPair.first,
                                    afterBitmap = previewPair.second
                                )
                            }
                        }
                    }
                    items(res.data) { item ->
                        OutputFileResultCard(
                            file = File(item.outputPath),
                            originalBytes = item.originalBytes,
                            headline = "${item.originalWidth}×${item.originalHeight} → ${item.finalWidth}×${item.finalHeight}px (Q${item.finalQuality}%)",
                            limitationNote = item.limitationNote,
                            fileStorage = vm.repository.fileStorage
                        )
                    }
                }
                AppResult.Idle -> Unit
            }
        }
    }
}
