package com.example.data.repository

import com.example.core.model.BUILTIN_PASSPORT_PRESETS
import com.example.core.model.PassportPreset
import com.example.core.model.ToolId
import com.example.data.local.DocuPixFileStorage
import com.example.data.local.SettingsDataStore
import com.example.data.local.UserSettings
import com.example.data.local.db.BatchJobEntity
import com.example.data.local.db.CustomPhotoPresetEntity
import com.example.data.local.db.DocuPixDatabase
import com.example.data.local.db.FavouriteToolEntity
import com.example.data.local.db.FileHistoryEntity
import com.example.data.local.db.ProcessingHistoryEntity
import com.example.data.local.db.RecentFileEntity
import com.example.data.local.guessMimeType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File

class ToolkitRepository(
    private val db: DocuPixDatabase,
    val settingsStore: SettingsDataStore,
    val fileStorage: DocuPixFileStorage
) {
    val settings: Flow<UserSettings> = settingsStore.settingsFlow
    val allFiles: Flow<List<FileHistoryEntity>> = db.fileHistoryDao().observeAllFiles()
    val favouriteFiles: Flow<List<FileHistoryEntity>> = db.fileHistoryDao().observeFavouriteFiles()
    val processingHistory: Flow<List<ProcessingHistoryEntity>> = db.processingHistoryDao().observeHistory()
    val recentFiles: Flow<List<RecentFileEntity>> = db.recentFileDao().observeRecents()
    val batchJobs: Flow<List<BatchJobEntity>> = db.batchJobDao().observeAllJobs()

    val favouriteToolIds: Flow<Set<ToolId>> = db.favouriteToolDao().observeFavourites()
        .map { list ->
            list.mapNotNull { runCatching { ToolId.valueOf(it.toolId) }.getOrNull() }.toSet()
        }

    val recentToolIds: Flow<List<ToolId>> = db.processingHistoryDao().observeRecentToolIds()
        .map { ids ->
            ids.mapNotNull { runCatching { ToolId.valueOf(it) }.getOrNull() }
        }

    val allPassportPresets: Flow<List<PassportPreset>> =
        db.customPhotoPresetDao().observePresets().map { customList ->
            BUILTIN_PASSPORT_PRESETS + customList.map {
                PassportPreset(
                    id = it.id,
                    name = it.name,
                    widthMm = it.widthMm,
                    heightMm = it.heightMm,
                    note = it.note,
                    isCustom = true
                )
            }
        }

    val storageStats: Flow<Pair<Int, Long>> = combine(allFiles, processingHistory) { files, _ ->
        val existingFiles = files.filter { File(it.filePath).exists() }
        existingFiles.size to existingFiles.sumOf { File(it.filePath).length() }
    }

    suspend fun toggleFavouriteTool(toolId: ToolId, currentlyFav: Boolean) {
        if (currentlyFav) {
            db.favouriteToolDao().remove(toolId.name)
        } else {
            db.favouriteToolDao().add(FavouriteToolEntity(toolId = toolId.name))
        }
    }

    suspend fun recordOutputFile(
        toolId: ToolId,
        inputFileName: String,
        outputFile: File,
        originalBytes: Long,
        summaryNote: String,
        folderName: String? = null
    ): Long = withContext(Dispatchers.IO) {
        val currentSettings = settingsStore.settingsFlow.first()
        val mime = guessMimeType(outputFile.name)
        val size = outputFile.length()
        val folder = folderName ?: currentSettings.defaultOutputFolderName

        val id = db.fileHistoryDao().insertFile(
            FileHistoryEntity(
                fileName = outputFile.name,
                filePath = outputFile.absolutePath,
                mimeType = mime,
                fileSizeBytes = size,
                folderName = folder,
                isImported = false
            )
        )

        db.recentFileDao().upsert(
            RecentFileEntity(
                filePath = outputFile.absolutePath,
                fileName = outputFile.name,
                mimeType = mime,
                fileSizeBytes = size,
                toolId = toolId.name
            )
        )

        db.processingHistoryDao().insert(
            ProcessingHistoryEntity(
                toolId = toolId.name,
                toolTitle = toolId.title,
                inputFileName = inputFileName,
                outputFileName = outputFile.name,
                outputPath = outputFile.absolutePath,
                originalBytes = originalBytes,
                outputBytes = size,
                summaryNote = summaryNote,
                success = true
            )
        )

        // Also mirror to user-chosen SAF tree if configured
        currentSettings.defaultOutputTreeUri?.let { treeStr ->
            runCatching {
                fileStorage.exportToSafTree(outputFile, android.net.Uri.parse(treeStr), mime)
            }
        }
        id
    }

    suspend fun recordImportedFile(file: File): Long = withContext(Dispatchers.IO) {
        val mime = guessMimeType(file.name)
        val id = db.fileHistoryDao().insertFile(
            FileHistoryEntity(
                fileName = file.name,
                filePath = file.absolutePath,
                mimeType = mime,
                fileSizeBytes = file.length(),
                folderName = "Imported",
                isImported = true
            )
        )
        db.recentFileDao().upsert(
            RecentFileEntity(
                filePath = file.absolutePath,
                fileName = file.name,
                mimeType = mime,
                fileSizeBytes = file.length(),
                toolId = ToolId.FILE_MANAGER.name
            )
        )
        id
    }

    suspend fun renameManagedFile(entity: FileHistoryEntity, newName: String): Boolean =
        withContext(Dispatchers.IO) {
            val renamed = fileStorage.renamePhysicalFile(entity.filePath, newName) ?: return@withContext false
            db.fileHistoryDao().renameFile(entity.id, renamed.name, renamed.absolutePath)
            db.recentFileDao().deleteByPath(entity.filePath)
            db.recentFileDao().upsert(
                RecentFileEntity(
                    filePath = renamed.absolutePath,
                    fileName = renamed.name,
                    mimeType = guessMimeType(renamed.name),
                    fileSizeBytes = renamed.length(),
                    toolId = ToolId.FILE_MANAGER.name
                )
            )
            true
        }

    suspend fun toggleFileFavourite(entity: FileHistoryEntity) {
        db.fileHistoryDao().setFavourite(entity.id, !entity.isFavourite)
    }

    suspend fun deleteManagedFile(entity: FileHistoryEntity) = withContext(Dispatchers.IO) {
        runCatching { File(entity.filePath).delete() }
        db.fileHistoryDao().deleteById(entity.id)
        db.recentFileDao().deleteByPath(entity.filePath)
    }

    suspend fun saveCustomPassportPreset(name: String, widthMm: Float, heightMm: Float, note: String) {
        val id = "custom_${System.currentTimeMillis()}"
        db.customPhotoPresetDao().upsert(
            CustomPhotoPresetEntity(
                id = id,
                name = name,
                widthMm = widthMm,
                heightMm = heightMm,
                note = note.ifBlank { "User custom dimensions" }
            )
        )
    }

    suspend fun deleteCustomPassportPreset(id: String) {
        db.customPhotoPresetDao().deleteById(id)
    }

    suspend fun upsertBatchJob(job: BatchJobEntity) {
        db.batchJobDao().upsert(job)
    }

    suspend fun getBatchJob(jobId: String): BatchJobEntity? = db.batchJobDao().getById(jobId)

    suspend fun deleteBatchJob(jobId: String) = db.batchJobDao().deleteById(jobId)

    suspend fun clearProcessingHistory() {
        db.processingHistoryDao().clearAll()
        db.recentFileDao().clearAll()
    }

    suspend fun clearTemporaryFiles(): Long = withContext(Dispatchers.IO) {
        fileStorage.clearTempFiles()
    }
}
