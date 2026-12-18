package com.example.ui.screens.converter

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Transform
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.core.model.AppResult
import com.example.core.model.DocConversionReport
import com.example.core.model.DocConversionType
import com.example.core.model.ToolId
import com.example.data.repository.ToolkitRepository
import com.example.domain.engine.DocumentConversionEngine
import com.example.ui.appViewModel
import com.example.ui.components.DocuPixTopBar
import com.example.ui.components.OutputFileResultCard
import com.example.ui.components.ProcessingProgressCard
import com.example.ui.components.ResponsiveScrollPane
import com.example.ui.components.StudioDropZoneCard
import com.example.ui.components.StudioSectionCard
import com.example.ui.theme.AccentDoc
import com.example.ui.theme.EmeraldSuccess
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

class DocumentConverterViewModel(
    val repository: ToolkitRepository,
    private val engine: DocumentConversionEngine
) : ViewModel() {

    val selectedUri = MutableStateFlow<Uri?>(null)
    val reportState = MutableStateFlow<AppResult<DocConversionReport>>(AppResult.Idle)

    val isFavourite: StateFlow<Boolean> = repository.favouriteToolIds
        .map { ToolId.DOCUMENT_CONVERTER in it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    fun toggleFavourite(current: Boolean) {
        viewModelScope.launch { repository.toggleFavouriteTool(ToolId.DOCUMENT_CONVERTER, current) }
    }

    fun selectDocument(uri: Uri) {
        selectedUri.value = uri
        reportState.value = AppResult.Idle
    }

    fun convert(type: DocConversionType) {
        val uri = selectedUri.value ?: return
        viewModelScope.launch {
            reportState.value = AppResult.Loading(0.1f, "Starting ${type.title}...")
            try {
                val s = repository.settings.first()
                val report = engine.convertDocument(
                    uri = uri,
                    conversionType = type,
                    outputPrefix = s.fileNamePrefix,
                    folderName = s.defaultOutputFolderName,
                    onProgress = { p, msg ->
                        reportState.value = AppResult.Loading(p, msg)
                    }
                )
                repository.recordOutputFile(
                    toolId = ToolId.DOCUMENT_CONVERTER,
                    inputFileName = repository.fileStorage.getDisplayName(uri),
                    outputFile = File(report.outputPath),
                    originalBytes = repository.fileStorage.getFileSize(uri),
                    summaryNote = "${type.title}${if (report.usedOfflineOcr) " (Offline OCR)" else ""}"
                )
                reportState.value = AppResult.Success(report)
            } catch (e: Exception) {
                reportState.value = AppResult.Error(e.message ?: "Conversion failed.", e)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DocumentConverterScreen(
    initialTypeName: String,
    onBack: () -> Unit
) {
    val vm: DocumentConverterViewModel = appViewModel {
        DocumentConverterViewModel(it.repository, it.documentConversionEngine)
    }
    val uri by vm.selectedUri.collectAsStateWithLifecycle()
    val state by vm.reportState.collectAsStateWithLifecycle()
    val isFav by vm.isFavourite.collectAsStateWithLifecycle()

    var selectedType by remember(initialTypeName) {
        mutableStateOf(
            runCatching { DocConversionType.valueOf(initialTypeName) }.getOrElse { DocConversionType.DOCX_TO_PDF }
        )
    }

    val docPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) vm.selectDocument(it)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            DocuPixTopBar(
                title = "Document Converter",
                subtitle = "Offline Office, PDF, HTML & Text",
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
                            "Supports modern OOXML (.docx, .xlsx, .pptx), PDF (with automatic offline on-device OCR for scanned pages), HTML, and TXT. Legacy binary .doc/.xls/.ppt files are rejected cleanly rather than producing corrupt output.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            item {
                StudioSectionCard(title = "Choose Conversion Direction", stepNumber = "01") {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        DocConversionType.entries.forEach { t ->
                            FilterChip(
                                selected = selectedType == t,
                                onClick = {
                                    selectedType = t
                                    vm.reportState.value = AppResult.Idle
                                },
                                label = { Text(t.title) }
                            )
                        }
                    }
                }
            }

            item {
                if (uri == null) {
                    StudioDropZoneCard(
                        icon = Icons.Filled.Description,
                        title = "Select ${selectedType.inputExtensions.joinToString("/").uppercase()} File",
                        subtitle = "Offline pure-Kotlin OOXML & PDF engine converts documents locally without uploading anything.",
                        supportedFormats = selectedType.inputExtensions.map { it.uppercase() } + "→ ${selectedType.outputExtension.uppercase()}",
                        accentColor = AccentDoc
                    ) {
                        Button(onClick = { docPicker.launch(arrayOf("*/*")) }) {
                            Icon(Icons.Filled.Description, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Browse Files")
                        }
                    }
                } else {
                    StudioSectionCard(
                        title = vm.repository.fileStorage.getDisplayName(uri!!),
                        stepNumber = "02",
                        subtitle = "Target: ${selectedType.title}",
                        trailing = {
                            OutlinedButton(onClick = { docPicker.launch(arrayOf("*/*")) }) {
                                Text("Change")
                            }
                        }
                    ) {
                        Button(
                            onClick = { vm.convert(selectedType) },
                            enabled = state !is AppResult.Loading,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                        ) {
                            Icon(Icons.Filled.Transform, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Convert to ${selectedType.outputExtension.uppercase()}")
                        }
                    }
                }
            }

            when (val r = state) {
                is AppResult.Loading -> item { ProcessingProgressCard(r.progress, r.statusMessage) }
                is AppResult.Error -> item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                        Text(
                            text = r.message,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
                is AppResult.Success -> item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (r.data.usedOfflineOcr) {
                            Surface(
                                color = EmeraldSuccess.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    text = "Scanned PDF Detected → Processed with Offline On-Device OCR",
                                    color = EmeraldSuccess,
                                    style = MaterialTheme.typography.labelLarge,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                        OutputFileResultCard(
                            file = File(r.data.outputPath),
                            originalBytes = uri?.let { vm.repository.fileStorage.getFileSize(it) },
                            headline = "${r.data.conversionType.title} (${r.data.pageCountOrSheets} page/sheet)",
                            limitationNote = r.data.limitationNote,
                            fileStorage = vm.repository.fileStorage
                        )
                    }
                }
                AppResult.Idle -> Unit
            }
        }
    }
}
