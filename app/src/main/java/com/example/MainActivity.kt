package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.local.DownloadStatus
import com.example.ui.PrimeViewModel
import com.example.ui.screens.DownloadsScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.CrimsonPulse
import com.example.ui.theme.PrimeDownloaderTheme
import kotlinx.coroutines.launch

const val ROUTE_HOME = "home"
const val ROUTE_DOWNLOADS = "downloads"
const val ROUTE_HISTORY = "history"
const val ROUTE_SETTINGS = "settings"

private data class PrimeNavDestination(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val navDestinations = listOf(
    PrimeNavDestination(
        route = ROUTE_HOME,
        labelRes = R.string.nav_home,
        selectedIcon = Icons.Filled.Search,
        unselectedIcon = Icons.Outlined.Search,
        testTag = "nav_tab_home"
    ),
    PrimeNavDestination(
        route = ROUTE_DOWNLOADS,
        labelRes = R.string.nav_downloads,
        selectedIcon = Icons.Filled.Download,
        unselectedIcon = Icons.Outlined.Download,
        testTag = "nav_tab_downloads"
    ),
    PrimeNavDestination(
        route = ROUTE_HISTORY,
        labelRes = R.string.nav_history,
        selectedIcon = Icons.Filled.History,
        unselectedIcon = Icons.Outlined.History,
        testTag = "nav_tab_history"
    ),
    PrimeNavDestination(
        route = ROUTE_SETTINGS,
        labelRes = R.string.nav_settings,
        selectedIcon = Icons.Filled.Settings,
        unselectedIcon = Icons.Outlined.Settings,
        testTag = "nav_tab_settings"
    )
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as PrimeDownloaderApp).container
        setContent {
            val viewModel: PrimeViewModel = viewModel(
                factory = PrimeViewModel.factory(
                    inspectorService = container.videoInspectorService,
                    downloadRepository = container.downloadRepository,
                    preferencesRepository = container.preferencesRepository
                )
            )
            PrimeDownloaderRoot(viewModel = viewModel)
        }
    }
}

