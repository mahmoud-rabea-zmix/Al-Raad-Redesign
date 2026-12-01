package com.alraad.feature.browser.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.alraad.core.adblocker.impl.WebViewIntegrationHelper
import com.alraad.core.common.contracts.AppSettings
import com.alraad.core.common.contracts.DiagnosticsLogger
import com.alraad.core.designsystem.theme.AlRaadColors
import com.alraad.feature.browser.sniffer.StreamSniffer
import com.alraad.feature.browser.sniffer.SubtitleSniffer
import com.alraad.feature.browser.tabs.BrowserTab
import com.alraad.feature.browser.tabs.TabManager

@Suppress("LongParameterList")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(
    tabManager: TabManager,
    webViewIntegration: WebViewIntegrationHelper,
    diagnosticsLogger: DiagnosticsLogger,
    sniffer: StreamSniffer,
    subtitleSniffer: SubtitleSniffer,
    settings: AppSettings,
    modifier: Modifier = Modifier,
    handlers: BrowserHandlers = BrowserHandlers(),
    onExit: () -> Unit = {},
) {
    val state =
        rememberBrowserScreenState(
            tabManager = tabManager,
            webViewIntegration = webViewIntegration,
            diagnosticsLogger = diagnosticsLogger,
            sniffer = sniffer,
            subtitleSniffer = subtitleSniffer,
            settings = settings,
            handlers = handlers,
        )

    BrowserTabLifecycle(
        tabManager = tabManager,
        settings = settings,
        liveTabIds = state.liveTabIds,
        activeTabId = state.activeTabId,
        pageTabAssociators = state.pageTabAssociators,
        webViewPool = state.webViewPool,
        lifecycleOwner = state.lifecycleOwner,
    )

    BrowserBackNavigation(
        activeTab = state.activeTab,
        tabManager = tabManager,
        webViewPool = state.webViewPool,
        pageTabAssociator = state.pageTabAssociator,
        onLoadingChange = { state.isLoading.value = it },
        onExit = onExit,
    )

    // The stream picker opens automatically once a stream is detected (as before),
    // and can be reopened from the sniffer button in the redesigned toolbar.
    LaunchedEffect(state.detectedStreams.isNotEmpty()) {
        if (state.detectedStreams.isNotEmpty()) state.snifferSheetOpen.value = true
    }

    BrowserScreenContent(
        state = state,
        tabManager = tabManager,
        handlers = handlers,
        modifier = modifier,
    )
}

/** Values derived from the tab manager and the WebView pool; the screen owns the rest. */
private data class BrowserScreenState(
    val activeTab: BrowserTab?,
    val activeTabId: String?,
    val isLoading: MutableState<Boolean>,
    val backgroundColor: Color,
    val applicationContext: Context,
    val lifecycleOwner: LifecycleOwner,
    val webViewPool: BrowserWebViewPool,
    val pageTabAssociators: MutableMap<String, PageTabAssociator>,
    val pageTabAssociator: PageTabAssociator,
    val liveTabIds: Set<String>,
    val environment: BrowserWebViewEnvironment,
    val detectedStreams: List<DetectedStreamItem>,
    val snifferSheetOpen: MutableState<Boolean>,
)

@Composable
private fun rememberBrowserScreenState(
    tabManager: TabManager,
    webViewIntegration: WebViewIntegrationHelper,
    diagnosticsLogger: DiagnosticsLogger,
    sniffer: StreamSniffer,
    subtitleSniffer: SubtitleSniffer,
    settings: AppSettings,
    handlers: BrowserHandlers,
): BrowserScreenState {
    val tabState by tabManager.state.collectAsState()
    val activeTab = tabState.tabs.firstOrNull { it.id == tabState.activeTabId }
    val isLoading = remember { mutableStateOf(false) }
    val backgroundColor = AlRaadColors.Background
    val applicationContext = LocalContext.current.applicationContext
    val lifecycleOwner = LocalLifecycleOwner.current
    val webViewPool = remember(tabManager, applicationContext) { tabManager.webViewPool(applicationContext) }
    val pageTabAssociators = remember { mutableMapOf<String, PageTabAssociator>() }
    val pageTabAssociator =
        activeTab?.let { pageTabAssociators.getOrPut(it.id) { PageTabAssociator() } } ?: PageTabAssociator()
    val liveTabIds = tabState.tabs.map { it.id }.toSet()
    val browserWebViewEnvironment =
        createBrowserWebViewEnvironment(
            tabManager,
            webViewIntegration,
            diagnosticsLogger,
            sniffer,
            subtitleSniffer,
            settings,
            webViewPool,
        )
    val detectedStreams = handlers.detectedStreams.streams
    val snifferSheetOpen = remember { mutableStateOf(false) }
    return BrowserScreenState(
        activeTab = activeTab,
        activeTabId = tabState.activeTabId,
        isLoading = isLoading,
        backgroundColor = backgroundColor,
        applicationContext = applicationContext,
        lifecycleOwner = lifecycleOwner,
        webViewPool = webViewPool,
        pageTabAssociators = pageTabAssociators,
        pageTabAssociator = pageTabAssociator,
        liveTabIds = liveTabIds,
        environment = browserWebViewEnvironment,
        detectedStreams = detectedStreams,
        snifferSheetOpen = snifferSheetOpen,
    )
}

