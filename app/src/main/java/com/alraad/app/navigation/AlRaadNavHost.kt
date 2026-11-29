package com.alraad.app.navigation

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import com.alraad.feature.browser.ui.BrowserScreen
import com.alraad.feature.browser.ui.BrowserViewModel
import com.alraad.feature.library.settings.DiagnosticsScreen
import com.alraad.feature.library.settings.SettingsDiagnosticsViewModel
import com.alraad.feature.library.settings.SettingsScreen
import com.alraad.feature.library.ui.BookmarksScreen
import com.alraad.feature.library.ui.HistoryBookmarksViewModel
import com.alraad.feature.library.ui.HistoryScreen
import com.alraad.feature.library.ui.LibraryScreen
import com.alraad.feature.library.ui.LibraryViewModel
import com.alraad.feature.player.ui.PlayerScreen
import com.alraad.feature.player.ui.PlayerViewModel

private data class Section(val route: String, val label: String, val icon: ImageVector)

private val SECTIONS =
    listOf(
        Section(Routes.BROWSER, "المتصفح", Icons.Filled.Home),
        Section(Routes.LIBRARY, "المكتبة", Icons.Filled.PlayArrow),
        Section(Routes.HISTORY, "السجل", Icons.Filled.List),
        Section(Routes.BOOKMARKS, "الإشارات", Icons.Filled.Star),
        Section(Routes.SETTINGS, "الإعدادات", Icons.Filled.Settings),
    )

