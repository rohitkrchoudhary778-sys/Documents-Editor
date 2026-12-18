package com.example.data.local.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        FileHistoryEntity::class,
        ProcessingHistoryEntity::class,
        FavouriteToolEntity::class,
        RecentFileEntity::class,
        UserPreferencesEntity::class,
        BatchJobEntity::class,
        CustomPhotoPresetEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class DocuPixDatabase : RoomDatabase() {
    abstract fun fileHistoryDao(): FileHistoryDao
    abstract fun processingHistoryDao(): ProcessingHistoryDao
    abstract fun favouriteToolDao(): FavouriteToolDao
    abstract fun recentFileDao(): RecentFileDao
    abstract fun userPreferencesDao(): UserPreferencesDao
    abstract fun batchJobDao(): BatchJobDao
    abstract fun customPhotoPresetDao(): CustomPhotoPresetDao

    companion object {
        @Volatile
        private var INSTANCE: DocuPixDatabase? = null

        fun getInstance(context: Context): DocuPixDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    DocuPixDatabase::class.java,
                    "docupix_toolkit.db"
                ).build()
                INSTANCE = instance
                instance
            }
        }
    }
}
