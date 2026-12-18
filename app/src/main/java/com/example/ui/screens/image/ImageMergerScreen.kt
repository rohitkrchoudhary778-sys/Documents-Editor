package com.example.ui.screens.image

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.core.model.AppResult
import com.example.core.model.ImageFormatOption
import com.example.core.model.ImageMergeConfig
import com.example.core.model.MergeLayoutMode
import com.example.core.model.ToolId
import com.example.data.repository.ToolkitRepository
import com.example.domain.engine.ImageMergerEngine
import com.example.ui.appViewModel
import com.example.ui.components.AdaptiveStudioLayout
import com.example.ui.components.ColorSwatchRow
import com.example.ui.components.DocuPixTopBar
import com.example.ui.components.OutputFileResultCard
import com.example.ui.components.ProcessingProgressCard
import com.example.ui.components.StudioDropZoneCard
import com.example.ui.components.StudioSectionCard
import com.example.ui.theme.AccentImage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

class ImageMergerViewModel(
    val repository: ToolkitRepository,
    private val engine: ImageMergerEngine
) : ViewModel() {

    val uris = MutableStateFlow<List<Uri>>(emptyList())
    val config = MutableStateFlow(ImageMergeConfig())
    val preview = MutableStateFlow<Bitmap?>(null)
    val exportState = MutableStateFlow<AppResult<File>>(AppResult.Idle)

    val isFavourite: StateFlow<Boolean> = repository.favouriteToolIds
        .map { ToolId.MERGE_IMAGES in it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    fun toggleFavourite(current: Boolean) {
        viewModelScope.launch { repository.toggleFavouriteTool(ToolId.MERGE_IMAGES, current) }
    }

    fun setImages(list: List<Uri>) {
        if (list.isEmpty()) return
        uris.value = list
        exportState.value = AppResult.Idle
        refreshPreview()
    }

    fun moveImage(index: Int, delta: Int) {
        val list = uris.value.toMutableList()
        val target = index + delta
        if (index in list.indices && target in list.indices) {
            val item = list.removeAt(index)
            list.add(target, item)
            uris.value = list
            refreshPreview()
        }
    }

    fun removeImage(index: Int) {
        val list = uris.value.toMutableList()
        if (index in list.indices) {
            list.removeAt(index)
            uris.value = list
            if (list.isNotEmpty()) refreshPreview() else preview.value = null
        }
    }

    fun updateConfig(transform: (ImageMergeConfig) -> ImageMergeConfig) {
        config.value = transform(config.value)
        refreshPreview()
    }

    private fun refreshPreview() {
        val list = uris.value
        if (list.isEmpty()) return
        viewModelScope.launch {
            runCatching { engine.mergeImagesPreview(list, config.value, maxCanvasDim = 900) }
                .onSuccess { preview.value = it }
        }
    }

    fun export() {
        val list = uris.value
        if (list.isEmpty()) return
        viewModelScope.launch {
            exportState.value = AppResult.Loading(0.4f, "Rendering merged collage...")
            try {
                val settings = repository.settings.first()
                val out = engine.exportMergedImage(
                    uris = list,
                    config = config.value,
                    outputPrefix = settings.fileNamePrefix,
                    folderName = settings.defaultOutputFolderName
                )
                repository.recordOutputFile(
                    toolId = ToolId.MERGE_IMAGES,
                    inputFileName = "${list.size} images",
                    outputFile = out,
                    originalBytes = list.sumOf { repository.fileStorage.getFileSize(it) },
                    summaryNote = "Merged ${list.size} images (${config.value.layoutMode.label})"
                )
                exportState.value = AppResult.Success(out)
            } catch (e: Exception) {
                exportState.value = AppResult.Error(e.message ?: "Merge failed.", e)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ImageMergerScreen(onBack: () -> Unit) {
    val vm: ImageMergerViewModel = appViewModel {
        ImageMergerViewModel(it.repository, it.imageMergerEngine)
    }
    val uris by vm.uris.collectAsStateWithLifecycle()
    val cfg by vm.config.collectAsStateWithLifecycle()
    val preview by vm.preview.collectAsStateWithLifecycle()
    val exportState by vm.exportState.collectAsStateWithLifecycle()
    val isFav by vm.isFavourite.collectAsStateWithLifecycle()

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(20)
    ) { vm.setImages(it) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            DocuPixTopBar(
                title = "Merge Images",
                subtitle = "Strips, collages & grid layouts",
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
                    if (uris.isEmpty()) {
                        StudioDropZoneCard(
                            icon = Icons.Filled.GridView,
                            title = "Select Images for Collage",
                            subtitle = "Combine photos into horizontal/vertical strips, 2×2, 3×3, or custom grids.",
                            supportedFormats = listOf("STRIP", "2×2", "3×3", "CUSTOM GRID"),
                            accentColor = AccentImage
                        ) {
                            Button(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                                Icon(Icons.Filled.PhotoLibrary, null)
                                Spacer(Modifier.width(8.dp))
                                Text("Select Photos")
                            }
                        }
                    } else {
                        StudioSectionCard(
                            title = "Live Collage Preview",
                            subtitle = "${uris.size} images • ${cfg.layoutMode.label}",
                            trailing = {
                                OutlinedButton(onClick = {
                                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                }) { Text("Reselect") }
                            }
                        ) {
                            if (preview != null) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(previewHeight)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(Color(0xFFE2E8F0)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Image(
                                        bitmap = preview!!.asImageBitmap(),
                                        contentDescription = "Collage preview",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                        }
                    }
                }
            },
            controlsPaneContent = {
                if (uris.isNotEmpty()) {
                    item {
                        StudioSectionCard(title = "Order (${uris.size})", stepNumber = "01") {
                            uris.forEachIndexed { idx, uri ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "${idx + 1}. ${vm.repository.fileStorage.getDisplayName(uri)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(onClick = { vm.moveImage(idx, -1) }, enabled = idx > 0) {
                                        Icon(Icons.Filled.ArrowUpward, "Move up")
                                    }
                                    IconButton(onClick = { vm.moveImage(idx, 1) }, enabled = idx < uris.lastIndex) {
                                        Icon(Icons.Filled.ArrowDownward, "Move down")
                                    }
                                    IconButton(onClick = { vm.removeImage(idx) }) {
                                        Icon(Icons.Filled.Delete, "Remove")
                                    }
                                }
                            }
                        }
                    }

                    item {
                        StudioSectionCard(title = "Layout & Export", stepNumber = "02") {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                MergeLayoutMode.entries.forEach { m ->
                                    FilterChip(
                                        selected = cfg.layoutMode == m,
                                        onClick = { vm.updateConfig { it.copy(layoutMode = m) } },
                                        label = { Text(m.label) }
                                    )
                                }
                            }

                            if (cfg.layoutMode == MergeLayoutMode.CUSTOM_GRID) {
                                Text("Columns: ${cfg.customCols}, Rows: ${cfg.customRows}", style = MaterialTheme.typography.labelLarge)
                                Slider(
                                    value = cfg.customCols.toFloat(),
                                    onValueChange = { c -> vm.updateConfig { it.copy(customCols = c.toInt()) } },
                                    valueRange = 1f..5f
                                )
                                Slider(
                                    value = cfg.customRows.toFloat(),
                                    onValueChange = { r -> vm.updateConfig { it.copy(customRows = r.toInt()) } },
                                    valueRange = 1f..5f
                                )
                            }

                            Text("Spacing: ${cfg.spacingPx}px", style = MaterialTheme.typography.labelMedium)
                            Slider(
                                value = cfg.spacingPx.toFloat(),
                                onValueChange = { s -> vm.updateConfig { it.copy(spacingPx = s.toInt()) } },
                                valueRange = 0f..64f
                            )

                            Text("Cell Border: ${cfg.borderWidthPx}px", style = MaterialTheme.typography.labelMedium)
                            Slider(
                                value = cfg.borderWidthPx.toFloat(),
                                onValueChange = { b -> vm.updateConfig { it.copy(borderWidthPx = b.toInt()) } },
                                valueRange = 0f..24f
                            )

                            Text("Canvas Background", style = MaterialTheme.typography.labelMedium)
                            ColorSwatchRow(
                                colors = listOf(Color(0xFFF1F5F9), Color.White, Color.Black, Color(0xFFDBEAFE), Color(0xFFFFE4E6)),
                                selectedColor = cfg.backgroundColor,
                                onSelect = { col -> vm.updateConfig { it.copy(backgroundColor = col) } }
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Maintain Aspect Ratio", style = MaterialTheme.typography.titleSmall)
                                Switch(
                                    checked = cfg.maintainAspectRatio,
                                    onCheckedChange = { m -> vm.updateConfig { it.copy(maintainAspectRatio = m) } }
                                )
                            }

                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(ImageFormatOption.JPEG, ImageFormatOption.PNG, ImageFormatOption.WEBP).forEach { fmt ->
                                    FilterChip(
                                        selected = cfg.outputFormat == fmt,
                                        onClick = { vm.updateConfig { it.copy(outputFormat = fmt) } },
                                        label = { Text(fmt.name) }
                                    )
                                }
                            }

                            Button(
                                onClick = { vm.export() },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                            ) {
                                Icon(Icons.Filled.GridView, null)
                                Spacer(Modifier.width(8.dp))
                                Text("Export Merged Image")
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
                            headline = "Collage Saved",
                            fileStorage = vm.repository.fileStorage
                        )
                    }
                    AppResult.Idle -> Unit
                }
            }
        )
    }
}