/** Single-activity navigation: bottom bar across the five top-level sections. */
@Composable
fun AlRaadNavHost(navController: NavHostController) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    Scaffold(
        bottomBar = {
            // Owner directive: the bottom bar hides while the player is on screen.
            if (currentRoute != Routes.PLAYER) {
                NavigationBar {
                    SECTIONS.forEach { section ->
                        NavigationBarItem(
                            selected = currentRoute == section.route,
                            onClick = {
                                navController.navigate(section.route) {
                                    // No saveState/restoreState: restoring a saved PLAYER
                                    // back-stack entry resurfaced the player route with a
                                    // cleared selection (the "no stream selected" placeholder
                                    // after section switches, owner finding 6). Section state
                                    // survives in the TabManager singleton instead.
                                    popUpTo(Routes.BROWSER)
                                    launchSingleTop = true
                                }
                            },
                            icon = { Icon(section.icon, contentDescription = section.label) },
                            label = { Text(section.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = Routes.BROWSER,
            modifier = Modifier.padding(padding),
        ) {
            browserDestination(navController)
            libraryDestination(navController)
            historyBookmarksDestinations(navController)
            playerDestination()
            settingsDestination(navController)
        }
    }
}

private fun NavGraphBuilder.browserDestination(navController: NavHostController) {
    composable(Routes.BROWSER) {
        val viewModel: BrowserViewModel = hiltViewModel()
        val context = LocalContext.current
        val settings by viewModel.settings.collectAsState()
        val detectedStreams by viewModel.detectedStreams.collectAsState()
        BrowserScreen(
            tabManager = viewModel.tabManager,
            webViewIntegration = viewModel.webViewIntegration,
            diagnosticsLogger = viewModel.diagnosticsLogger,
            sniffer = viewModel.sniffer,
            subtitleSniffer = viewModel.subtitleSniffer,
            settings = settings,
            onExit = { context.findActivity()?.finish() },
            handlers =
                com.alraad.feature.browser.ui.BrowserHandlers(
                    detectedStreams =
                        com.alraad.feature.browser.ui.DetectedStreamsUi(
                            streams = detectedStreams,
                            onPlay = { item ->
                                viewModel.playStream(item)
                                navController.navigate(Routes.PLAYER)
                            },
                            onCopy = viewModel::copyStream,
                            onSave = viewModel::saveStream,
                        ),
                    actions =
                        com.alraad.feature.browser.ui.BrowserActions(
                            onPageStarted = viewModel::recordPageStarted,
                            onPageFinished = viewModel::recordPageFinished,
                            onBookmark = viewModel::bookmarkLastVisited,
                        ),
                ),
        )
    }
}

private fun NavGraphBuilder.libraryDestination(navController: NavHostController) {
    composable(Routes.LIBRARY) {
        val libraryViewModel: LibraryViewModel = hiltViewModel()
        val playerViewModel: PlayerViewModel = hiltViewModel()
        val context = LocalContext.current
        LibraryScreen(
            viewModel = libraryViewModel,
            onPlay = { saved ->
                playerViewModel.controller.play(saved.stream)
                navController.navigate(Routes.PLAYER)
            },
            onCopyUrl = { saved ->
                val clipboard =
                    context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("stream url", saved.stream.url))
            },
            onOpenSource = { saved ->
                saved.sourcePageUrl?.let { page ->
                    context.startActivity(
                        android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(page)),
                    )
                }
            },
        )
    }
}

private fun NavGraphBuilder.historyBookmarksDestinations(navController: NavHostController) {
    composable(Routes.HISTORY) {
        val navigationViewModel: HistoryBookmarkNavigationViewModel = hiltViewModel()
        HistoryScreen(
            viewModel = hiltViewModel<HistoryBookmarksViewModel>(),
            onOpen = { url ->
                navigationViewModel.open(url) {
                    navController.navigate(Routes.BROWSER) {
                        // Same options as the bottom bar. With saveState + restoreState the pop of this screen
                        // is saved under BROWSER and immediately restored, so the browser never surfaces.
                        popUpTo(Routes.BROWSER)
                        launchSingleTop = true
                    }
                }
            },
        )
    }
    composable(Routes.BOOKMARKS) {
        val navigationViewModel: HistoryBookmarkNavigationViewModel = hiltViewModel()
        BookmarksScreen(
            viewModel = hiltViewModel<HistoryBookmarksViewModel>(),
            onOpen = { url ->
                navigationViewModel.open(url) {
                    navController.navigate(Routes.BROWSER) {
                        // Same options as the bottom bar. With saveState + restoreState the pop of this screen
                        // is saved under BROWSER and immediately restored, so the browser never surfaces.
                        popUpTo(Routes.BROWSER)
                        launchSingleTop = true
                    }
                }
            },
        )
    }
}

private fun NavGraphBuilder.playerDestination() {
    composable(Routes.PLAYER) {
        val playerViewModel: PlayerViewModel = hiltViewModel()
        val playbackRequest by playerViewModel.controller.currentPlaybackRequest.collectAsState()
        val current = playbackRequest
        if (current != null) {
            PlayerScreen(controller = playerViewModel.controller, playbackRequest = current)
        } else {
            PlaceholderScreen("لم يتم اختيار بث بعد")
        }
    }
}

private fun NavGraphBuilder.settingsDestination(navController: NavHostController) {
    composable(Routes.SETTINGS) {
        SettingsScreen(
            viewModel = hiltViewModel<SettingsDiagnosticsViewModel>(),
            onOpenDiagnostics = { navController.navigate(Routes.DIAGNOSTICS) },
        )
    }
    composable(Routes.DIAGNOSTICS) {
        val context = LocalContext.current
        DiagnosticsScreen(
            viewModel = hiltViewModel<SettingsDiagnosticsViewModel>(),
            onExport = { text ->
                // User-initiated file export: write the log to app cache and hand it
                // to the share sheet as a .txt via FileProvider. Falls back to the
                // clipboard if the file cannot be written or no share target exists.
                runCatching {
                    val dir = java.io.File(context.cacheDir, "diagnostics").apply { mkdirs() }
                    val file = java.io.File(dir, "alraad-diagnostics-" + System.currentTimeMillis() + ".txt")
                    file.writeText(text)
                    val uri =
                        androidx.core.content.FileProvider.getUriForFile(
                            context,
                            context.packageName + ".fileprovider",
                            file,
                        )
                    val send =
                        android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(android.content.Intent.EXTRA_STREAM, uri)
                            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                    context.startActivity(android.content.Intent.createChooser(send, null))
                }.onFailure {
                    val clipboard =
                        context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("diagnostics log", text))
                }
            },
        )
    }
}

private tailrec fun Context.findActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

@Composable
private fun PlaceholderScreen(label: String) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text = label, style = MaterialTheme.typography.headlineMedium)
    }
}
