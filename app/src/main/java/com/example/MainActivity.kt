package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Queue
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Queue
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.core.model.ToolCategory
import com.example.data.local.UserSettings
import com.example.ui.navigation.BatchQueueRoute
import com.example.ui.navigation.DocumentConverterRoute
import com.example.ui.navigation.FileManagerRoute
import com.example.ui.navigation.HomeRoute
import com.example.ui.navigation.ImageCompressorRoute
import com.example.ui.navigation.ImageConverterRoute
import com.example.ui.navigation.ImageEditorRoute
import com.example.ui.navigation.ImageMergerRoute
import com.example.ui.navigation.ImageResizerRoute
import com.example.ui.navigation.ImageToPdfRoute
import com.example.ui.navigation.PassportStudioRoute
import com.example.ui.navigation.PdfCompressorRoute
import com.example.ui.navigation.PdfEditorRoute
import com.example.ui.navigation.PdfMergerRoute
import com.example.ui.navigation.PdfPageManagerRoute
import com.example.ui.navigation.PdfProtectionRoute
import com.example.ui.navigation.PdfSplitterRoute
import com.example.ui.navigation.PdfToImageRoute
import com.example.ui.navigation.SettingsRoute
import com.example.ui.navigation.ToolsHubRoute
import com.example.ui.navigation.toRoute
import com.example.ui.screens.batch.BatchQueueScreen
import com.example.ui.screens.converter.DocumentConverterScreen
import com.example.ui.screens.files.FileManagerScreen
import com.example.ui.screens.home.HomeScreen
import com.example.ui.screens.image.ImageCompressorScreen
import com.example.ui.screens.image.ImageConverterScreen
import com.example.ui.screens.image.ImageEditorScreen
import com.example.ui.screens.image.ImageMergerScreen
import com.example.ui.screens.image.ImageResizerScreen
import com.example.ui.screens.passport.PassportStudioScreen
import com.example.ui.screens.pdf.ImageToPdfScreen
import com.example.ui.screens.pdf.PdfCompressorScreen
import com.example.ui.screens.pdf.PdfEditorScreen
import com.example.ui.screens.pdf.PdfMergerScreen
import com.example.ui.screens.pdf.PdfPageManagerScreen
import com.example.ui.screens.pdf.PdfProtectionScreen
import com.example.ui.screens.pdf.PdfSplitterScreen
import com.example.ui.screens.pdf.PdfToImageScreen
import com.example.ui.screens.settings.SettingsScreen
import com.example.ui.screens.tools.ToolsHubScreen
import com.example.ui.theme.DocuPixTheme
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as DocuPixApp
        setContent {
            val settings by app.container.repository.settings.collectAsStateWithLifecycle(
                initialValue = UserSettings()
            )
            val scope = rememberCoroutineScope()
            DocuPixTheme(themeMode = settings.themeMode) {
                DocuPixRoot(
                    currentThemeMode = settings.themeMode,
                    onCycleThemeMode = {
                        val next = when (settings.themeMode) {
                            ThemeMode.SYSTEM -> ThemeMode.DARK
                            ThemeMode.DARK -> ThemeMode.LIGHT
                            ThemeMode.LIGHT -> ThemeMode.SYSTEM
                        }
                        scope.launch {
                            app.container.repository.settingsStore.setThemeMode(next)
                        }
                    }
                )
            }
        }
    }
}

