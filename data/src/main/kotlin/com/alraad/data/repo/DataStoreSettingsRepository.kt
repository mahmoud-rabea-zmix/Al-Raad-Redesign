package com.alraad.data.repo

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.alraad.core.common.contracts.AppSettings
import com.alraad.core.common.contracts.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsStore by preferencesDataStore(name = "settings")

@Singleton
class DataStoreSettingsRepository
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : SettingsRepository {
        private val adBlock = booleanPreferencesKey("ad_block_enabled")
        private val javaScript = booleanPreferencesKey("javascript_enabled")
        private val mixedContent = booleanPreferencesKey("mixed_content_allowed")
        private val homepage = stringPreferencesKey("homepage_url")
        private val userAgentMode = stringPreferencesKey("user_agent_mode")
        private val defaultPlaybackSpeed = floatPreferencesKey("default_playback_speed")
        private val subtitlesEnabled = booleanPreferencesKey("subtitles_enabled")
        private val preferredQuality = intPreferencesKey("preferred_quality")
        private val isArabic = booleanPreferencesKey("is_arabic")
        private val vpnEnabled = booleanPreferencesKey("vpn_enabled")
        private val vpnCountryCode = stringPreferencesKey("vpn_country_code")

        override fun observeSettings(): Flow<AppSettings> =
            context.settingsStore.data.map { prefs ->
                val defaults = AppSettings()
                AppSettings(
                    adBlockEnabled = prefs[adBlock] ?: defaults.adBlockEnabled,
                    javaScriptEnabled = prefs[javaScript] ?: defaults.javaScriptEnabled,
                    mixedContentAllowed = prefs[mixedContent] ?: defaults.mixedContentAllowed,
                    homepageUrl = prefs[homepage] ?: defaults.homepageUrl,
                    userAgentMode = prefs[userAgentMode] ?: defaults.userAgentMode,
                    defaultPlaybackSpeed = prefs[defaultPlaybackSpeed] ?: defaults.defaultPlaybackSpeed,
                    subtitlesEnabled = prefs[subtitlesEnabled] ?: defaults.subtitlesEnabled,
                    preferredQuality = prefs[preferredQuality],
                    isArabic = prefs[isArabic] ?: defaults.isArabic,
                    vpnEnabled = prefs[vpnEnabled] ?: defaults.vpnEnabled,
                    vpnCountryCode = prefs[vpnCountryCode],
                )
            }

        override suspend fun update(settings: AppSettings) {
            context.settingsStore.edit { prefs ->
                prefs[adBlock] = settings.adBlockEnabled
                prefs[javaScript] = settings.javaScriptEnabled
                prefs[mixedContent] = settings.mixedContentAllowed
                prefs[homepage] = settings.homepageUrl
                prefs[userAgentMode] = settings.userAgentMode
                prefs[defaultPlaybackSpeed] = settings.defaultPlaybackSpeed
                prefs[subtitlesEnabled] = settings.subtitlesEnabled
                val quality = settings.preferredQuality
                if (quality != null) {
                    prefs[preferredQuality] = quality
                } else {
                    prefs.remove(preferredQuality)
                }
                prefs[isArabic] = settings.isArabic
                prefs[vpnEnabled] = settings.vpnEnabled
                val country = settings.vpnCountryCode
                if (country != null) {
                    prefs[vpnCountryCode] = country
                } else {
                    prefs.remove(vpnCountryCode)
                }
            }
        }
    }
