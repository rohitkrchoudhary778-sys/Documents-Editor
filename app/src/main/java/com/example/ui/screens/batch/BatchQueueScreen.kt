package com.example.ui.screens.batch

import android.content.Context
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Queue
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.core.model.DocConversionType
import com.example.core.model.ImageFormatOption
import com.example.data.local.db.BatchJobEntity
import com.example.data.repository.ToolkitRepository
import com.example.ui.appViewModel
import com.example.ui.components.DocuPixTopBar
import com.example.ui.components.EmptyVaultState
import com.example.ui.components.ResponsiveScrollPane
import com.example.ui.components.StudioSectionCard
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.RoseError
import com.example.worker.BatchJobPayload
import com.example.worker.BatchOperationType
import com.example.worker.BatchProcessingWorker
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

class BatchViewModel(private val repository: ToolkitRepository) : ViewModel() {
    val jobs: StateFlow<List<BatchJobEntity>> = repository.batchJobs.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    fun startBatchJob(
        context: Context,
        opType: BatchOperationType,
        uris: List<Uri>,
        targetKb: Long,
        format: ImageFormatOption,
        width: Int,
        height: Int
    ) {
        if (uris.isEmpty()) return
        val jobId = "batch_${UUID.randomUUID().toString().take(8)}"
        val payload = BatchJobPayload(
            operationType = opType.name,
            uris = uris.map { it.toString() },
            targetBytes = targetKb * 1024L,
            formatName = format.name,
            resizeWidth = width,
            resizeHeight = height,
            docTypeName = DocConversionType.DOCX_TO_PDF.name
        )
        viewModelScope.launch {
            repository.upsertBatchJob(
                BatchJobEntity(
                    jobId = jobId,
                    batchName = "${opType.label} (${uris.size} files)",
                    operationType = opType.name,
                    totalItems = uris.size,
                    completedItems = 0,
                    failedItems = 0,
                    status = "QUEUED",
                    payloadJson = Json.encodeToString(payload)
                )
            )
            BatchProcessingWorker.enqueueJob(context, jobId)
        }
    }

    fun pauseJob(context: Context, job: BatchJobEntity) {
        viewModelScope.launch {
            repository.upsertBatchJob(job.copy(status = "PAUSED", updatedAt = System.currentTimeMillis()))
            BatchProcessingWorker.cancelJob(context, job.jobId)
        }
    }

    fun resumeOrRetryJob(context: Context, job: BatchJobEntity) {
        viewModelScope.launch {
            repository.upsertBatchJob(job.copy(status = "QUEUED", updatedAt = System.currentTimeMillis()))
            BatchProcessingWorker.enqueueJob(context, job.jobId)
        }
    }

    fun cancelJob(context: Context, job: BatchJobEntity) {
        viewModelScope.launch {
            BatchProcessingWorker.cancelJob(context, job.jobId)
            repository.upsertBatchJob(job.copy(status = "CANCELLED", updatedAt = System.currentTimeMillis()))
        }
    }

