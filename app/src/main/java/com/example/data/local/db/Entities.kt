package com.example.data.local.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "file_history")
data class FileHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fileName: String,
    val filePath: String,
    val mimeType: String,
    val fileSizeBytes: Long,
    val folderName: String = "Exports",
    val isImported: Boolean = false,
    val isFavourite: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "processing_history")
data class ProcessingHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val toolId: String,
    val toolTitle: String,
    val inputFileName: String,
    val outputFileName: String,
    val outputPath: String,
    val originalBytes: Long,
    val outputBytes: Long,
    val summaryNote: String,
    val success: Boolean = true,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "favourite_tools")
data class FavouriteToolEntity(
    @PrimaryKey val toolId: String,
    val addedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "recent_files")
data class RecentFileEntity(
    @PrimaryKey val filePath: String,
    val fileName: String,
    val mimeType: String,
    val fileSizeBytes: Long,
    val toolId: String,
    val accessedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "user_preferences")
data class UserPreferencesEntity(
    @PrimaryKey val key: String,
    val value: String,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "batch_processing_queue")
data class BatchJobEntity(
    @PrimaryKey val jobId: String,
    val batchName: String,
    val operationType: String,
    val totalItems: Int,
    val completedItems: Int,
    val failedItems: Int,
    val status: String, // QUEUED, RUNNING, PAUSED, COMPLETED, FAILED, CANCELLED
    val payloadJson: String,
    val reportSummary: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "custom_photo_presets")
data class CustomPhotoPresetEntity(
    @PrimaryKey val id: String,
    val name: String,
    val widthMm: Float,
    val heightMm: Float,
    val note: String,
    val createdAt: Long = System.currentTimeMillis()
)
