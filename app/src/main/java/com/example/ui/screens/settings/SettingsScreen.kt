package com.example.ui.screens.settings

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.core.model.BUILTIN_PASSPORT_PRESETS
import com.example.core.model.ImageFormatOption
import com.example.core.model.PdfPageSizeOption
import com.example.data.local.UserSettings
import com.example.data.local.formatByteSize
import com.example.data.repository.ToolkitRepository
import com.example.ui.appViewModel
import com.example.ui.components.DocuPixTopBar
import com.example.ui.components.ResponsiveScrollPane
import com.example.ui.components.StudioSectionCard
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(val repository: ToolkitRepository) : ViewModel() {
    val settings: StateFlow<UserSettings> = repository.settings.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        UserSettings()
    )

    fun setTheme(mode: ThemeMode) {
        viewModelScope.launch { repository.settingsStore.setThemeMode(mode) }
    }

    fun setFormat(format: ImageFormatOption) {
        viewModelScope.launch { repository.settingsStore.setDefaultImageFormat(format) }
    }

    fun setQuality(quality: Int) {
        viewModelScope.launch { repository.settingsStore.setDefaultCompressionQuality(quality) }
    }

    fun setOutputFolder(name: String) {
        viewModelScope.launch { repository.settingsStore.setDefaultOutputFolder(name) }
    }

    fun setOutputTreeUri(uriStr: String?) {
        viewModelScope.launch { repository.settingsStore.setDefaultOutputTreeUri(uriStr) }
    }

    fun setPdfPageSize(size: PdfPageSizeOption) {
        viewModelScope.launch { repository.settingsStore.setDefaultPdfPageSize(size) }
    }

    fun setPdfDpi(dpi: Int) {
        viewModelScope.launch { repository.settingsStore.setDefaultPdfDpi(dpi) }
    }

    fun setPassportPreset(id: String) {
        viewModelScope.launch { repository.settingsStore.setDefaultPassportPreset(id) }
    }

    fun setFilePrefix(prefix: String) {
        viewModelScope.launch { repository.settingsStore.setFileNamePrefix(prefix) }
    }

    fun clearHistory(onDone: () -> Unit) {
        viewModelScope.launch {
            repository.clearProcessingHistory()
            onDone()
        }
    }

    fun clearTemp(onDone: (Long) -> Unit) {
        viewModelScope.launch {
            val freed = repository.clearTemporaryFiles()
            onDone(freed)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(onBack: (() -> Unit)? = null) {
    val vm: SettingsViewModel = appViewModel { SettingsViewModel(it.repository) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var prefixDraft by remember(settings.fileNamePrefix) { mutableStateOf(settings.fileNamePrefix) }
    var folderDraft by remember(settings.defaultOutputFolderName) { mutableStateOf(settings.defaultOutputFolderName) }
    var showLicences by remember { mutableStateOf(false) }

    val treeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            vm.setOutputTreeUri(uri.toString())
            Toast.makeText(context, "External SAF export folder linked", Toast.LENGTH_SHORT).show()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            DocuPixTopBar(
                title = "Settings",
                subtitle = "Defaults, storage, privacy & developer info",
                onBack = onBack
            )
        }
    ) { padding ->
        ResponsiveScrollPane(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            maxContentWidth = 820.dp
        ) { _, _ ->
            // Appearance
            item {
                StudioSectionCard(
                    title = "Appearance",
                    subtitle = "Choose light, dark, or system theme"
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ThemeMode.entries.forEach { mode ->
                            val icon = when (mode) {
                                ThemeMode.SYSTEM -> Icons.Filled.BrightnessAuto
                                ThemeMode.LIGHT -> Icons.Filled.LightMode
                                ThemeMode.DARK -> Icons.Filled.DarkMode
                            }
                            FilterChip(
                                selected = settings.themeMode == mode,
                                onClick = { vm.setTheme(mode) },
                                leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                label = { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }) }
                            )
                        }
                    }
                }
            }

            // Image & Compression Defaults
            item {
                StudioSectionCard(title = "Image & Compression Defaults") {
                    Text("Default Output Format", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ImageFormatOption.entries.forEach { fmt ->
                            FilterChip(
                                selected = settings.defaultImageFormat == fmt,
                                onClick = { vm.setFormat(fmt) },
                                label = { Text(fmt.name) }
                            )
                        }
                    }
                    Text(
                        "Default Compression Quality: ${settings.defaultCompressionQuality}%",
                        style = MaterialTheme.typography.labelLarge
                    )
                    Slider(
                        value = settings.defaultCompressionQuality.toFloat(),
                        onValueChange = { vm.setQuality(it.toInt()) },
                        valueRange = 20f..100f
                    )
                }
            }

            // PDF & Passport Defaults
            item {
                StudioSectionCard(title = "PDF & Passport Defaults") {
                    Text("Default PDF Page Size", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PdfPageSizeOption.entries.forEach { size ->
                            FilterChip(
                                selected = settings.defaultPdfPageSize == size,
                                onClick = { vm.setPdfPageSize(size) },
                                label = { Text(size.name) }
                            )
                        }
                    }
                    Text("Default Export Resolution (DPI)", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(72, 150, 300).forEach { dpi ->
                            FilterChip(
                                selected = settings.defaultPdfDpi == dpi,
                                onClick = { vm.setPdfDpi(dpi) },
                                label = { Text("$dpi DPI") }
                            )
                        }
                    }
                    Text("Default Passport Preset", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        BUILTIN_PASSPORT_PRESETS.forEach { preset ->
                            FilterChip(
                                selected = settings.defaultPassportPresetId == preset.id,
                                onClick = { vm.setPassportPreset(preset.id) },
                                label = { Text(preset.name.substringBefore(" (")) }
                            )
                        }
                    }
                }
            }

            // Output Folder & File Naming
            item {
                StudioSectionCard(title = "Output Folder & Naming") {
                    OutlinedTextField(
                        value = folderDraft,
                        onValueChange = { folderDraft = it },
                        label = { Text("Vault Output Folder") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = prefixDraft,
                        onValueChange = { prefixDraft = it },
                        label = { Text("File Name Prefix") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(onClick = {
                            vm.setOutputFolder(folderDraft)
                            vm.setFilePrefix(prefixDraft)
                            Toast.makeText(context, "Naming preferences saved", Toast.LENGTH_SHORT).show()
                        }) {
                            Text("Save Preferences")
                        }
                        OutlinedButton(onClick = { treeLauncher.launch(null) }) {
                            Icon(Icons.Filled.Folder, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (settings.defaultOutputTreeUri == null) "Link SAF Folder" else "Change SAF Folder")
                        }
                    }
                }
            }

            // Maintenance & Cleanup
            item {
                StudioSectionCard(title = "Storage & Cleanup") {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                vm.clearTemp { freed ->
                                    Toast.makeText(context, "Cleared ${formatByteSize(freed)} temp cache", Toast.LENGTH_SHORT).show()
                                }
                            }
                        ) {
                            Icon(Icons.Filled.CleaningServices, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Clear Temp")
                        }
                        OutlinedButton(
                            onClick = {
                                vm.clearHistory {
                                    Toast.makeText(context, "Processing history cleared", Toast.LENGTH_SHORT).show()
                                }
                            }
                        ) {
                            Icon(Icons.Filled.DeleteSweep, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Clear History")
                        }
                    }
                }
            }

            // Privacy & About DocuPix (with Rohit Choudhary attribution)
            item {
                StudioSectionCard(title = "Privacy & About DocuPix") {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Person,
                                contentDescription = "Developer",
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "Built by Rohit Choudhary",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "This application was built by Rohit Choudhary as a 100% offline, privacy-first PDF & Image studio.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Row(verticalAlignment = Alignment.Top) {
                        Icon(Icons.Filled.Security, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "All image processing, PDF editing, OCR, and document conversions run 100% locally on your device. No cloud uploads, no AI APIs, no analytics, and no account required.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    OutlinedButton(onClick = { showLicences = true }) {
                        Icon(Icons.Filled.Info, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Open-Source Licences")
                    }

                    Text(
                        "DocuPix Studio v1.0 • Built by Rohit Choudhary",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    if (showLicences) {
        AlertDialog(
            onDismissRequest = { showLicences = false },
            title = { Text("Open-Source Licences") },
            text = {
                Text(
                    "• Apache PDFBox Android (com.tom-roush:pdfbox-android) — Apache License 2.0\n" +
                        "• AndroidX Jetpack Compose, Room, DataStore, WorkManager, ExifInterface — Apache License 2.0\n" +
                        "• Coil Image Loading — Apache License 2.0\n" +
                        "• Google ML Kit Text Recognition (On-Device) — Google APIs Terms of Service\n" +
                        "• Kotlinx Coroutines & Serialization — Apache License 2.0",
                    style = MaterialTheme.typography.bodySmall
                )
            },
            confirmButton = {
                TextButton(onClick = { showLicences = false }) { Text("Close") }
            }
        )
    }
}
