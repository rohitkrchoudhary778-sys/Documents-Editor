package com.example.ui.screens.pdf

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.core.model.AppResult
import com.example.core.model.PdfPageItem
import com.example.core.model.PdfSecurityInfo
import com.example.core.model.ToolId
import com.example.data.repository.ToolkitRepository
import com.example.domain.engine.PdfEngine
import com.example.ui.appViewModel
import com.example.ui.components.DocuPixTopBar
import com.example.ui.components.OutputFileResultCard
import com.example.ui.components.ProcessingProgressCard
import com.example.ui.components.ResponsiveScrollPane
import com.example.ui.components.StudioDropZoneCard
import com.example.ui.components.StudioSectionCard
import com.example.ui.theme.AccentPdf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

class PdfAdvancedViewModel(
    val repository: ToolkitRepository,
    private val pdfEngine: PdfEngine
) : ViewModel() {

    val primaryUri = MutableStateFlow<Uri?>(null)
    val pageItems = MutableStateFlow<List<PdfPageItem>>(emptyList())
    val thumbMap = MutableStateFlow<Map<Pair<Uri?, Int>, Bitmap>>(emptyMap())
    val securityInfo = MutableStateFlow<PdfSecurityInfo?>(null)
    val outputState = MutableStateFlow<AppResult<File>>(AppResult.Idle)

    fun isFav(toolId: ToolId): StateFlow<Boolean> = repository.favouriteToolIds
        .map { toolId in it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    fun toggleFav(toolId: ToolId, current: Boolean) {
        viewModelScope.launch { repository.toggleFavouriteTool(toolId, current) }
    }

    fun loadForPageManager(uri: Uri) {
        primaryUri.value = uri
        outputState.value = AppResult.Idle
        viewModelScope.launch {
            runCatching {
                val info = pdfEngine.getPdfInfo(uri)
                val thumbs = pdfEngine.renderThumbnails(uri, maxPages = 40, thumbWidth = 140)
                val map = mutableMapOf<Pair<Uri?, Int>, Bitmap>()
                thumbs.forEachIndexed { idx, bmp -> map[uri to idx] = bmp }
                thumbMap.value = map
                pageItems.value = (0 until info.pageCount).map { idx ->
                    PdfPageItem(originalPageIndex = idx, sourceUri = uri)
                }
            }.onFailure {
                outputState.value = AppResult.Error(it.message ?: "Unable to load PDF.")
            }
        }
    }

    fun appendFromPdf(extraUri: Uri) {
        viewModelScope.launch {
            runCatching {
                val info = pdfEngine.getPdfInfo(extraUri)
                val thumbs = pdfEngine.renderThumbnails(extraUri, maxPages = 20, thumbWidth = 140)
                val map = thumbMap.value.toMutableMap()
                thumbs.forEachIndexed { idx, bmp -> map[extraUri to idx] = bmp }
                thumbMap.value = map
                pageItems.value = pageItems.value + (0 until info.pageCount).map { idx ->
                    PdfPageItem(originalPageIndex = idx, sourceUri = extraUri)
                }
            }
        }
    }

    fun rotatePage(idx: Int) {
        val list = pageItems.value.toMutableList()
        val cur = list.getOrNull(idx) ?: return
        list[idx] = cur.copy(rotationAdded = (cur.rotationAdded + 90) % 360)
        pageItems.value = list
    }

    fun duplicatePage(idx: Int) {
        val list = pageItems.value.toMutableList()
        val cur = list.getOrNull(idx) ?: return
        list.add(idx + 1, cur)
        pageItems.value = list
    }

    fun insertBlankAfter(idx: Int) {
        val list = pageItems.value.toMutableList()
        list.add(idx + 1, PdfPageItem(originalPageIndex = -1, isBlankInserted = true))
        pageItems.value = list
    }

    fun movePage(idx: Int, delta: Int) {
        val list = pageItems.value.toMutableList()
        val target = idx + delta
        if (idx in list.indices && target in list.indices) {
            val item = list.removeAt(idx)
            list.add(target, item)
            pageItems.value = list
        }
    }

    fun deletePage(idx: Int) {
        val list = pageItems.value.toMutableList()
        if (list.size > 1 && idx in list.indices) {
            list.removeAt(idx)
            pageItems.value = list
        }
    }

    fun saveManagedPdf() {
        val uri = primaryUri.value ?: return
        val items = pageItems.value
        viewModelScope.launch {
            outputState.value = AppResult.Loading(0.4f, "Rebuilding PDF page structure...")
            try {
                val s = repository.settings.first()
                val out = pdfEngine.applyPageManagerChanges(uri, items, s.fileNamePrefix, s.defaultOutputFolderName)
                repository.recordOutputFile(
                    ToolId.PDF_PAGE_MANAGER,
                    repository.fileStorage.getDisplayName(uri),
                    out,
                    repository.fileStorage.getFileSize(uri),
                    "Organized ${items.size} pages"
                )
                outputState.value = AppResult.Success(out)
            } catch (e: Exception) {
                outputState.value = AppResult.Error(e.message ?: "Failed to save PDF.", e)
            }
        }
    }

    fun inspectSecurity(uri: Uri, password: String? = null) {
        primaryUri.value = uri
        outputState.value = AppResult.Idle
        viewModelScope.launch {
            runCatching {
                securityInfo.value = pdfEngine.getPdfInfo(uri, password)
            }.onFailure {
                securityInfo.value = null
                outputState.value = AppResult.Error(it.message ?: "Encrypted PDF or invalid password.")
            }
        }
    }

    fun protectPdf(
        userPass: String,
        ownerPass: String,
        allowPrint: Boolean,
        allowModify: Boolean,
        allowCopy: Boolean,
        allowForms: Boolean
    ) {
        val uri = primaryUri.value ?: return
        viewModelScope.launch {
            outputState.value = AppResult.Loading(0.5f, "Encrypting PDF...")
            try {
                val s = repository.settings.first()
                val out = pdfEngine.protectPdf(
                    uri, userPass, ownerPass, allowPrint, allowModify, allowCopy, allowForms,
                    s.fileNamePrefix, s.defaultOutputFolderName
                )
                repository.recordOutputFile(
                    ToolId.PDF_PROTECTION,
                    repository.fileStorage.getDisplayName(uri),
                    out,
                    repository.fileStorage.getFileSize(uri),
                    "Password protected PDF"
                )
                outputState.value = AppResult.Success(out)
            } catch (e: Exception) {
                outputState.value = AppResult.Error(e.message ?: "Encryption failed.", e)
            }
        }
    }

    fun unlockPdf(password: String) {
        val uri = primaryUri.value ?: return
        viewModelScope.launch {
            outputState.value = AppResult.Loading(0.5f, "Verifying password & decrypting...")
            try {
                val s = repository.settings.first()
                val out = pdfEngine.unlockPdf(uri, password, s.fileNamePrefix, s.defaultOutputFolderName)
                repository.recordOutputFile(
                    ToolId.PDF_PROTECTION,
                    repository.fileStorage.getDisplayName(uri),
                    out,
                    repository.fileStorage.getFileSize(uri),
                    "Unlocked PDF with authorized password"
                )
                outputState.value = AppResult.Success(out)
            } catch (e: Exception) {
                outputState.value = AppResult.Error(e.message ?: "Invalid password or decryption error.", e)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PdfPageManagerScreen(onBack: () -> Unit) {
    val vm: PdfAdvancedViewModel = appViewModel { PdfAdvancedViewModel(it.repository, it.pdfEngine) }
    val uri by vm.primaryUri.collectAsStateWithLifecycle()
    val items by vm.pageItems.collectAsStateWithLifecycle()
    val thumbs by vm.thumbMap.collectAsStateWithLifecycle()
    val state by vm.outputState.collectAsStateWithLifecycle()
    val isFav by remember { vm.isFav(ToolId.PDF_PAGE_MANAGER) }.collectAsStateWithLifecycle()

    val primaryPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) vm.loadForPageManager(it)
    }
    val appendPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) vm.appendFromPdf(it)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            DocuPixTopBar(
                title = "PDF Page Manager",
                subtitle = "Rotate, reorder, duplicate, delete & insert",
                onBack = onBack,
                isFavourite = isFav,
                onToggleFavourite = { vm.toggleFav(ToolId.PDF_PAGE_MANAGER, isFav) }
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
                if (uri == null) {
                    StudioDropZoneCard(
                        icon = Icons.Filled.Tune,
                        title = "Organize PDF Pages",
                        subtitle = "Rotate individual pages, reorder, duplicate, delete, or insert blank pages.",
                        supportedFormats = listOf("ROTATE", "REORDER", "BLANK PAGE", "APPEND PDF"),
                        accentColor = AccentPdf
                    ) {
                        Button(onClick = { primaryPicker.launch(arrayOf("application/pdf")) }) {
                            Icon(Icons.Filled.PictureAsPdf, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Open PDF Document")
                        }
                    }
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(onClick = { primaryPicker.launch(arrayOf("application/pdf")) }) {
                            Icon(Icons.Filled.PictureAsPdf, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Change PDF")
                        }
                        OutlinedButton(onClick = { appendPicker.launch(arrayOf("application/pdf")) }) {
                            Icon(Icons.Filled.Add, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Append Another PDF")
                        }
                    }
                }
            }

            itemsIndexed(items) { idx, item ->
                val bmp = if (!item.isBlankInserted) thumbs[item.sourceUri to item.originalPageIndex] else null
                Card(
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp, 74.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.White)
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (bmp != null) {
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = "Page ${idx + 1}",
                                        modifier = Modifier.rotate(item.rotationAdded.toFloat())
                                    )
                                } else {
                                    Text("Blank", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    if (item.isBlankInserted) "Blank Page (Inserted)" else "Source Page ${item.originalPageIndex + 1}",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    "Output Position #${idx + 1} • Rotation +${item.rotationAdded}°",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            IconButton(onClick = { vm.rotatePage(idx) }) { Icon(Icons.Filled.RotateRight, "Rotate") }
                            IconButton(onClick = { vm.duplicatePage(idx) }) { Icon(Icons.Filled.ContentCopy, "Duplicate") }
                            IconButton(onClick = { vm.insertBlankAfter(idx) }) { Icon(Icons.Filled.NoteAdd, "Insert blank") }
                            IconButton(onClick = { vm.movePage(idx, -1) }, enabled = idx > 0) { Icon(Icons.Filled.ArrowUpward, "Move up") }
                            IconButton(onClick = { vm.movePage(idx, 1) }, enabled = idx < items.lastIndex) { Icon(Icons.Filled.ArrowDownward, "Move down") }
                            IconButton(onClick = { vm.deletePage(idx) }, enabled = items.size > 1) { Icon(Icons.Filled.Delete, "Delete") }
                        }
                    }
                }
            }

            if (items.isNotEmpty()) {
                item {
                    Button(
                        onClick = { vm.saveManagedPdf() },
                        enabled = state !is AppResult.Loading,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                    ) {
                        Icon(Icons.Filled.Save, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Save Reorganized PDF (${items.size} pages)")
                    }
                }
            }

            when (val r = state) {
                is AppResult.Loading -> item { ProcessingProgressCard(r.progress, r.statusMessage) }
                is AppResult.Error -> item { Text(r.message, color = MaterialTheme.colorScheme.error) }
                is AppResult.Success -> item {
                    OutputFileResultCard(
                        file = r.data,
                        originalBytes = uri?.let { vm.repository.fileStorage.getFileSize(it) },
                        headline = "PDF Pages Updated",
                        fileStorage = vm.repository.fileStorage
                    )
                }
                AppResult.Idle -> Unit
            }
        }
    }
}

@Composable
fun PdfProtectionScreen(onBack: () -> Unit) {
    val vm: PdfAdvancedViewModel = appViewModel { PdfAdvancedViewModel(it.repository, it.pdfEngine) }
    val uri by vm.primaryUri.collectAsStateWithLifecycle()
    val info by vm.securityInfo.collectAsStateWithLifecycle()
    val state by vm.outputState.collectAsStateWithLifecycle()
    val isFav by remember { vm.isFav(ToolId.PDF_PROTECTION) }.collectAsStateWithLifecycle()

    var tab by remember { mutableIntStateOf(0) }
    var userPass by remember { mutableStateOf("") }
    var ownerPass by remember { mutableStateOf("") }
    var allowPrint by remember { mutableStateOf(true) }
    var allowModify by remember { mutableStateOf(false) }
    var allowCopy by remember { mutableStateOf(false) }
    var allowForms by remember { mutableStateOf(true) }
    var currentPass by remember { mutableStateOf("") }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) vm.inspectSecurity(it)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            DocuPixTopBar(
                title = "PDF Protection",
                subtitle = "Encrypt, set permissions & authorized unlock",
                onBack = onBack,
                isFavourite = isFav,
                onToggleFavourite = { vm.toggleFav(ToolId.PDF_PROTECTION, isFav) }
            )
        }
    ) { padding ->
        ResponsiveScrollPane(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            maxContentWidth = 820.dp
        ) { _, _ ->
            item {
                if (uri == null) {
                    StudioDropZoneCard(
                        icon = Icons.Filled.Lock,
                        title = "Protect or Unlock PDF",
                        subtitle = "Encrypt PDFs with AES passwords and granular permissions, or unlock with an authorized password.",
                        supportedFormats = listOf("USER PASS", "OWNER PASS", "PERMISSIONS"),
                        accentColor = AccentPdf
                    ) {
                        Button(onClick = { picker.launch(arrayOf("application/pdf")) }) {
                            Icon(Icons.Filled.PictureAsPdf, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Select PDF Document")
                        }
                    }
                } else {
                    StudioSectionCard(
                        title = vm.repository.fileStorage.getDisplayName(uri!!),
                        stepNumber = "01",
                        trailing = {
                            OutlinedButton(onClick = { picker.launch(arrayOf("application/pdf")) }) {
                                Text("Change")
                            }
                        }
                    ) {}
                }
            }

            info?.let { sec ->
                item {
                    StudioSectionCard(title = "Security Status") {
                        Text(
                            "Encrypted: ${if (sec.isEncrypted) "Yes" else "No"} • Pages: ${sec.pageCount}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            "Permissions — Print: ${sec.canPrint}, Modify: ${sec.canModify}, Copy: ${sec.canExtractContent}, Forms: ${sec.canFillForms}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (uri != null) {
                item {
                    TabRow(selectedTabIndex = tab) {
                        Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Add Password") })
                        Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Remove Password") })
                    }
                }

                item {
                    StudioSectionCard(stepNumber = "02", title = if (tab == 0) "Encryption & Permissions" else "Authorized Decryption") {
                        if (tab == 0) {
                            OutlinedTextField(
                                value = userPass,
                                onValueChange = { userPass = it },
                                label = { Text("Open Password (User)") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = ownerPass,
                                onValueChange = { ownerPass = it },
                                label = { Text("Permissions Password (Owner, optional)") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            PermRow("Allow Printing", allowPrint) { allowPrint = it }
                            PermRow("Allow Editing / Annotations", allowModify) { allowModify = it }
                            PermRow("Allow Text Copying", allowCopy) { allowCopy = it }
                            PermRow("Allow Form Filling", allowForms) { allowForms = it }
                            Button(
                                onClick = { vm.protectPdf(userPass, ownerPass, allowPrint, allowModify, allowCopy, allowForms) },
                                enabled = (userPass.isNotBlank() || ownerPass.isNotBlank()) && state !is AppResult.Loading,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                            ) {
                                Icon(Icons.Filled.Lock, null)
                                Spacer(Modifier.width(8.dp))
                                Text("Encrypt & Save PDF")
                            }
                        } else {
                            Text(
                                "Authorized decryption only: enter the document's current password to remove security restrictions.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedTextField(
                                value = currentPass,
                                onValueChange = { currentPass = it },
                                label = { Text("Current PDF Password") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = { vm.unlockPdf(currentPass) },
                                enabled = currentPass.isNotEmpty() && state !is AppResult.Loading,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                            ) {
                                Icon(Icons.Filled.LockOpen, null)
                                Spacer(Modifier.width(8.dp))
                                Text("Verify & Unlock PDF")
                            }
                        }
                    }
                }
            }

            when (val r = state) {
                is AppResult.Loading -> item { ProcessingProgressCard(r.progress, r.statusMessage) }
                is AppResult.Error -> item { Text(r.message, color = MaterialTheme.colorScheme.error) }
                is AppResult.Success -> item {
                    OutputFileResultCard(
                        file = r.data,
                        originalBytes = null,
                        headline = "Protected / Unlocked PDF Ready",
                        fileStorage = vm.repository.fileStorage
                    )
                }
                AppResult.Idle -> Unit
            }
        }
    }
}

@Composable
private fun PermRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
