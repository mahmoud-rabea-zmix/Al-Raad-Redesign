package com.alraad.feature.browser.ui

import com.alraad.core.adblocker.impl.WebViewIntegrationHelper
import com.alraad.core.common.contracts.AppSettings
import com.alraad.core.common.contracts.DiagnosticsLogger
import com.alraad.core.common.contracts.UserScript
import com.alraad.core.common.contracts.UserScriptReportStore
import com.alraad.core.common.contracts.UserScriptStorage
import com.alraad.core.common.fakes.FakeUserScriptStorage
import com.alraad.feature.browser.sniffer.SubtitleSniffer
import com.alraad.feature.browser.tabs.TabManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Services the WebView surface needs, grouped to keep the composable signature small. */
data class BrowserWebViewEnvironment(
    val tabManager: TabManager,
    val webViewIntegration: WebViewIntegrationHelper,
    val diagnosticsLogger: DiagnosticsLogger,
    val sniffer: com.alraad.feature.browser.sniffer.StreamSniffer,
    val subtitleSniffer: SubtitleSniffer,
    val settings: AppSettings,
    val webViewPool: BrowserWebViewPool,
    /** User scripts to inject into browsed pages; defaults to none (tests, previews). */
    val userScripts: StateFlow<List<UserScript>> = MutableStateFlow(emptyList()),
    /** Shared in-memory results of running scripts; defaults to a fresh store (tests, previews). */
    val userScriptReportStore: UserScriptReportStore = UserScriptReportStore(),
    /** Private per-script storage the injected API reads and writes; in-memory in tests and previews. */
    val userScriptStorage: UserScriptStorage = FakeUserScriptStorage(),
)
