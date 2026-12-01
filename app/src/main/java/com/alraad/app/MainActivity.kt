package com.alraad.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.navigation.compose.rememberNavController
import com.alraad.app.navigation.AlRaadNavHost
import com.alraad.ui.theme.AlRaadTheme
import dagger.hilt.android.AndroidEntryPoint

/** Single-activity entry point: Hilt injection, redesigned AlRaadTheme (RTL-first), navigation host. */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            // RTL-first: Arabic = Rtl, English = Ltr. The redesigned Settings
            // screen flips this instantly; it lives in memory for the session.
            var isArabic by rememberSaveable { mutableStateOf(true) }
            CompositionLocalProvider(
                LocalLayoutDirection provides if (isArabic) LayoutDirection.Rtl else LayoutDirection.Ltr,
            ) {
                AlRaadTheme(darkTheme = true) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background,
                    ) {
                        AlRaadNavHost(
                            navController = rememberNavController(),
                            isArabic = isArabic,
                            onToggleLanguage = { isArabic = it },
                        )
                    }
                }
            }
        }
    }
}
