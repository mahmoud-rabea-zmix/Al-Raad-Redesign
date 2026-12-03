package com.alraad.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.lifecycleScope
import androidx.navigation.compose.rememberNavController
import com.alraad.app.navigation.AlRaadNavHost
import com.alraad.core.common.contracts.AppSettings
import com.alraad.core.common.contracts.SettingsRepository
import com.alraad.ui.theme.AlRaadTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Single-activity entry point: Hilt injection, redesigned AlRaadTheme (RTL-first), navigation host. */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject
    lateinit var settingsRepository: SettingsRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            // RTL-first: Arabic = Rtl, English = Ltr. The language is persisted in
            // DataStore (AppSettings.isArabic) and survives process death.
            val settings by settingsRepository.observeSettings().collectAsState(initial = AppSettings())
            val isArabic = settings.isArabic
            CompositionLocalProvider(
                LocalLayoutDirection provides if (isArabic) LayoutDirection.Rtl else LayoutDirection.Ltr,
            ) {
                AlRaadTheme {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background,
                    ) {
                        AlRaadNavHost(
                            navController = rememberNavController(),
                            isArabic = isArabic,
                            onToggleLanguage = { arabic ->
                                lifecycleScope.launch {
                                    val current = settingsRepository.observeSettings().first()
                                    settingsRepository.update(current.copy(isArabic = arabic))
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}