@Composable
fun PrimeDownloaderRoot(viewModel: PrimeViewModel) {
    val prefs by viewModel.userPreferences.collectAsStateWithLifecycle()
    val homeState by viewModel.homeState.collectAsStateWithLifecycle()
    val activeDownloads by viewModel.activeDownloads.collectAsStateWithLifecycle()
    val historyItems by viewModel.historyItems.collectAsStateWithLifecycle()

    val activeRunningCount = remember(activeDownloads) {
        activeDownloads.count {
            it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.DOWNLOADING
        }
    }

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current

    LaunchedEffect(homeState.actionMessage) {
        val msg = homeState.actionMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearActionMessage()
        }
    }

    val navigateToTab: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    PrimeDownloaderTheme(darkTheme = prefs.darkMode) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavRail = maxWidth >= 600.dp

            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                bottomBar = {
                    if (!useNavRail) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            tonalElevation = 0.dp
                        ) {
                            navDestinations.forEach { dest ->
                                val selected = currentDestination?.hierarchy?.any { it.route == dest.route } == true
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateToTab(dest.route) },
                                    modifier = Modifier.testTag(dest.testTag),
                                    icon = {
                                        NavTabIcon(
                                            dest = dest,
                                            selected = selected,
                                            activeRunningCount = activeRunningCount
                                        )
                                    },
                                    label = { Text(stringResource(dest.labelRes)) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = CrimsonPulse,
                                        selectedTextColor = CrimsonPulse,
                                        indicatorColor = CrimsonPulse.copy(alpha = 0.16f),
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                )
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
                    if (useNavRail) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            navDestinations.forEach { dest ->
                                val selected = currentDestination?.hierarchy?.any { it.route == dest.route } == true
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { navigateToTab(dest.route) },
                                    modifier = Modifier.testTag(dest.testTag),
                                    icon = {
                                        NavTabIcon(
                                            dest = dest,
                                            selected = selected,
                                            activeRunningCount = activeRunningCount
                                        )
                                    },
                                    label = { Text(stringResource(dest.labelRes)) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = CrimsonPulse,
                                        selectedTextColor = CrimsonPulse,
                                        indicatorColor = CrimsonPulse.copy(alpha = 0.16f),
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                )
                            }
                        }
                    }

                    NavHost(
                        navController = navController,
                        startDestination = ROUTE_HOME,
                        modifier = Modifier.weight(1f)
                    ) {
                        composable(ROUTE_HOME) {
                            HomeScreen(
                                uiState = homeState,
                                onUrlChanged = viewModel::onUrlChanged,
                                onPasteUrl = viewModel::pasteUrl,
                                onClearUrl = viewModel::clearUrl,
                                onInspectClick = viewModel::inspectCurrentUrl,
                                onSelectSample = viewModel::selectSampleUrl,
                                onOwnershipChanged = viewModel::setOwnershipConfirmed,
                                onDownloadClick = {
                                    viewModel.startDownload(
                                        onStarted = { navigateToTab(ROUTE_DOWNLOADS) }
                                    )
                                },
                                onOpenOriginal = { url ->
                                    if (!viewModel.openExternalUrl(context, url)) {
                                        coroutineScope.launch {
                                            snackbarHostState.showSnackbar("No browser app available to open this URL.")
                                        }
                                    }
                                },
                                onShareLink = { url, title ->
                                    viewModel.shareUrl(context, url, title)
                                }
                            )
                        }

                        composable(ROUTE_DOWNLOADS) {
                            DownloadsScreen(
                                activeDownloads = activeDownloads,
                                onCancelDownload = viewModel::cancelDownload,
                                onDismissDownload = viewModel::dismissActiveDownload,
                                onOpenCompletedVideo = { historyId ->
                                    if (!viewModel.openDownloadedById(context, historyId)) {
                                        coroutineScope.launch {
                                            snackbarHostState.showSnackbar("No video player app found or file was removed.")
                                        }
                                    }
                                },
                                onNavigateToAnalyze = { navigateToTab(ROUTE_HOME) }
                            )
                        }

                        composable(ROUTE_HISTORY) {
                            HistoryScreen(
                                items = historyItems,
                                onOpenVideo = { item ->
                                    if (!viewModel.openDownloadedVideo(context, item)) {
                                        coroutineScope.launch {
                                            snackbarHostState.showSnackbar("Saved file is missing or no media player is installed.")
                                        }
                                    }
                                },
                                onRetry = { item ->
                                    viewModel.retryHistoryItem(
                                        item = item,
                                        onStarted = { navigateToTab(ROUTE_DOWNLOADS) }
                                    )
                                },
                                onOpenOriginal = { url ->
                                    if (!viewModel.openExternalUrl(context, url)) {
                                        coroutineScope.launch {
                                            snackbarHostState.showSnackbar("No browser app available to open this URL.")
                                        }
                                    }
                                },
                                onDeleteItem = viewModel::deleteHistoryItem,
                                onClearHistory = viewModel::clearHistory,
                                onNavigateToAnalyze = { navigateToTab(ROUTE_HOME) }
                            )
                        }

                        composable(ROUTE_SETTINGS) {
                            SettingsScreen(
                                preferences = prefs,
                                historyCount = historyItems.size,
                                onDarkModeChanged = viewModel::setDarkMode,
                                onWifiOnlyChanged = viewModel::setWifiOnly,
                                onExportPublicChanged = viewModel::setExportToPublicDownloads,
                                onClearHistory = viewModel::clearHistory
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NavTabIcon(
    dest: PrimeNavDestination,
    selected: Boolean,
    activeRunningCount: Int
) {
    val iconVector = if (selected) dest.selectedIcon else dest.unselectedIcon
    if (dest.route == ROUTE_DOWNLOADS && activeRunningCount > 0) {
        BadgedBox(
            badge = {
                Badge(containerColor = CrimsonPulse) {
                    Text(activeRunningCount.toString())
                }
            }
        ) {
            Icon(imageVector = iconVector, contentDescription = stringResource(dest.labelRes))
        }
    } else {
        Icon(imageVector = iconVector, contentDescription = stringResource(dest.labelRes))
    }
}
