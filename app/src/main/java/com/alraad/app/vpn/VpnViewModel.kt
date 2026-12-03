package com.alraad.app.vpn

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alraad.core.common.contracts.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Drives the Settings VPN section: server list, toggle, country, permission flow. */
@HiltViewModel
@Suppress("TooManyFunctions") // one ViewModel owns toggle + country + list + permission
class VpnViewModel
    @Inject
    constructor(
        private val controller: VpnController,
        private val settingsRepository: SettingsRepository,
        private val gateClient: VpnGateClient,
    ) : ViewModel() {
        private val _uiState = MutableStateFlow(VpnUiState())
        val uiState: StateFlow<VpnUiState> = _uiState.asStateFlow()

        private var servers: List<VpnServer> = emptyList()
        private var pendingServer: VpnServer? = null
        private var selectedCountry: String? = null
        private var currentServer: VpnServer? = null

        init {
            viewModelScope.launch {
                controller.state.collect { engine ->
                    updateState {
                        it.copy(
                            status = engine.status,
                            statusText = describe(engine.status, engine.errorMessage),
                        )
                    }
                }
            }
            viewModelScope.launch {
                val settings = settingsRepository.observeSettings().first()
                selectedCountry = settings.vpnCountryCode
                val cached = gateClient.cachedServers()
                applyServers(cached)
                if (cached.isEmpty()) {
                    runCatching { gateClient.fetchServers() }
                        .onSuccess { fetched -> applyServers(fetched) }
                } else {
                    launch {
                        runCatching { gateClient.fetchServers() }
                            .onSuccess { fetched -> applyServers(fetched) }
                    }
                }
                if (settings.vpnEnabled) startFlow()
            }
        }

        fun toggleVpn(enabled: Boolean) {
            if (!enabled) {
                stopVpn()
                return
            }
            viewModelScope.launch { startFlow() }
        }

        fun selectCountry(countryCode: String?) {
            selectedCountry = countryCode
            viewModelScope.launch {
                persistCountry(countryCode)
                if (controller.state.value.status == VpnStatus.CONNECTED) {
                    startFlow()
                } else {
                    updateState {
                        it.copy(
                            countryCode = countryCode,
                            countryName = countryNameFor(countryCode),
                        )
                    }
                }
            }
        }

        fun refreshServers() {
            viewModelScope.launch {
                updateState { it.copy(serversLoading = true) }
                runCatching { gateClient.fetchServers() }
                    .onSuccess { fetched -> applyServers(fetched) }
                    .onFailure { updateState { it.copy(serversLoading = false) } }
            }
        }

        fun onPermissionResult(granted: Boolean) {
            updateState { it.copy(permissionIntent = null) }
            val server = pendingServer
            pendingServer = null
            if (!granted) {
                viewModelScope.launch { persistEnabled(false) }
                updateState {
                    it.copy(status = VpnStatus.OFF, statusText = "تم رفض إذن الـ VPN")
                }
                return
            }
            if (server != null) controller.start(server)
        }

        private fun stopVpn() {
            pendingServer = null
            currentServer = null
            controller.stop()
            viewModelScope.launch { persistEnabled(false) }
            updateState { it.copy(status = VpnStatus.OFF, statusText = "متوقف") }
        }

        private suspend fun startFlow() {
            ensureServers()
            val server = VpnGateParser.selectServer(servers, selectedCountry)
            if (server == null) {
                updateState {
                    it.copy(status = VpnStatus.ERROR, statusText = "لا توجد سيرفرات متاحة")
                }
                return
            }
            currentServer = server
            persistEnabled(true)
            updateState {
                it.copy(
                    countryCode = server.countryCode,
                    countryName = server.countryName,
                    serverHost = server.hostName,
                )
            }
            val intent = controller.permissionIntent()
            if (intent != null) {
                pendingServer = server
                updateState { it.copy(permissionIntent = intent) }
                return
            }
            controller.start(server)
        }

        private suspend fun ensureServers() {
            if (servers.isNotEmpty()) return
            val cached = gateClient.cachedServers()
            if (cached.isNotEmpty()) {
                applyServers(cached)
                return
            }
            updateState { it.copy(serversLoading = true) }
            runCatching { gateClient.fetchServers() }
                .onSuccess { fetched -> applyServers(fetched) }
                .onFailure { updateState { it.copy(serversLoading = false) } }
        }

        private fun applyServers(fetched: List<VpnServer>) {
            servers = fetched
            updateState {
                it.copy(
                    countries = VpnGateParser.countryOptions(fetched),
                    countryName = countryNameFor(selectedCountry),
                    serversLoading = false,
                )
            }
        }

        private fun countryNameFor(code: String?): String? =
            code?.let { wanted ->
                servers
                    .firstOrNull { it.countryCode.equals(wanted, ignoreCase = true) }
                    ?.countryName
            }

        private fun describe(
            status: VpnStatus,
            error: String?,
        ): String =
            when (status) {
                VpnStatus.OFF -> "متوقف"
                VpnStatus.CONNECTING -> "جارٍ الاتصال…"
                VpnStatus.CONNECTED -> {
                    val country = currentServer?.countryName
                    if (country.isNullOrBlank()) "متصل" else "متصل — $country"
                }
                VpnStatus.ERROR -> error ?: "تعذّر الاتصال"
            }

        private fun updateState(transform: (VpnUiState) -> VpnUiState) {
            _uiState.update(transform)
        }

        private suspend fun persistEnabled(enabled: Boolean) {
            val current = settingsRepository.observeSettings().first()
            settingsRepository.update(current.copy(vpnEnabled = enabled))
        }

        private suspend fun persistCountry(code: String?) {
            val current = settingsRepository.observeSettings().first()
            settingsRepository.update(current.copy(vpnCountryCode = code))
        }
    }