private data class BrowserChromeActions(
    val onBack: () -> Unit,
    val onForward: () -> Unit,
    val onReload: () -> Unit,
    val onUrlSubmit: (String) -> Unit,
    val onOpenSniffer: () -> Unit,
    val onBookmark: () -> Unit,
)

@Composable
private fun BrowserScreenContent(
    state: BrowserScreenState,
    tabManager: TabManager,
    handlers: BrowserHandlers,
    modifier: Modifier = Modifier,
) {
    // Redesigned chrome around the untouched WebView host: tab lifecycle, back
    // navigation, sniffer and ad blocking all live in the helpers above.
    Box(modifier = modifier.fillMaxSize()) {
        BrowserChrome(
            url = state.activeTab?.url ?: "",
            isLoading = state.isLoading.value,
            canGoBack = state.activeTab?.let { state.webViewPool.get(it.id)?.canGoBack() } == true,
            canGoForward = state.activeTab?.let { state.webViewPool.get(it.id)?.canGoForward() } == true,
            sniffedCount = state.detectedStreams.size,
            actions =
                BrowserChromeActions(
                    onBack = { state.activeTab?.let { state.webViewPool.get(it.id)?.goBack() } },
                    onForward = { state.activeTab?.let { state.webViewPool.get(it.id)?.goForward() } },
                    onReload = { state.activeTab?.let { state.webViewPool.get(it.id)?.reload() } },
                    onUrlSubmit = { raw ->
                        val url = normalizeAddress(raw)
                        val id = state.activeTabId ?: tabManager.openTab(url).id
                        tabManager.updateTab(id, url = url)
                    },
                    onOpenSniffer = { state.snifferSheetOpen.value = true },
                    onBookmark = { handlers.actions.onBookmark() },
                ),
            webViewContent = {
                BrowserWebViewHost(
                    activeTab = state.activeTab,
                    environment = state.environment,
                    backgroundColor = state.backgroundColor,
                    handlers = handlers,
                    pageTabAssociator = state.pageTabAssociator,
                    onLoadingChange = { state.isLoading.value = it },
                )
            },
        )
    }

    SnifferStreamSheet(
        open = state.snifferSheetOpen.value,
        items = state.detectedStreams,
        onPlay = { item ->
            state.snifferSheetOpen.value = false
            handlers.detectedStreams.onPlay(item)
        },
        onCopy = handlers.detectedStreams.onCopy,
        onSave = handlers.detectedStreams.onSave,
        onDismiss = { state.snifferSheetOpen.value = false },
    )
}

