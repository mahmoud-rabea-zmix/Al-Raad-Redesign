package com.alraad.feature.library

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.alraad.core.adblocker.impl.AdblockExceptions
import com.alraad.core.adblocker.impl.BraveAdBlocker
import com.alraad.core.common.contracts.DiagnosticsLogger
import com.alraad.core.common.contracts.SettingsRepository

/** Application context plus a real (uninitialized) Brave engine for diagnostics tests. */
internal fun testBlocklistDeps(
    settings: SettingsRepository,
    logger: DiagnosticsLogger,
): Pair<Context, BraveAdBlocker> {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val adBlocker = BraveAdBlocker(context, logger, settings, AdblockExceptions(context))
    return context to adBlocker
}
