package com.alraad.app.vpn

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Downloads the VPN Gate public server list and caches it on disk so the country
 * list is available instantly on the next launch (cache-then-refresh).
 */
@Singleton
class VpnGateClient
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        suspend fun fetchServers(): List<VpnServer> =
            withContext(Dispatchers.IO) {
                val csv = download(URL_LIST)
                val file = cacheFile()
                file.parentFile?.mkdirs()
                file.writeText(csv)
                VpnGateParser.parse(csv)
            }

        fun cachedServers(): List<VpnServer> {
            val file = cacheFile()
            if (!file.exists()) return emptyList()
            return runCatching { VpnGateParser.parse(file.readText()) }.getOrDefault(emptyList())
        }

        private fun download(url: String): String {
            val connection = URL(url).openConnection() as HttpURLConnection
            return try {
                connection.connectTimeout = CONNECT_TIMEOUT_MS
                connection.readTimeout = READ_TIMEOUT_MS
                connection.setRequestProperty("User-Agent", USER_AGENT)
                if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                    throw IOException("VPN Gate list HTTP ${connection.responseCode}")
                }
                connection.inputStream.bufferedReader().use { it.readText() }
            } finally {
                connection.disconnect()
            }
        }

        private fun cacheFile(): File = File(context.filesDir, CACHE_PATH)

        private companion object {
            const val URL_LIST = "https://www.vpngate.net/api/iphone/"
            const val CACHE_PATH = "vpn/vpngate-servers.csv"
            const val USER_AGENT = "AlRaad/0.1.0"
            const val CONNECT_TIMEOUT_MS = 15_000
            const val READ_TIMEOUT_MS = 30_000
        }
    }
