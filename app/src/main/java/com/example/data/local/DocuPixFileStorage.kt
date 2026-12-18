package com.example.data.local

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DocuPixFileStorage(private val context: Context) {

    val workspaceRoot: File
        get() = File(context.filesDir, "DocuPixVault").apply { mkdirs() }

    val exportsDir: File
        get() = File(workspaceRoot, "Exports").apply { mkdirs() }

    val importedDir: File
        get() = File(workspaceRoot, "Imported").apply { mkdirs() }

    val tempDir: File
        get() = File(context.cacheDir, "DocuPixTemp").apply { mkdirs() }

    fun getFolder(folderName: String): File {
        val safeName = folderName.replace(Regex("[^a-zA-Z0-9_ -]"), "_").ifBlank { "Exports" }
        return File(workspaceRoot, safeName).apply { mkdirs() }
    }

    fun listFolders(): List<String> {
        exportsDir
        importedDir
        return workspaceRoot.listFiles()
            ?.filter { it.isDirectory }
            ?.map { it.name }
            ?.sorted()
            ?: listOf("Exports", "Imported")
    }

    fun createFolder(name: String): File? {
        val clean = name.trim().replace(Regex("[^a-zA-Z0-9_ -]"), "")
        if (clean.isBlank()) return null
        return File(workspaceRoot, clean).apply { mkdirs() }
    }

    fun buildOutputFile(
        prefix: String,
        tag: String,
        extension: String,
        folderName: String = "Exports"
    ): File {
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val safePrefix = prefix.replace(Regex("[^a-zA-Z0-9_-]"), "").ifBlank { "DocuPix" }
        val cleanExt = extension.lowercase(Locale.US).trimStart('.')
        var candidate = File(getFolder(folderName), "${safePrefix}_${tag}_$timestamp.$cleanExt")
        var suffix = 1
        while (candidate.exists()) {
            candidate = File(getFolder(folderName), "${safePrefix}_${tag}_${timestamp}_$suffix.$cleanExt")
            suffix++
        }
        return candidate
    }

    fun createTempFile(prefix: String, extension: String): File {
        val cleanExt = extension.lowercase(Locale.US).trimStart('.')
        return File.createTempFile("${prefix}_", ".$cleanExt", tempDir)
    }

    fun copyUriToTemp(uri: Uri, fallbackExt: String = "tmp"): File {
        val displayName = getDisplayName(uri)
        val ext = displayName.substringAfterLast('.', fallbackExt).ifBlank { fallbackExt }
        val dest = createTempFile("src", ext)
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(dest).use { output ->
                input.copyTo(output)
            }
        } ?: throw IllegalStateException("Unable to read selected file.")
        return dest
    }

    fun copyUriToImported(uri: Uri): File {
        val displayName = getDisplayName(uri)
        var target = File(importedDir, displayName)
        if (target.exists()) {
            val base = displayName.substringBeforeLast('.')
            val ext = displayName.substringAfterLast('.', "")
            val ts = System.currentTimeMillis() % 10000
            target = File(importedDir, if (ext.isNotEmpty()) "${base}_$ts.$ext" else "${base}_$ts")
        }
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(target).use { output ->
                input.copyTo(output)
            }
        } ?: throw IllegalStateException("Unable to import selected file.")
        return target
    }

    fun getDisplayName(uri: Uri): String {
        if (uri.scheme == "file") {
            return File(uri.path ?: "file").name
        }
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = cursor.getString(idx)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        return "document_${System.currentTimeMillis()}"
    }

    fun getFileSize(uri: Uri): Long {
        if (uri.scheme == "file") {
            return File(uri.path ?: "").length()
        }
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (idx >= 0 && !cursor.isNull(idx)) {
                        return cursor.getLong(idx)
                    }
                }
            }
        return runCatching {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: 0L
        }.getOrDefault(0L)
    }

    fun exportToSafTree(sourceFile: File, treeUri: Uri, mimeType: String): Uri? {
        val tree = DocumentFile.fromTreeUri(context, treeUri) ?: return null
        val target = tree.createFile(mimeType, sourceFile.name) ?: return null
        context.contentResolver.openOutputStream(target.uri)?.use { output ->
            sourceFile.inputStream().use { input ->
                input.copyTo(output)
            }
        }
        return target.uri
    }

    fun exportToSafDocument(sourceFile: File, destUri: Uri): Boolean {
        return runCatching {
            context.contentResolver.openOutputStream(destUri)?.use { output ->
                sourceFile.inputStream().use { input ->
                    input.copyTo(output)
                }
            }
            true
        }.getOrDefault(false)
    }

    fun getShareUri(file: File): Uri {
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
    }

    fun createShareIntent(file: File, mimeType: String): Intent {
        val uri = getShareUri(file)
        return Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun createViewIntent(file: File, mimeType: String): Intent {
        val uri = getShareUri(file)
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun calculateTempBytes(): Long = tempDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    fun clearTempFiles(): Long {
        val freed = calculateTempBytes()
        tempDir.listFiles()?.forEach { it.deleteRecursively() }
        return freed
    }

    fun calculateVaultBytes(): Long = workspaceRoot.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    fun countVaultFiles(): Int = workspaceRoot.walkTopDown().count { it.isFile }

    fun renamePhysicalFile(oldPath: String, newName: String): File? {
        val oldFile = File(oldPath)
        if (!oldFile.exists()) return null
        val sanitized = newName.trim().replace(Regex("[/\\\\:*?\"<>|]"), "_")
        if (sanitized.isBlank()) return null
        val dest = File(oldFile.parentFile, sanitized)
        return if (oldFile.renameTo(dest)) dest else null
    }

    fun hasSufficientStorage(requiredBytes: Long = 10L * 1024L * 1024L): Boolean {
        return workspaceRoot.usableSpace >= requiredBytes
    }
}

fun formatByteSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.2f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}

fun guessMimeType(fileName: String): String {
    return when (fileName.substringAfterLast('.', "").lowercase(Locale.US)) {
        "pdf" -> "application/pdf"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "bmp" -> "image/bmp"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        "txt" -> "text/plain"
        "html", "htm" -> "text/html"
        else -> "application/octet-stream"
    }
}
