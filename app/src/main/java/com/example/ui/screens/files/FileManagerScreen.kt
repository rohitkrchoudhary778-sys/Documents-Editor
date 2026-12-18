package com.example.ui.screens.files

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.data.local.db.FileHistoryEntity
import com.example.data.local.formatByteSize
import com.example.data.repository.ToolkitRepository
import com.example.ui.appViewModel
import com.example.ui.components.DocuPixTopBar
import com.example.ui.components.EmptyVaultState
import com.example.ui.components.openExternalFile
import com.example.ui.components.shareExternalFile
import com.example.ui.theme.AccentDoc
import com.example.ui.theme.AccentImage
import com.example.ui.theme.AccentPdf
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.JetBrainsMonoFontFamily
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class FileFilterType(val label: String) {
    ALL("All"),
    IMAGES("Images"),
    PDFS("PDFs"),
    DOCS("Office Docs"),
    FAVOURITES("Favourites")
}

enum class FileSortOrder(val label: String) {
    DATE_DESC("Newest"),
    NAME_ASC("Name"),
    SIZE_DESC("Size")
}

class FileManagerViewModel(val repository: ToolkitRepository) : ViewModel() {
    val searchQuery = MutableStateFlow("")
    val filterType = MutableStateFlow(FileFilterType.ALL)
    val sortOrder = MutableStateFlow(FileSortOrder.DATE_DESC)
    val selectedFolder = MutableStateFlow<String?>(null)

    private val _folders = MutableStateFlow(repository.fileStorage.listFolders())
    val folders: StateFlow<List<String>> = _folders

