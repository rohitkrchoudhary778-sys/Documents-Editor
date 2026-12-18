package com.example.ui.screens.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.core.model.ToolCategory
import com.example.core.model.ToolId
import com.example.data.repository.ToolkitRepository
import com.example.ui.appViewModel
import com.example.ui.components.DocuPixTopBar
import com.example.ui.screens.home.ToolListRowCard
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ToolsHubViewModel(private val repository: ToolkitRepository) : ViewModel() {
    val favouriteIds: StateFlow<Set<ToolId>> = repository.favouriteToolIds.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptySet()
    )

    fun toggleFavourite(toolId: ToolId, currentlyFav: Boolean) {
        viewModelScope.launch {
            repository.toggleFavouriteTool(toolId, currentlyFav)
        }
    }
}

@Composable
fun ToolsHubScreen(
    initialCategory: ToolCategory? = null,
    onNavigateTool: (ToolId) -> Unit
) {
    val vm: ToolsHubViewModel = appViewModel { ToolsHubViewModel(it.repository) }
    val favIds by vm.favouriteIds.collectAsStateWithLifecycle()
    var selectedCategory by remember(initialCategory) { mutableStateOf(initialCategory) }
    var query by remember { mutableStateOf("") }

    val tools = remember(selectedCategory, query, favIds) {
        ToolId.entries
            .filter { tool ->
                val matchCat = selectedCategory == null || tool.category == selectedCategory
                val matchQuery = query.isBlank() ||
                    tool.title.contains(query, ignoreCase = true) ||
                    tool.description.contains(query, ignoreCase = true)
                matchCat && matchQuery
            }
            .sortedByDescending { it in favIds }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            DocuPixTopBar(
                title = "All Tools",
                subtitle = "${ToolId.entries.size} offline utilities • Tap ★ to pin"
            )
        }
    ) { padding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(padding),
            contentAlignment = Alignment.TopCenter
        ) {
            val isWide = maxWidth >= 680.dp
            val hPad = if (maxWidth < 360.dp) 12.dp else 16.dp

            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .widthIn(max = 1040.dp)
                    .fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search tools by name or format...") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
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
                        .padding(horizontal = hPad, vertical = 8.dp)
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = hPad, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedCategory == null,
                        onClick = { selectedCategory = null },
                        label = { Text("All (${ToolId.entries.size})") }
                    )
                    ToolCategory.entries.forEach { cat ->
                        val catCount = ToolId.entries.count { it.category == cat }
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat },
                            label = { Text("${cat.title} ($catCount)") }
                        )
                    }
                }

                if (isWide) {
                    val rows = tools.chunked(2)
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = hPad, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(rows) { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                pair.forEach { tool ->
                                    val isFav = tool in favIds
                                    ToolListRowCard(
                                        tool = tool,
                                        onClick = { onNavigateTool(tool) },
                                        isFavourite = isFav,
                                        onToggleFavourite = { vm.toggleFavourite(tool, isFav) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (pair.size == 1) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = hPad, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(tools, key = { it.name }) { tool ->
                            val isFav = tool in favIds
                            ToolListRowCard(
                                tool = tool,
                                onClick = { onNavigateTool(tool) },
                                isFavourite = isFav,
                                onToggleFavourite = { vm.toggleFavourite(tool, isFav) }
                            )
                        }
                    }
                }
            }
        }
    }
}
