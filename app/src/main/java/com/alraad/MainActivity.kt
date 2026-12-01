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
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.alraad.core.designsystem.theme.AlRaadColors
import com.alraad.feature.browser.ui.RedesignedBrowserScreen
import com.alraad.ui.home.RedesignedHomeScreen
import com.alraad.ui.library.LibraryItem
import com.alraad.ui.library.RedesignedLibraryScreen
import com.alraad.ui.player.RedesignedPlayerScreen
import com.alraad.ui.player.StreamOption
import com.alraad.ui.settings.RedesignedSettingsScreen
import com.alraad.ui.settings.SettingsScreenState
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
                AlRaadTheme {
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

private val sampleLibraryItems =
    listOf(
        LibraryItem("1", "Sample Movie", "Movies • 2024"),
        LibraryItem("2", "Sample Series", "Series • S1 E1"),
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
        AlRaadNavGraph(
            navController = navController,
            isArabic = isArabic,
            onToggleLanguage = onToggleLanguage,
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
        )
    }
}

@Composable
private fun AlRaadNavGraph(
    navController: NavHostController,
    isArabic: Boolean,
    onToggleLanguage: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    NavHost(
        navController = navController,
        startDestination = RaadDestination.Home.route,
        modifier = modifier,
    ) {
        composable(RaadDestination.Home.route) { HomeRoute(navController = navController) }
        composable(RaadDestination.Browser.route) { BrowserRoute() }
        composable(RaadDestination.Library.route) { LibraryRoute(navController = navController) }
        composable(RaadDestination.Settings.route) {
            SettingsRoute(isArabic = isArabic, onToggleLanguage = onToggleLanguage)
        }
        composable(RaadDestination.Player.route) { PlayerRoute(navController = navController) }
    }
}

@Composable
private fun HomeRoute(navController: NavHostController) {
    RedesignedHomeScreen(
        items = sampleLibraryItems,
        onItemClick = { navController.navigate(RaadDestination.Player.route) },
        onOpenBrowser = { navController.navigate(RaadDestination.Browser.route) },
        onSearch = { navController.navigate(RaadDestination.Browser.route) },
    )
}

@Composable
private fun BrowserRoute() {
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

@Composable
private fun LibraryRoute(navController: NavHostController) {
    RedesignedLibraryScreen(
        items = sampleLibraryItems,
        onItemClick = { navController.navigate(RaadDestination.Player.route) },
        onOpenBrowser = { navController.navigate(RaadDestination.Browser.route) },
        onSearch = {},
    )
}

@Composable
private fun SettingsRoute(
    isArabic: Boolean,
    onToggleLanguage: (Boolean) -> Unit,
) {
    RedesignedSettingsScreen(
        state =
            SettingsScreenState(
                isArabic = isArabic,
                versionName = com.alraad.app.BuildConfig.VERSION_NAME,
            ),
        onToggleLanguage = onToggleLanguage,
        onOpenDiagnostics = {},
    )
}

@Composable
private fun PlayerRoute(navController: NavHostController) {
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
