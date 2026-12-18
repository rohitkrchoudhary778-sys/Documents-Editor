package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.model.ImageFormatOption
import com.example.core.model.PdfPageSizeOption
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "docupix_settings")

data class UserSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val defaultImageFormat: ImageFormatOption = ImageFormatOption.JPEG,
    val defaultCompressionQuality: Int = 85,
    val defaultOutputFolderName: String = "Exports",
    val defaultOutputTreeUri: String? = null,
    val defaultPdfPageSize: PdfPageSizeOption = PdfPageSizeOption.A4,
    val defaultPdfDpi: Int = 150,
    val defaultPassportPresetId: String = "india_35x45",
    val fileNamePrefix: String = "DocuPix"
)

class SettingsDataStore(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DEFAULT_IMAGE_FORMAT = stringPreferencesKey("default_image_format")
        val DEFAULT_QUALITY = intPreferencesKey("default_quality")
        val DEFAULT_FOLDER = stringPreferencesKey("default_folder")
        val DEFAULT_TREE_URI = stringPreferencesKey("default_tree_uri")
        val DEFAULT_PDF_SIZE = stringPreferencesKey("default_pdf_size")
        val DEFAULT_PDF_DPI = intPreferencesKey("default_pdf_dpi")
        val DEFAULT_PASSPORT_PRESET = stringPreferencesKey("default_passport_preset")
        val FILE_NAME_PREFIX = stringPreferencesKey("file_name_prefix")
    }

    val settingsFlow: Flow<UserSettings> = context.dataStore.data.map { prefs ->
        UserSettings(
            themeMode = prefs[Keys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                ?: ThemeMode.SYSTEM,
            defaultImageFormat = prefs[Keys.DEFAULT_IMAGE_FORMAT]?.let {
                runCatching { ImageFormatOption.valueOf(it) }.getOrNull()
            } ?: ImageFormatOption.JPEG,
            defaultCompressionQuality = prefs[Keys.DEFAULT_QUALITY] ?: 85,
            defaultOutputFolderName = prefs[Keys.DEFAULT_FOLDER] ?: "Exports",
            defaultOutputTreeUri = prefs[Keys.DEFAULT_TREE_URI],
            defaultPdfPageSize = prefs[Keys.DEFAULT_PDF_SIZE]?.let {
                runCatching { PdfPageSizeOption.valueOf(it) }.getOrNull()
            } ?: PdfPageSizeOption.A4,
            defaultPdfDpi = prefs[Keys.DEFAULT_PDF_DPI] ?: 150,
            defaultPassportPresetId = prefs[Keys.DEFAULT_PASSPORT_PRESET] ?: "india_35x45",
            fileNamePrefix = prefs[Keys.FILE_NAME_PREFIX] ?: "DocuPix"
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setDefaultImageFormat(format: ImageFormatOption) {
        context.dataStore.edit { it[Keys.DEFAULT_IMAGE_FORMAT] = format.name }
    }

    suspend fun setDefaultCompressionQuality(quality: Int) {
        context.dataStore.edit { it[Keys.DEFAULT_QUALITY] = quality.coerceIn(10, 100) }
    }

    suspend fun setDefaultOutputFolder(folderName: String) {
        context.dataStore.edit { it[Keys.DEFAULT_FOLDER] = folderName.ifBlank { "Exports" } }
    }

    suspend fun setDefaultOutputTreeUri(uri: String?) {
        context.dataStore.edit {
            if (uri == null) it.remove(Keys.DEFAULT_TREE_URI) else it[Keys.DEFAULT_TREE_URI] = uri
        }
    }

    suspend fun setDefaultPdfPageSize(size: PdfPageSizeOption) {
        context.dataStore.edit { it[Keys.DEFAULT_PDF_SIZE] = size.name }
    }

    suspend fun setDefaultPdfDpi(dpi: Int) {
        context.dataStore.edit { it[Keys.DEFAULT_PDF_DPI] = dpi }
    }

    suspend fun setDefaultPassportPreset(presetId: String) {
        context.dataStore.edit { it[Keys.DEFAULT_PASSPORT_PRESET] = presetId }
    }

    suspend fun setFileNamePrefix(prefix: String) {
        context.dataStore.edit { it[Keys.FILE_NAME_PREFIX] = prefix.ifBlank { "DocuPix" } }
    }
}
