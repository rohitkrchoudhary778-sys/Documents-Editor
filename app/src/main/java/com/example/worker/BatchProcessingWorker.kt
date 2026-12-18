package com.example.worker

import android.content.Context
import android.graphics.Color
import android.net.Uri
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.DocuPixApp
import com.example.core.model.CompressionConfig
import com.example.core.model.DocConversionType
import com.example.core.model.ImageFormatOption
import com.example.core.model.ResizeConfig
import com.example.core.model.ToolId
import com.example.data.local.db.BatchJobEntity
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

enum class BatchOperationType(val label: String) {
    COMPRESS_IMAGE("Batch Compress Images"),
    RESIZE_IMAGE("Batch Resize Images"),
    CONVERT_IMAGE("Batch Convert Images"),
    DOC_TO_PDF("Batch Docs → PDF"),
    PDF_TO_IMAGE("Batch PDFs → Images")
}

@Serializable
data class BatchJobPayload(
    val operationType: String,
    val uris: List<String>,
    val targetBytes: Long = 100L * 1024L,
    val formatName: String = ImageFormatOption.JPEG.name,
    val resizeWidth: Int = 1024,
    val resizeHeight: Int = 1024,
    val quality: Int = 88,
    val docTypeName: String = DocConversionType.DOCX_TO_PDF.name,
    val dpi: Int = 150,
    val failedUris: List<String> = emptyList()
)

class BatchProcessingWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val jobId = inputData.getString(KEY_JOB_ID) ?: return Result.failure()
        val app = applicationContext as DocuPixApp
        val container = app.container
        val repo = container.repository
        val existing = repo.getBatchJob(jobId) ?: return Result.failure()
        val payload = runCatching {
            Json.decodeFromString<BatchJobPayload>(existing.payloadJson)
        }.getOrNull() ?: return Result.failure()

        val settings = repo.settings.first()
        val targetUris = if (payload.failedUris.isNotEmpty()) payload.failedUris else payload.uris
        val opType = runCatching { BatchOperationType.valueOf(payload.operationType) }
            .getOrElse { BatchOperationType.COMPRESS_IMAGE }
        val format = runCatching { ImageFormatOption.valueOf(payload.formatName) }
            .getOrElse { ImageFormatOption.JPEG }

        var completed = if (payload.failedUris.isNotEmpty()) existing.completedItems else 0
        val newFailed = mutableListOf<String>()
        val reportLines = mutableListOf<String>()

        repo.upsertBatchJob(
            existing.copy(
                status = "RUNNING",
                updatedAt = System.currentTimeMillis()
            )
        )

        for ((index, uriStr) in targetUris.withIndex()) {
            if (isStopped) {
                val latest = repo.getBatchJob(jobId)
                val nextStatus = if (latest?.status == "PAUSED") "PAUSED" else "CANCELLED"
                repo.upsertBatchJob(
                    existing.copy(
                        completedItems = completed,
                        failedItems = newFailed.size,
                        status = nextStatus,
                        reportSummary = reportLines.joinToString("\n"),
                        updatedAt = System.currentTimeMillis()
                    )
                )
                return Result.success()
            }

            val uri = Uri.parse(uriStr)
            val fileName = container.fileStorage.getDisplayName(uri)
            try {
                when (opType) {
                    BatchOperationType.COMPRESS_IMAGE -> {
                        val res = container.imageCompressionEngine.compressToTargetSize(
                            uri = uri,
                            config = CompressionConfig(
                                targetBytes = payload.targetBytes,
                                outputFormat = format,
                                allowDimensionReduction = true
                            ),
                            outputPrefix = settings.fileNamePrefix,
                            folderName = settings.defaultOutputFolderName
                        )
                        repo.recordOutputFile(
                            ToolId.COMPRESS_IMAGE,
                            fileName,
                            File(res.outputPath),
                            res.originalBytes,
                            "Batch compressed to ${res.compressedBytes / 1024} KB"
                        )
                        reportLines.add("✓ $fileName → ${res.fileName}")
                    }
                    BatchOperationType.RESIZE_IMAGE -> {
                        val res = container.imageResizerEngine.resizeImage(
                            uri = uri,
                            config = ResizeConfig(
                                targetWidth = payload.resizeWidth,
                                targetHeight = payload.resizeHeight,
                                outputFormat = format,
                                quality = payload.quality
                            ),
                            outputPrefix = settings.fileNamePrefix,
                            folderName = settings.defaultOutputFolderName
                        )
                        repo.recordOutputFile(
                            ToolId.RESIZE_IMAGE,
                            fileName,
                            res.outputFile,
                            res.originalBytes,
                            "Batch resized to ${res.width}×${res.height}"
                        )
                        reportLines.add("✓ $fileName → ${res.width}×${res.height}")
                    }
                    BatchOperationType.CONVERT_IMAGE -> {
                        val res = container.imageResizerEngine.convertImageFormat(
                            uri = uri,
                            targetFormat = format,
                            quality = payload.quality,
                            opaqueBackgroundColor = Color.WHITE,
                            outputPrefix = settings.fileNamePrefix,
                            folderName = settings.defaultOutputFolderName
                        )
                        repo.recordOutputFile(
                            ToolId.CONVERT_IMAGE,
                            fileName,
                            res.outputFile,
                            res.originalBytes,
                            "Batch converted to ${format.name}"
                        )
                        reportLines.add("✓ $fileName → ${res.outputFile.name}")
                    }
                    BatchOperationType.DOC_TO_PDF -> {
                        val docType = runCatching { DocConversionType.valueOf(payload.docTypeName) }
                            .getOrElse { DocConversionType.DOCX_TO_PDF }
                        val res = container.documentConversionEngine.convertDocument(
                            uri = uri,
                            conversionType = docType,
                            outputPrefix = settings.fileNamePrefix,
                            folderName = settings.defaultOutputFolderName
                        )
                        repo.recordOutputFile(
                            ToolId.DOCUMENT_CONVERTER,
                            fileName,
                            File(res.outputPath),
                            container.fileStorage.getFileSize(uri),
                            "Batch ${docType.title}"
                        )
                        reportLines.add("✓ $fileName → ${res.fileName}")
                    }
                    BatchOperationType.PDF_TO_IMAGE -> {
                        val files = container.pdfEngine.pdfToImages(
                            uri = uri,
                            pageIndicesZeroBased = null,
                            format = format,
                            dpi = payload.dpi,
                            outputPrefix = settings.fileNamePrefix,
                            folderName = settings.defaultOutputFolderName
                        )
                        files.forEach { outF ->
                            repo.recordOutputFile(
                                ToolId.PDF_TO_IMAGE,
                                fileName,
                                outF,
                                container.fileStorage.getFileSize(uri),
                                "Batch PDF page exported"
                            )
                        }
                        reportLines.add("✓ $fileName → ${files.size} image(s)")
                    }
                }
                completed++
            } catch (e: Exception) {
                newFailed.add(uriStr)
                reportLines.add("✕ $fileName: ${e.message ?: "Failed"}")
            }

            val updatedPayload = payload.copy(failedUris = newFailed)
            repo.upsertBatchJob(
                existing.copy(
                    completedItems = completed,
                    failedItems = newFailed.size,
                    status = "RUNNING",
                    payloadJson = Json.encodeToString(updatedPayload),
                    reportSummary = reportLines.joinToString("\n"),
                    updatedAt = System.currentTimeMillis()
                )
            )
            setProgress(
                Data.Builder()
                    .putInt("completed", index + 1)
                    .putInt("total", targetUris.size)
                    .build()
            )
        }

        val finalStatus = if (newFailed.isEmpty()) "COMPLETED" else if (completed > 0) "COMPLETED_WITH_ERRORS" else "FAILED"
        repo.upsertBatchJob(
            existing.copy(
                completedItems = completed,
                failedItems = newFailed.size,
                status = finalStatus,
                payloadJson = Json.encodeToString(payload.copy(failedUris = newFailed)),
                reportSummary = reportLines.joinToString("\n"),
                updatedAt = System.currentTimeMillis()
            )
        )
        return Result.success()
    }

    companion object {
        const val KEY_JOB_ID = "batch_job_id"

        fun enqueueJob(context: Context, jobId: String): UUID {
            val request = OneTimeWorkRequestBuilder<BatchProcessingWorker>()
                .setInputData(Data.Builder().putString(KEY_JOB_ID, jobId).build())
                .addTag(jobId)
                .build()
            WorkManager.getInstance(context).enqueue(request)
            return request.id
        }

        fun cancelJob(context: Context, jobId: String) {
            WorkManager.getInstance(context).cancelAllWorkByTag(jobId)
        }
    }
}