    fun deleteJob(jobId: String) {
        viewModelScope.launch { repository.deleteBatchJob(jobId) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BatchQueueScreen() {
    val vm: BatchViewModel = appViewModel { BatchViewModel(it.repository) }
    val jobs by vm.jobs.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var selectedOp by remember { mutableStateOf(BatchOperationType.COMPRESS_IMAGE) }
    var targetKbText by remember { mutableStateOf("100") }
    var resizeWidthText by remember { mutableStateOf("1024") }
    var resizeHeightText by remember { mutableStateOf("1024") }
    var selectedFormat by remember { mutableStateOf(ImageFormatOption.JPEG) }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(50)
    ) { uris ->
        if (uris.isNotEmpty()) {
            vm.startBatchJob(
                context = context,
                opType = selectedOp,
                uris = uris,
                targetKb = targetKbText.toLongOrNull()?.coerceAtLeast(10L) ?: 100L,
                format = selectedFormat,
                width = resizeWidthText.toIntOrNull()?.coerceAtLeast(50) ?: 1024,
                height = resizeHeightText.toIntOrNull()?.coerceAtLeast(50) ?: 1024
            )
        }
    }

    val docPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            vm.startBatchJob(
                context = context,
                opType = selectedOp,
                uris = uris,
                targetKb = 100L,
                format = selectedFormat,
                width = 1024,
                height = 1024
            )
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            DocuPixTopBar(
                title = "Batch Studio",
                subtitle = "Background WorkManager pipeline"
            )
        }
    ) { padding ->
        ResponsiveScrollPane(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            maxContentWidth = 860.dp
        ) { _, _ ->
            item {
                StudioSectionCard(
                    title = "Configure Batch Job",
                    stepNumber = "01",
                    subtitle = "Process up to 50 files reliably in the background"
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        BatchOperationType.entries.forEach { op ->
                            FilterChip(
                                selected = selectedOp == op,
                                onClick = { selectedOp = op },
                                label = { Text(op.label) }
                            )
                        }
                    }

                    if (selectedOp == BatchOperationType.COMPRESS_IMAGE) {
                        OutlinedTextField(
                            value = targetKbText,
                            onValueChange = { targetKbText = it.filter { c -> c.isDigit() } },
                            label = { Text("Target Size (KB per image)") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (selectedOp == BatchOperationType.RESIZE_IMAGE) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = resizeWidthText,
                                onValueChange = { resizeWidthText = it.filter { c -> c.isDigit() } },
                                label = { Text("Width px") },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = resizeHeightText,
                                onValueChange = { resizeHeightText = it.filter { c -> c.isDigit() } },
                                label = { Text("Height px") },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    if (selectedOp != BatchOperationType.DOC_TO_PDF) {
                        Text("Output Format", style = MaterialTheme.typography.labelLarge)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ImageFormatOption.entries.forEach { fmt ->
                                FilterChip(
                                    selected = selectedFormat == fmt,
                                    onClick = { selectedFormat = fmt },
                                    label = { Text(fmt.name) }
                                )
                            }
                        }
                    }

                    Button(
                        onClick = {
                            when (selectedOp) {
                                BatchOperationType.COMPRESS_IMAGE,
                                BatchOperationType.RESIZE_IMAGE,
                                BatchOperationType.CONVERT_IMAGE -> {
                                    imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                }
                                BatchOperationType.DOC_TO_PDF -> {
                                    docPicker.launch(arrayOf("application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
                                }
                                BatchOperationType.PDF_TO_IMAGE -> {
                                    docPicker.launch(arrayOf("application/pdf"))
                                }
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("batch_select_files_button")
                    ) {
                        Icon(Icons.Filled.Queue, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Select Multiple Files & Start Batch")
                    }
                }
            }

            item {
                Text("Queue & Processing Reports (${jobs.size})", style = MaterialTheme.typography.titleMedium)
            }

            if (jobs.isEmpty()) {
                item {
                    EmptyVaultState(
                        title = "Batch Queue Empty",
                        subtitle = "Choose an operation above and pick multiple images, PDFs, or DOCX files to start a background batch."
                    )
                }
            } else {
                items(jobs, key = { it.jobId }) { job ->
                    val progress = if (job.totalItems > 0) {
                        (job.completedItems + job.failedItems).toFloat() / job.totalItems.toFloat()
                    } else 0f
                    val badgeColor = when (job.status) {
                        "COMPLETED" -> EmeraldSuccess
                        "RUNNING", "QUEUED" -> MaterialTheme.colorScheme.primary
                        "PAUSED" -> AmberWarning
                        else -> RoseError
                    }

                    Card(
                        shape = MaterialTheme.shapes.medium,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(job.batchName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    Text(
                                        "${job.completedItems}/${job.totalItems} succeeded • ${job.failedItems} failed",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Surface(
                                    color = badgeColor.copy(alpha = 0.14f),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = job.status,
                                        color = badgeColor,
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }

                            Spacer(Modifier.height(10.dp))
                            LinearProgressIndicator(
                                progress = { progress.coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp))
                            )

                            if (job.reportSummary.isNotBlank()) {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = job.reportSummary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Spacer(Modifier.height(10.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (job.status == "RUNNING" || job.status == "QUEUED") {
                                    OutlinedButton(onClick = { vm.pauseJob(context, job) }) {
                                        Icon(Icons.Filled.Pause, null)
                                        Spacer(Modifier.width(4.dp))
                                        Text("Pause")
                                    }
                                    OutlinedButton(onClick = { vm.cancelJob(context, job) }) {
                                        Icon(Icons.Filled.Cancel, null)
                                        Spacer(Modifier.width(4.dp))
                                        Text("Cancel")
                                    }
                                } else {
                                    if (job.status == "PAUSED") {
                                        OutlinedButton(onClick = { vm.resumeOrRetryJob(context, job) }) {
                                            Icon(Icons.Filled.PlayArrow, null)
                                            Spacer(Modifier.width(4.dp))
                                            Text("Resume")
                                        }
                                    }
                                    if (job.failedItems > 0 || job.status == "FAILED" || job.status == "CANCELLED") {
                                        OutlinedButton(onClick = { vm.resumeOrRetryJob(context, job) }) {
                                            Icon(Icons.Filled.Refresh, null)
                                            Spacer(Modifier.width(4.dp))
                                            Text("Retry")
                                        }
                                    }
                                    IconButton(onClick = { vm.deleteJob(job.jobId) }) {
                                        Icon(Icons.Filled.Delete, contentDescription = "Delete batch record")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