private data class TopLevelTab(
    val label: String,
    val route: Any,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val TOP_LEVEL_TABS = listOf(
    TopLevelTab("Home", HomeRoute, Icons.Filled.Home, Icons.Outlined.Home),
    TopLevelTab("Tools", ToolsHubRoute, Icons.Filled.Build, Icons.Outlined.Build),
    TopLevelTab("Batch", BatchQueueRoute, Icons.Filled.Queue, Icons.Outlined.Queue),
    TopLevelTab("Vault", FileManagerRoute, Icons.Filled.Folder, Icons.Outlined.Folder),
    TopLevelTab("Settings", SettingsRoute, Icons.Filled.Settings, Icons.Outlined.Settings)
)

@Composable
fun DocuPixRoot(
    currentThemeMode: ThemeMode = ThemeMode.SYSTEM,
    onCycleThemeMode: () -> Unit = {}
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = backStackEntry?.destination
    var hubCategoryFilter by remember { mutableStateOf<ToolCategory?>(null) }

    val showTopLevelNav = TOP_LEVEL_TABS.any { tab ->
        currentDest?.hasRoute(tab.route::class) == true
    }

    fun navigateTopTab(route: Any) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWide = maxWidth >= 640.dp

        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (showTopLevelNav && !isWide) {
                    Column {
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant
                        )
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            tonalElevation = 0.dp,
                            windowInsets = WindowInsets.navigationBars
                        ) {
                            TOP_LEVEL_TABS.forEach { tab ->
                                val selected = currentDest?.hasRoute(tab.route::class) == true
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = {
                                        if (tab.route == ToolsHubRoute) hubCategoryFilter = null
                                        navigateTopTab(tab.route)
                                    },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = tab.label
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = tab.label,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (showTopLevelNav && isWide) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        header = {
                            Box(
                                modifier = Modifier
                                    .statusBarsPadding()
                                    .padding(top = 8.dp, bottom = 8.dp)
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        Brush.linearGradient(
                                            listOf(
                                                MaterialTheme.colorScheme.primary,
                                                MaterialTheme.colorScheme.tertiary
                                            )
                                        )
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "DP",
                                    color = Color.White,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    ) {
                        Spacer(Modifier.height(4.dp))
                        TOP_LEVEL_TABS.forEach { tab ->
                            val selected = currentDest?.hasRoute(tab.route::class) == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    if (tab.route == ToolsHubRoute) hubCategoryFilter = null
                                    navigateTopTab(tab.route)
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label, maxLines = 1, softWrap = false) }
                            )
                        }
                    }
                    VerticalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                }

                NavHost(
                    navController = navController,
                    startDestination = HomeRoute,
                    modifier = Modifier.weight(1f),
                    enterTransition = {
                        slideIntoContainer(
                            towards = AnimatedContentTransitionScope.SlideDirection.Start,
                            animationSpec = tween(220)
                        ) + fadeIn(animationSpec = tween(220))
                    },
                    exitTransition = {
                        fadeOut(animationSpec = tween(180))
                    },
                    popEnterTransition = {
                        fadeIn(animationSpec = tween(200))
                    },
                    popExitTransition = {
                        slideOutOfContainer(
                            towards = AnimatedContentTransitionScope.SlideDirection.End,
                            animationSpec = tween(220)
                        ) + fadeOut(animationSpec = tween(200))
                    }
                ) {
                    composable<HomeRoute> {
                        HomeScreen(
                            onNavigateTool = { toolId ->
                                navController.navigate(toolId.toRoute())
                            },
                            onNavigateCategory = { cat ->
                                when (cat) {
                                    ToolCategory.FILE_MANAGER -> navigateTopTab(FileManagerRoute)
                                    ToolCategory.PASSPORT_STUDIO -> navController.navigate(PassportStudioRoute)
                                    else -> {
                                        hubCategoryFilter = cat
                                        navigateTopTab(ToolsHubRoute)
                                    }
                                }
                            },
                            onNavigateSettings = { navigateTopTab(SettingsRoute) },
                            currentThemeMode = currentThemeMode,
                            onCycleThemeMode = onCycleThemeMode
                        )
                    }
                    composable<ToolsHubRoute> {
                        ToolsHubScreen(
                            initialCategory = hubCategoryFilter,
                            onNavigateTool = { toolId -> navController.navigate(toolId.toRoute()) }
                        )
                    }
                    composable<BatchQueueRoute> { BatchQueueScreen() }
                    composable<FileManagerRoute> { FileManagerScreen() }
                    composable<SettingsRoute> { SettingsScreen() }

                    composable<ImageCompressorRoute> { ImageCompressorScreen(onBack = { navController.popBackStack() }) }
                    composable<ImageResizerRoute> { ImageResizerScreen(onBack = { navController.popBackStack() }) }
                    composable<ImageConverterRoute> { ImageConverterScreen(onBack = { navController.popBackStack() }) }
                    composable<PassportStudioRoute> { PassportStudioScreen(onBack = { navController.popBackStack() }) }
                    composable<ImageEditorRoute> { ImageEditorScreen(onBack = { navController.popBackStack() }) }
                    composable<ImageMergerRoute> { ImageMergerScreen(onBack = { navController.popBackStack() }) }

                    composable<PdfMergerRoute> { PdfMergerScreen(onBack = { navController.popBackStack() }) }
                    composable<PdfSplitterRoute> { PdfSplitterScreen(onBack = { navController.popBackStack() }) }
                    composable<PdfCompressorRoute> { PdfCompressorScreen(onBack = { navController.popBackStack() }) }
                    composable<PdfToImageRoute> { PdfToImageScreen(onBack = { navController.popBackStack() }) }
                    composable<ImageToPdfRoute> { ImageToPdfScreen(onBack = { navController.popBackStack() }) }
                    composable<PdfPageManagerRoute> { PdfPageManagerScreen(onBack = { navController.popBackStack() }) }
                    composable<PdfProtectionRoute> { PdfProtectionScreen(onBack = { navController.popBackStack() }) }
                    composable<PdfEditorRoute> { PdfEditorScreen(onBack = { navController.popBackStack() }) }

                    composable<DocumentConverterRoute> { entry ->
                        val args = entry.toRoute<DocumentConverterRoute>()
                        DocumentConverterScreen(
                            initialTypeName = args.initialTypeName,
                            onBack = { navController.popBackStack() }
                        )
                    }
                }
            }
        }
    }
}