@Composable
private fun BrowserChrome(
    url: String,
    isLoading: Boolean,
    canGoBack: Boolean,
    canGoForward: Boolean,
    sniffedCount: Int,
    actions: BrowserChromeActions,
    webViewContent: @Composable () -> Unit,
) {
    RedesignedBrowserScreen(
        url = url,
        progress = if (isLoading) 0.5f else 1f,
        canGoBack = canGoBack,
        canGoForward = canGoForward,
        sniffedCount = sniffedCount,
        onBack = actions.onBack,
        onForward = actions.onForward,
        onReload = actions.onReload,
        onUrlSubmit = actions.onUrlSubmit,
        onOpenSniffer = actions.onOpenSniffer,
        onBookmark = actions.onBookmark,
        webViewContent = webViewContent,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SnifferStreamSheet(
    open: Boolean,
    items: List<DetectedStreamItem>,
    onPlay: (DetectedStreamItem) -> Unit,
    onCopy: (DetectedStreamItem) -> Unit,
    onSave: (DetectedStreamItem, String) -> Unit,
    onDismiss: () -> Unit,
) {
    if (open) {
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            // Open fully expanded: the default partial state showed only the drag handle
            // when the picker had nothing to render yet.
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            DetectedStreamPicker(
                items = items,
                onPlay = onPlay,
                onCopy = onCopy,
                onSave = onSave,
            )
        }
    }
}

@Composable
private fun BrowserTabLifecycle(
    tabManager: TabManager,
    settings: AppSettings,
    liveTabIds: Set<String>,
    activeTabId: String?,
    pageTabAssociators: MutableMap<String, PageTabAssociator>,
    webViewPool: BrowserWebViewPool,
    lifecycleOwner: LifecycleOwner,
) {
    LaunchedEffect(liveTabIds) {
        pageTabAssociators.keys.retainAll(liveTabIds)
        webViewPool.retainTabs(liveTabIds)
    }
    LaunchedEffect(activeTabId) {
        webViewPool.activate(activeTabId)
    }
    DisposableEffect(lifecycleOwner, webViewPool, tabManager) {
        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_PAUSE -> webViewPool.pauseAll()
                    Lifecycle.Event.ON_RESUME -> webViewPool.activate(tabManager.state.value.activeTabId)
                    else -> Unit
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            // Preserve history but release callbacks that may capture the old Activity/NavController.
            webViewPool.pauseAll()
            webViewPool.detachCallbacks()
        }
    }
    LaunchedEffect(Unit) {
        if (tabManager.state.value.tabs
                .isEmpty()
        ) {
            tabManager.openTab(settings.homepageUrl)
        }
    }
}

private fun createBrowserWebViewEnvironment(
    tabManager: TabManager,
    webViewIntegration: WebViewIntegrationHelper,
    diagnosticsLogger: DiagnosticsLogger,
    sniffer: StreamSniffer,
    subtitleSniffer: SubtitleSniffer,
    settings: AppSettings,
    webViewPool: BrowserWebViewPool,
): BrowserWebViewEnvironment =
    BrowserWebViewEnvironment(
        tabManager = tabManager,
        webViewIntegration = webViewIntegration,
        diagnosticsLogger = diagnosticsLogger,
        sniffer = sniffer,
        subtitleSniffer = subtitleSniffer,
        settings = settings,
        webViewPool = webViewPool,
    )

@Composable
private fun BrowserWebViewHost(
    activeTab: BrowserTab?,
    environment: BrowserWebViewEnvironment,
    backgroundColor: Color,
    handlers: BrowserHandlers,
    pageTabAssociator: PageTabAssociator,
    onLoadingChange: (Boolean) -> Unit,
) {
    key(activeTab?.id) {
        BrowserWebView(
            activeTab = activeTab,
            environment = environment,
            backgroundColor = backgroundColor,
            handlers = handlers,
            pageTabAssociator = pageTabAssociator,
            onLoadingChange = onLoadingChange,
        )
    }
}

@Composable
private fun BrowserBackNavigation(
    activeTab: BrowserTab?,
    tabManager: TabManager,
    webViewPool: BrowserWebViewPool,
    pageTabAssociator: PageTabAssociator,
    onLoadingChange: (Boolean) -> Unit,
    onExit: () -> Unit,
) {
    BackHandler {
        val tab = activeTab ?: return@BackHandler
        val webView = webViewPool.get(tab.id)
        val result =
            handleBrowserBack(
                tabUrl = tab.url,
                canGoBack = { webView?.canGoBack() == true },
                goBack = { webView?.goBack() },
                returnToSearch = {
                    webView?.apply {
                        loadUrl("about:blank")
                        clearHistory()
                    }
                    // The tab goes back to the search screen: its previous URL must load again if retyped.
                    pageTabAssociator.resetSynced(tab.id)
                    tabManager.updateTab(tab.id, url = "")
                    onLoadingChange(false)
                },
            )
        // Nowhere left to go back to (blank tab, no history): exit the browser.
        if (result == BrowserBackResult.STAY) {
            onExit()
        }
    }
}
