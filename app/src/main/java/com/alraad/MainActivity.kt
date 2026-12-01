package com.alraad

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.alraad.ui.browser.RedesignedBrowserScreen
import com.alraad.ui.library.LibraryItem
import com.alraad.ui.library.RedesignedLibraryScreen
import com.alraad.ui.player.RedesignedPlayerScreen
import com.alraad.ui.player.StreamOption
import com.alraad.ui.settings.RedesignedSettingsScreen
import com.alraad.ui.theme.AlRaadColors
import com.alraad.ui.theme.AlRaadTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            // RTL-first: Arabic = Rtl, English = Ltr. Flip instantly on toggle.
            // In real app, read from DataStore / AppCompatDelegate locale.
            var isArabic by remember { mutableStateOf(true) }

            CompositionLocalProvider(
                LocalLayoutDirection provides if (isArabic) LayoutDirection.Rtl else LayoutDirection.Ltr,
            ) {
                AlRaadTheme(darkTheme = true) {
                    AlRaadApp(
                        isArabic = isArabic,
                        onToggleLanguage = { isArabic = it },
                    )
                }
            }
        }
    }
}

// [STRIPPED 66 bytes]
// Navigation
// [STRIPPED 66 bytes]

private sealed class RaadDestination(
    val route: String,
    val title: String,
    val titleAr: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    data object Home : RaadDestination("home", "Home", "الرئيسية", Icons.Filled.Home, Icons.Outlined.Home)

    data object Browser : RaadDestination("browser", "Browser", "المتصفح", Icons.Filled.Language, Icons.Outlined.Language)

    data object Library : RaadDestination("library", "Library", "المكتبة", Icons.Filled.VideoLibrary, Icons.Outlined.VideoLibrary)

    data object Settings : RaadDestination("settings", "Settings", "الإعدادات", Icons.Filled.Settings, Icons.Outlined.Settings)

    data object Player : RaadDestination("player", "Player", "المشغل", Icons.Filled.Home, Icons.Outlined.Home) // not in bottom bar
}

private val bottomTabs =
    listOf(
        RaadDestination.Home,
        RaadDestination.Browser,
        RaadDestination.Library,
        RaadDestination.Settings,
    )

@Composable
private fun AlRaadApp(
    isArabic: Boolean,
    onToggleLanguage: (Boolean) -> Unit,
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    // Hide bottom bar on Player — full immersive player
    val showBottomBar = currentRoute != RaadDestination.Player.route

    Scaffold(
        bottomBar = {
            AnimatedVisibility(
                visible = showBottomBar,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
            ) {
                AlRaadBottomBar(
                    currentRoute = currentRoute,
                    isArabic = isArabic,
                    onTabClick = { dest ->
                        navController.navigate(dest.route) {
                            popUpTo(RaadDestination.Home.route) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                )
            }
        },
        containerColor = AlRaadColors.Background,
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = RaadDestination.Home.route,
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
        ) {
            composable(RaadDestination.Home.route) {
                // TODO: Replace with your existing HomeScreen content,
                // wrapped in AlRaadTheme. For now, reuse Library as placeholder
                // so the app compiles before you wire Home.
                RedesignedHomePlaceholder(
                    onOpenBrowser = { navController.navigate(RaadDestination.Browser.route) },
                    onOpenPlayer = { navController.navigate(RaadDestination.Player.route) },
                )
            }
            composable(RaadDestination.Browser.route) {
                RedesignedBrowserScreen(
                    url = "https://example.com",
                    progress = 1f,
                    canGoBack = false,
                    canGoForward = false,
                    sniffedCount = 0,
                    onBack = {},
                    onForward = {},
                    onReload = {},
                    onUrlSubmit = {},
                    onOpenSniffer = {},
                    webViewContent = {
                        // >>> KEEP YOUR EXISTING WebView HERE <<<
                        // Do NOT replace WebView / sniffer logic.
                        // Example: AndroidView(factory = { YourWebViewFactory(it) })
                        Box(modifier = Modifier.fillMaxSize())
                    },
                )
            }
            composable(RaadDestination.Library.route) {
                RedesignedLibraryScreen(
                    items =
                        listOf(
                            LibraryItem("1", "Sample Movie", "Movies • 2024"),
                            LibraryItem("2", "Sample Series", "Series • S1 E1"),
                        ),
                    onItemClick = { navController.navigate(RaadDestination.Player.route) },
                    onOpenBrowser = { navController.navigate(RaadDestination.Browser.route) },
                    onSearch = {},
                )
            }
            composable(RaadDestination.Settings.route) {
                RedesignedSettingsScreen(
                    isArabic = isArabic,
                    onToggleLanguage = onToggleLanguage,
                    onOpenDiagnostics = {},
                    versionName = com.alraad.app.BuildConfig.VERSION_NAME,
                )
            }
            composable(RaadDestination.Player.route) {
                RedesignedPlayerScreen(
                    title = "Sample Title",
                    isPlaying = true,
                    positionMs = 0L,
                    durationMs = 3_600_000L,
                    streams =
                        listOf(
                            StreamOption("1", "Main Stream", "1080p", isDrm = false),
                            StreamOption("2", "Backup", "720p", isDrm = true),
                        ),
                    selectedStreamId = "1",
                    onPlayPause = {},
                    onSeekTo = {},
                    onSeekBy = {},
                    onSelectStream = {},
                    onBack = { navController.popBackStack() },
                    onToggleFullscreen = {},
                )
            }
        }
    }
}

@Composable
private fun AlRaadBottomBar(
    currentRoute: String?,
    isArabic: Boolean,
    onTabClick: (RaadDestination) -> Unit,
) {
    NavigationBar(
        containerColor = AlRaadColors.Surface,
        contentColor = AlRaadColors.TextSecondary,
    ) {
        bottomTabs.forEach { dest ->
            val selected = currentRoute == dest.route
            NavigationBarItem(
                selected = selected,
                onClick = { onTabClick(dest) },
                icon = {
                    Icon(
                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                        contentDescription = if (isArabic) dest.titleAr else dest.title,
                    )
                },
                label = { Text(if (isArabic) dest.titleAr else dest.title) },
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

// Temporary placeholder — delete once you wire your real HomeScreen
@Composable
private fun RedesignedHomePlaceholder(
    onOpenBrowser: () -> Unit,
    onOpenPlayer: () -> Unit,
) {
    androidx.compose.foundation.layout.Column(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(16.dp),
    ) {
        androidx.compose.material3.Text("Al-Raad", style = androidx.compose.material3.MaterialTheme.typography.displayLarge)
        androidx.compose.foundation.layout
            .Spacer(modifier = Modifier.height(12.dp))
        androidx.compose.material3.Text(
            // The real Home screen now lives in com.alraad.ui.home and is wired in
            // AlRaadNavHost; this shell is only a standalone design preview.
            "شاشة الرئيسية — المحتوى الحقيقي في com.alraad.ui.home.",
            color = AlRaadColors.TextSecondary,
        )
        androidx.compose.foundation.layout
            .Spacer(modifier = Modifier.height(16.dp))
        com.alraad.ui.components
            .AlRaadPrimaryButton("افتح المتصفح", onClick = onOpenBrowser)
        androidx.compose.foundation.layout
            .Spacer(modifier = Modifier.height(8.dp))
        com.alraad.ui.components
            .AlRaadSecondaryButton("افتح المشغّل", onClick = onOpenPlayer)
    }
}