    val files: StateFlow<List<FileHistoryEntity>> = combine(
        repository.allFiles,
        searchQuery,
        filterType,
        sortOrder,
        selectedFolder
    ) { all, q, filter, sort, folder ->
        val filtered = all.filter { File(it.filePath).exists() }.filter { item ->
            val matchQuery = q.isBlank() || item.fileName.contains(q, ignoreCase = true)
            val matchFolder = folder == null || item.folderName == folder
            val matchType = when (filter) {
                FileFilterType.ALL -> true
                FileFilterType.IMAGES -> item.mimeType.startsWith("image/")
                FileFilterType.PDFS -> item.mimeType == "application/pdf"
                FileFilterType.DOCS -> item.fileName.endsWith(".docx", true) ||
                    item.fileName.endsWith(".xlsx", true) ||
                    item.fileName.endsWith(".pptx", true)
                FileFilterType.FAVOURITES -> item.isFavourite
            }
            matchQuery && matchFolder && matchType
        }
        when (sort) {
            FileSortOrder.DATE_DESC -> filtered.sortedByDescending { it.createdAt }
            FileSortOrder.NAME_ASC -> filtered.sortedBy { it.fileName.lowercase() }
            FileSortOrder.SIZE_DESC -> filtered.sortedByDescending { it.fileSizeBytes }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allExistingFiles: StateFlow<List<FileHistoryEntity>> = repository.allFiles
        .combine(MutableStateFlow(Unit)) { list, _ -> list.filter { File(it.filePath).exists() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val storageStats: StateFlow<Pair<Int, Long>> = repository.storageStats.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        0 to 0L
    )

    fun importDocuments(uris: List<Uri>) {
        viewModelScope.launch {
            uris.forEach { uri ->
                runCatching {
                    val copied = repository.fileStorage.copyUriToImported(uri)
                    repository.recordImportedFile(copied)
                }
            }
            _folders.value = repository.fileStorage.listFolders()
        }
    }

    fun createFolder(name: String) {
        repository.fileStorage.createFolder(name)
        _folders.value = repository.fileStorage.listFolders()
    }

    fun toggleFavourite(entity: FileHistoryEntity) {
        viewModelScope.launch { repository.toggleFileFavourite(entity) }
    }

    fun rename(entity: FileHistoryEntity, newName: String) {
        viewModelScope.launch { repository.renameManagedFile(entity, newName) }
    }

    fun delete(entity: FileHistoryEntity) {
        viewModelScope.launch { repository.deleteManagedFile(entity) }
    }
}

@Composable
fun FileManagerScreen() {
    val vm: FileManagerViewModel = appViewModel { FileManagerViewModel(it.repository) }
    val files by vm.files.collectAsStateWithLifecycle()
    val allExisting by vm.allExistingFiles.collectAsStateWithLifecycle()
    val stats by vm.storageStats.collectAsStateWithLifecycle()
    val query by vm.searchQuery.collectAsStateWithLifecycle()
    val filter by vm.filterType.collectAsStateWithLifecycle()
    val sort by vm.sortOrder.collectAsStateWithLifecycle()
    val folders by vm.folders.collectAsStateWithLifecycle()
    val selectedFolder by vm.selectedFolder.collectAsStateWithLifecycle()

    val context = LocalContext.current
    var showCreateFolder by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<FileHistoryEntity?>(null) }
    var renameText by remember { mutableStateOf("") }
    var exportSourceFile by remember { mutableStateOf<File?>(null) }

    val imageBytes = remember(allExisting) {
        allExisting.filter { it.mimeType.startsWith("image/") }.sumOf { it.fileSizeBytes }
    }
    val pdfBytes = remember(allExisting) {
        allExisting.filter { it.mimeType == "application/pdf" }.sumOf { it.fileSizeBytes }
    }
    val docBytes = remember(allExisting) {
        (allExisting.sumOf { it.fileSizeBytes } - imageBytes - pdfBytes).coerceAtLeast(0L)
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            vm.importDocuments(uris)
            Toast.makeText(context, "Imported ${uris.size} file(s) to Vault", Toast.LENGTH_SHORT).show()
        }
    }

    val saveSafLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { destUri ->
        val src = exportSourceFile
        if (destUri != null && src != null) {
            val ok = vm.repository.fileStorage.exportToSafDocument(src, destUri)
            Toast.makeText(context, if (ok) "Exported copy" else "Export failed", Toast.LENGTH_SHORT).show()
        }
        exportSourceFile = null
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            DocuPixTopBar(
                title = "File Vault",
                subtitle = "${stats.first} files • ${formatByteSize(stats.second)}",
                actions = {
                    IconButton(onClick = { showCreateFolder = true }) {
                        Icon(Icons.Filled.CreateNewFolder, contentDescription = "Create folder")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { importLauncher.launch(arrayOf("image/*", "application/pdf", "*/*")) },
                modifier = Modifier.testTag("vault_import_fab")
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Import files")
            }
        }
    ) { padding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(padding),
            contentAlignment = Alignment.TopCenter
        ) {
            val hPad = if (maxWidth < 360.dp) 12.dp else 16.dp
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .widthIn(max = 920.dp)
                    .fillMaxWidth()
            ) {
                // Storage Breakdown Banner
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = hPad, vertical = 8.dp),
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Storage, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text("App Workspace Storage", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "${stats.first} managed files • ${formatByteSize(stats.second)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        val total = (imageBytes + pdfBytes + docBytes).coerceAtLeast(1L).toFloat()
                        if (stats.second > 0L) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            ) {
                                if (imageBytes > 0) {
                                    Box(
                                        modifier = Modifier
                                            .weight((imageBytes / total).coerceAtLeast(0.05f))
                                            .fillMaxHeight()
                                            .background(AccentImage)
                                    )
                                }
                                if (pdfBytes > 0) {
                                    Box(
                                        modifier = Modifier
                                            .weight((pdfBytes / total).coerceAtLeast(0.05f))
                                            .fillMaxHeight()
                                            .background(AccentPdf)
                                    )
                                }
                                if (docBytes > 0) {
                                    Box(
                                        modifier = Modifier
                                            .weight((docBytes / total).coerceAtLeast(0.05f))
                                            .fillMaxHeight()
                                            .background(AccentDoc)
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                StorageLegendDot("Images ${formatByteSize(imageBytes)}", AccentImage)
                                StorageLegendDot("PDFs ${formatByteSize(pdfBytes)}", AccentPdf)
                                StorageLegendDot("Docs ${formatByteSize(docBytes)}", AccentDoc)
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = query,
                    onValueChange = { vm.searchQuery.value = it },
                    placeholder = { Text("Search vault files...") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { vm.searchQuery.value = "" }) {
                                Icon(Icons.Filled.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = hPad, vertical = 4.dp)
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = hPad, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FileFilterType.entries.forEach { ft ->
                        FilterChip(
                            selected = filter == ft,
                            onClick = { vm.filterType.value = ft },
                            label = { Text(ft.label) }
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = hPad, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = selectedFolder == null,
                        onClick = { vm.selectedFolder.value = null },
                        label = { Text("All Folders") }
                    )
                    folders.forEach { folder ->
                        FilterChip(
                            selected = selectedFolder == folder,
                            onClick = { vm.selectedFolder.value = folder },
                            label = { Text(folder) }
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    FileSortOrder.entries.forEach { so ->
                        FilterChip(
                            selected = sort == so,
                            onClick = { vm.sortOrder.value = so },
                            label = { Text("Sort: ${so.label}") }
                        )
                    }
                }

                if (files.isEmpty()) {
                    EmptyVaultState(
                        title = "No Files Here Yet",
                        subtitle = "Import documents with + or export from any DocuPix tool to manage, rename, and share files.",
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    val dateFmt = remember { SimpleDateFormat("MMM d, yyyy", Locale.US) }
                    LazyColumn(
                        contentPadding = PaddingValues(start = hPad, end = hPad, top = 8.dp, bottom = 84.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        items(files, key = { it.id }) { item ->
                            var menuOpen by remember { mutableStateOf(false) }
                            val iconColor = when {
                                item.mimeType == "application/pdf" -> AccentPdf
                                item.mimeType.startsWith("image/") -> AccentImage
                                else -> AccentDoc
                            }
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        openExternalFile(context, vm.repository.fileStorage, File(item.filePath), item.mimeType)
                                    },
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        color = iconColor.copy(alpha = 0.12f),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.size(44.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = when {
                                                    item.mimeType == "application/pdf" -> Icons.Filled.PictureAsPdf
                                                    item.mimeType.startsWith("image/") -> Icons.Filled.Image
                                                    else -> Icons.Filled.Description
                                                },
                                                contentDescription = null,
                                                tint = iconColor
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.fileName,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${formatByteSize(item.fileSizeBytes)} • ${item.folderName} • ${dateFmt.format(Date(item.createdAt))}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(onClick = { vm.toggleFavourite(item) }) {
                                        Icon(
                                            imageVector = if (item.isFavourite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                                            contentDescription = "Favourite file",
                                            tint = if (item.isFavourite) AmberWarning else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Box {
                                        IconButton(onClick = { menuOpen = true }) {
                                            Icon(Icons.Filled.MoreVert, contentDescription = "File actions")
                                        }
                                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                            DropdownMenuItem(
                                                text = { Text("Share") },
                                                leadingIcon = { Icon(Icons.Filled.Share, null) },
                                                onClick = {
                                                    menuOpen = false
                                                    shareExternalFile(context, vm.repository.fileStorage, File(item.filePath), item.mimeType)
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Save to Device") },
                                                leadingIcon = { Icon(Icons.Filled.Download, null) },
                                                onClick = {
                                                    menuOpen = false
                                                    exportSourceFile = File(item.filePath)
                                                    saveSafLauncher.launch(item.fileName)
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Rename") },
                                                leadingIcon = { Icon(Icons.Filled.DriveFileRenameOutline, null) },
                                                onClick = {
                                                    menuOpen = false
                                                    renameTarget = item
                                                    renameText = item.fileName
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Delete") },
                                                leadingIcon = { Icon(Icons.Filled.Delete, null) },
                                                onClick = {
                                                    menuOpen = false
                                                    vm.delete(item)
                                                }
                                            )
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

    if (showCreateFolder) {
        AlertDialog(
            onDismissRequest = { showCreateFolder = false },
            title = { Text("Create Workspace Folder") },
            text = {
                OutlinedTextField(
                    value = newFolderName,
                    onValueChange = { newFolderName = it },
                    label = { Text("Folder Name") },
                    singleLine = true
                )
            },
            dismissButton = {
                TextButton(onClick = { showCreateFolder = false }) { Text("Cancel") }
            },
            confirmButton = {
                Button(onClick = {
                    vm.createFolder(newFolderName)
                    newFolderName = ""
                    showCreateFolder = false
                }) { Text("Create") }
            }
        )
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename File") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    label = { Text("New File Name") },
                    singleLine = true
                )
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancel") }
            },
            confirmButton = {
                Button(onClick = {
                    vm.rename(target, renameText)
                    renameTarget = null
                }) { Text("Rename") }
            }
        )
    }
}

@Composable
private fun StorageLegendDot(label: String, color: androidx.compose.ui.graphics.Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(color)
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
