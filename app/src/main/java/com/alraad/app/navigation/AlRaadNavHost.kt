// The nav graph declares each destination and section composable as its own small function.
@file:Suppress("TooManyFunctions")

package com.alraad.app.navigation

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import com.alraad.app.BuildConfig
import com.alraad.core.designsystem.theme.AlRaadColors
import com.alraad.feature.browser.ui.BrowserCacheViewModel
import com.alraad.feature.browser.ui.BrowserScreen
import com.alraad.feature.browser.ui.BrowserViewModel
import com.alraad.feature.library.settings.DiagnosticsScreen
import com.alraad.feature.library.settings.SettingsDiagnosticsViewModel
import com.alraad.feature.library.ui.BookmarksScreen
import com.alraad.feature.library.ui.HistoryBookmarksViewModel
import com.alraad.feature.library.ui.HistoryScreen
import com.alraad.feature.library.ui.LibraryViewModel
import com.alraad.feature.player.impl.Media3PlayerController
import com.alraad.feature.player.impl.PlaybackDefaults
import com.alraad.feature.player.ui.PlayerScreen
import com.alraad.feature.player.ui.PlayerViewModel
import com.alraad.ui.home.RedesignedHomeScreen
import com.alraad.ui.library.LibraryItem
import com.alraad.ui.library.RedesignedLibraryScreen
import com.alraad.ui.settings.RedesignedSettingsScreen
import com.alraad.ui.settings.SettingsScreenState

private data class Section(
    val route: String,
    val label: String,
    val icon: ImageVector,
)

private val SECTIONS =
    listOf(
        Section(Routes.HOME, "الرئيسية", Icons.Filled.Home),
        Section(Routes.BROWSER, "المتصفح", Icons.Filled.Language),
        Section(Routes.LIBRARY, "المكتبة", Icons.Filled.PlayArrow),
        Section(Routes.HISTORY, "السجل", Icons.Filled.List),
        Section(Routes.BOOKMARKS, "الإشارات", Icons.Filled.Star),
        Section(Routes.SETTINGS, "الإعدادات", Icons.Filled.Settings),
    )

/** Single-activity navigation: bottom bar across the six top-level sections. */
@Composable
fun AlRaadNavHost(
    navController: NavHostController,
    isArabic: Boolean,
    onToggleLanguage: (Boolean) -> Unit,
) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    Scaffold(
        bottomBar = {
            SectionBottomBar(currentRoute = currentRoute, navController = navController)
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = Routes.BROWSER,
            modifier = Modifier.padding(padding),
        ) {
            homeDestination(navController)
            browserDestination(navController)
            libraryDestination(navController)
            historyBookmarksDestinations(navController)
            playerDestination()
            settingsDestination(navController, isArabic, onToggleLanguage)
        }
    }
}

