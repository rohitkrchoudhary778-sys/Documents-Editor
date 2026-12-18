package com.example.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface FileHistoryDao {
    @Query("SELECT * FROM file_history ORDER BY createdAt DESC")
    fun observeAllFiles(): Flow<List<FileHistoryEntity>>

    @Query("SELECT * FROM file_history WHERE isFavourite = 1 ORDER BY createdAt DESC")
    fun observeFavouriteFiles(): Flow<List<FileHistoryEntity>>

    @Query("SELECT COALESCE(SUM(fileSizeBytes), 0) FROM file_history")
    fun observeTotalManagedBytes(): Flow<Long>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFile(file: FileHistoryEntity): Long

    @Query("UPDATE file_history SET fileName = :newName, filePath = :newPath WHERE id = :id")
    suspend fun renameFile(id: Long, newName: String, newPath: String)

    @Query("UPDATE file_history SET isFavourite = :isFav WHERE id = :id")
    suspend fun setFavourite(id: Long, isFav: Boolean)

    @Query("UPDATE file_history SET folderName = :folder WHERE id = :id")
    suspend fun moveToFolder(id: Long, folder: String)

    @Query("DELETE FROM file_history WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM file_history")
    suspend fun clearAll()
}

@Dao
interface ProcessingHistoryDao {
    @Query("SELECT * FROM processing_history ORDER BY timestamp DESC LIMIT 100")
    fun observeHistory(): Flow<List<ProcessingHistoryEntity>>

    @Query("SELECT DISTINCT toolId FROM processing_history ORDER BY timestamp DESC LIMIT 8")
    fun observeRecentToolIds(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: ProcessingHistoryEntity)

    @Query("DELETE FROM processing_history")
    suspend fun clearAll()
}

@Dao
interface FavouriteToolDao {
    @Query("SELECT * FROM favourite_tools ORDER BY addedAt DESC")
    fun observeFavourites(): Flow<List<FavouriteToolEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun add(entity: FavouriteToolEntity)

    @Query("DELETE FROM favourite_tools WHERE toolId = :toolId")
    suspend fun remove(toolId: String)
}

@Dao
interface RecentFileDao {
    @Query("SELECT * FROM recent_files ORDER BY accessedAt DESC LIMIT 20")
    fun observeRecents(): Flow<List<RecentFileEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(file: RecentFileEntity)

    @Query("DELETE FROM recent_files WHERE filePath = :path")
    suspend fun deleteByPath(path: String)

    @Query("DELETE FROM recent_files")
    suspend fun clearAll()
}

@Dao
interface UserPreferencesDao {
    @Query("SELECT * FROM user_preferences")
    fun observeAll(): Flow<List<UserPreferencesEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun set(pref: UserPreferencesEntity)
}

@Dao
interface BatchJobDao {
    @Query("SELECT * FROM batch_processing_queue ORDER BY createdAt DESC")
    fun observeAllJobs(): Flow<List<BatchJobEntity>>

    @Query("SELECT * FROM batch_processing_queue WHERE jobId = :jobId")
    suspend fun getById(jobId: String): BatchJobEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(job: BatchJobEntity)

    @Query("DELETE FROM batch_processing_queue WHERE jobId = :jobId")
    suspend fun deleteById(jobId: String)

    @Query("DELETE FROM batch_processing_queue")
    suspend fun clearAll()
}

@Dao
interface CustomPhotoPresetDao {
    @Query("SELECT * FROM custom_photo_presets ORDER BY createdAt DESC")
    fun observePresets(): Flow<List<CustomPhotoPresetEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(preset: CustomPhotoPresetEntity)

    @Query("DELETE FROM custom_photo_presets WHERE id = :id")
    suspend fun deleteById(id: String)
}
