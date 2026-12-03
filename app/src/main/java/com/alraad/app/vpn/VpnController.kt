package com.alraad.app.vpn

import android.content.Context
import android.content.Intent
import android.net.VpnService
import com.tim.basevpn.connection.VpnServiceConnection
import com.tim.basevpn.state.ConnectionState
import com.tim.openvpn.OpenVPNConfigParser
import com.tim.openvpn.service.OpenVPNService
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Owns the OpenVPN engine (io.github.tim06:openvpn, OpenVPN3) and the tunnel state.
 *
 * Start path (from the library's own sources, 1.1.3): the service is started with
 * its config intent via [OpenVPNService.startService]; this object only binds to
 * the running service to receive state through [VpnServiceConnection]. The
 * engine runs in its own `:openvpn` process and routes device traffic through a
 * VpnService tun, so WebView browsing and ExoPlayer playback both go through the
 * tunnel with no changes to the browser or player code.
 */
@Singleton
class VpnController
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val scope: CoroutineScope,
    ) {
        private val _state = MutableStateFlow(VpnEngineState())
        val state: StateFlow<VpnEngineState> = _state.asStateFlow()

        private var connection: VpnServiceConnection? = null
        private var stoppingByUser = false

        /** System VPN-permission intent, or null when permission is already granted. */
        fun permissionIntent(): Intent? = VpnService.prepare(context)

        fun start(server: VpnServer) {
            stop()
            val configText = server.decodedConfig()
            if (configText.isNullOrBlank()) {
                fail("تعذّر قراءة إعدادات السيرفر")
                return
            }
            stoppingByUser = false
            setState(VpnStatus.CONNECTING)
            runCatching {
                val parsed = OpenVPNConfigParser.parse(configText)
                OpenVPNService.startService(context, parsed, null)
                connection = newConnection()
                connection?.attachListener()
            }.onFailure { error ->
                fail(error.message ?: "تعذّر بدء الـ VPN")
            }
        }

        fun stop() {
            stoppingByUser = true
            runCatching { OpenVPNService.stopService(context) }
            val current = connection
            connection = null
            current?.stopServiceIfNeed(true)
            setState(VpnStatus.OFF)
        }

        private fun newConnection(): VpnServiceConnection =
            object : VpnServiceConnection(
                context,
                OpenVPNService::class.java,
                { state -> onEngineState(state) },
                scope,
            ) {}

        private fun onEngineState(state: ConnectionState) {
            when (state) {
                ConnectionState.CONNECTED -> setState(VpnStatus.CONNECTED)
                ConnectionState.CONNECTING,
                ConnectionState.READYFORCONNECT,
                -> setState(VpnStatus.CONNECTING)
                ConnectionState.DISCONNECTING -> {
                    if (_state.value.status == VpnStatus.CONNECTED) {
                        setState(VpnStatus.CONNECTING)
                    }
                }
                ConnectionState.DISCONNECTED -> {
                    if (!stoppingByUser) fail("انقطع الاتصال بالسيرفر")
                }
                ConnectionState.PERMISSION_NOT_GRANTED -> fail("إذن الـ VPN غير ممنوح")
                ConnectionState.IDLE -> {
                    if (!stoppingByUser) setState(VpnStatus.OFF)
                }
            }
        }

        private fun setState(
            status: VpnStatus,
            error: String? = null,
        ) {
            _state.value = VpnEngineState(status, error)
        }

        private fun fail(message: String) {
            val current = connection
            connection = null
            current?.stopServiceIfNeed(true)
            setState(VpnStatus.ERROR, message)
        }
    }