/** Bottom bar across the sections; hides (animated) while the player is on screen. */
@Composable
private fun SectionBottomBar(
    currentRoute: String?,
    navController: NavHostController,
) {
    // Owner directive: the bottom bar hides while the player is on screen.
    AnimatedVisibility(
        visible = currentRoute != Routes.PLAYER,
        enter = fadeIn(animationSpec = tween()) + slideInVertically(animationSpec = tween()) { it },
        exit = fadeOut(animationSpec = tween()) + slideOutVertically(animationSpec = tween()) { it },
    ) {
        NavigationBar(
            containerColor = AlRaadColors.Surface,
            contentColor = AlRaadColors.TextSecondary,
        ) {
            SECTIONS.forEach { section ->
                NavigationBarItem(
                    selected = currentRoute == section.route,
                    onClick = {
                        navController.navigate(section.route) {
                            // saveState/restoreState are back on: the player session
                            // (request + position + speed + quality) is persisted,
                            // so a restored PLAYER entry rebuilds instead of
                            // landing on the "no stream selected" placeholder.
                            popUpTo(Routes.BROWSER) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    icon = { Icon(section.icon, contentDescription = section.label) },
                    label = { Text(section.label) },
                    colors =
                        NavigationBarItemDefaults.colors(
                            selectedIconColor = Color.White,
                            selectedTextColor = Color.White,
                            unselectedIconColor = AlRaadColors.TextSecondary,
                            unselectedTextColor = AlRaadColors.TextSecondary,
                            indicatorColor = AlRaadColors.Primary,
                        ),
                )
            }
        }
    }
}

private fun NavGraphBuilder.homeDestination(navController: NavHostController) {
    composable(Routes.HOME) {
        val libraryViewModel: LibraryViewModel = hiltViewModel()
        val playerViewModel: PlayerViewModel = hiltViewModel()
        val streams by libraryViewModel.streams.collectAsState()
        RedesignedHomeScreen(
            items =
                streams.map { saved ->
                    LibraryItem(
                        id = saved.id.toString(),
                        title = saved.title,
                        meta =
                            saved.stream.format.name + " • " +
                                (saved.sourcePageUrl?.let { Uri.parse(it).host } ?: saved.stream.url),
                        posterUrl = saved.thumbnailUrl,
                    )
                },
            onItemClick = { item ->
                streams.firstOrNull { it.id.toString() == item.id }?.let { saved ->
                    playerViewModel.controller.play(saved.stream)
                    navController.navigate(Routes.PLAYER)
                }
            },
            onOpenBrowser = { navController.navigate(Routes.BROWSER) },
            onSearch = { navController.navigate(Routes.BROWSER) },
        )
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
        val streams by libraryViewModel.streams.collectAsState()
        RedesignedLibraryScreen(
            items =
                streams.map { saved ->
                    LibraryItem(
                        id = saved.id.toString(),
                        title = saved.title,
                        meta =
                            saved.stream.format.name + " • " +
                                (saved.sourcePageUrl?.let { Uri.parse(it).host } ?: saved.stream.url),
                        posterUrl = saved.thumbnailUrl,
                    )
                },
            onItemClick = { item ->
                streams.firstOrNull { it.id.toString() == item.id }?.let { saved ->
                    playerViewModel.controller.play(saved.stream)
                    navController.navigate(Routes.PLAYER)
                }
            },
            onOpenBrowser = { navController.navigate(Routes.BROWSER) },
            onSearch = {},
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
    composable(
        route = Routes.PLAYER,
        enterTransition = { slideInVertically(animationSpec = tween()) { it } + fadeIn(animationSpec = tween()) },
        exitTransition = { fadeOut(animationSpec = tween()) },
        popEnterTransition = { fadeIn(animationSpec = tween()) },
        popExitTransition = { slideOutVertically(animationSpec = tween()) { it } + fadeOut(animationSpec = tween()) },
    ) {
        val playerViewModel: PlayerViewModel = hiltViewModel()
        val settingsViewModel: SettingsDiagnosticsViewModel = hiltViewModel()
        val settings by settingsViewModel.settings.collectAsState()
        val playbackRequest by playerViewModel.controller.currentPlaybackRequest.collectAsState()
        // After a process death the in-memory request is gone while the restored
        // back stack still lands here: restore the saved session instead of the
        // "no stream selected" placeholder.
        LaunchedEffect(playbackRequest) {
            if (playbackRequest == null) playerViewModel.controller.restoreSession()
        }
        val current = playbackRequest
        if (current != null) {
            PlayerScreen(
                controller = playerViewModel.controller,
                playbackRequest = current,
                defaults =
                    PlaybackDefaults(
                        speed = settings.defaultPlaybackSpeed,
                        subtitlesEnabled = settings.subtitlesEnabled,
                        quality = settings.preferredQuality?.let { Media3PlayerController.QualityLimit(it) },
                    ),
            )
        } else {
            PlaceholderScreen("لم يتم اختيار بث بعد")
        }
    }
}

private fun NavGraphBuilder.settingsDestination(
    navController: NavHostController,
    isArabic: Boolean,
    onToggleLanguage: (Boolean) -> Unit,
) {
    composable(Routes.SETTINGS) {
        SettingsDestinationContent(navController, isArabic, onToggleLanguage)
    }
    composable(Routes.DIAGNOSTICS) {
        val context = LocalContext.current
        DiagnosticsScreen(
            viewModel = hiltViewModel<SettingsDiagnosticsViewModel>(),
            onExport = { text ->
                val message =
                    when (exportDiagnostics(context, text) { context.startActivity(it) }) {
                        ExportResult.SHARED -> null
                        ExportResult.EMPTY -> "لا يوجد ما يُصدَّر / Nothing to export"
                        ExportResult.COPIED_INSTEAD ->
                            "تعذر التصدير، تم النسخ بدلًا منه / Export failed, copied instead"
                        ExportResult.FAILED -> "تعذر التصدير / Export failed"
                    }
                message?.let {
                    android.widget.Toast
                        .makeText(context, it, android.widget.Toast.LENGTH_SHORT)
                        .show()
                }
            },
            onCopy = { text ->
                val message =
                    when (copyDiagnostics(context, text)) {
                        CopyResult.COPIED -> "تم النسخ / Copied"
                        CopyResult.EMPTY -> "لا يوجد ما يُنسخ / Nothing to copy"
                        CopyResult.FAILED -> "تعذر النسخ / Copy failed"
                    }
                android.widget.Toast
                    .makeText(context, message, android.widget.Toast.LENGTH_SHORT)
                    .show()
            },
        )
    }
}

@Composable
private fun SettingsDestinationContent(
    navController: NavHostController,
    isArabic: Boolean,
    onToggleLanguage: (Boolean) -> Unit,
) {
    val settingsViewModel: SettingsDiagnosticsViewModel = hiltViewModel()
    val browserCacheViewModel: BrowserCacheViewModel = hiltViewModel()
    val settings by settingsViewModel.settings.collectAsState()
    RedesignedSettingsScreen(
        state =
            SettingsScreenState(
                isArabic = isArabic,
                versionName = BuildConfig.VERSION_NAME,
                adBlockEnabled = settings.adBlockEnabled,
                javaScriptEnabled = settings.javaScriptEnabled,
                userAgentMode = settings.userAgentMode,
                defaultPlaybackSpeed = settings.defaultPlaybackSpeed,
                subtitlesEnabled = settings.subtitlesEnabled,
                preferredQuality = settings.preferredQuality,
            ),
        onToggleLanguage = onToggleLanguage,
        onOpenDiagnostics = { navController.navigate(Routes.DIAGNOSTICS) },
        onToggleAdBlock = { on -> settingsViewModel.update { it.copy(adBlockEnabled = on) } },
        onToggleJavaScript = { on -> settingsViewModel.update { it.copy(javaScriptEnabled = on) } },
        onSelectDefaultSpeed = { speed -> settingsViewModel.update { it.copy(defaultPlaybackSpeed = speed) } },
        onToggleSubtitles = { on -> settingsViewModel.update { it.copy(subtitlesEnabled = on) } },
        onSelectPreferredQuality = { quality -> settingsViewModel.update { it.copy(preferredQuality = quality) } },
        onSelectUserAgent = { mode -> settingsViewModel.update { it.copy(userAgentMode = mode) } },
        onClearCache = { browserCacheViewModel.clearBrowserCache() },
    )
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
