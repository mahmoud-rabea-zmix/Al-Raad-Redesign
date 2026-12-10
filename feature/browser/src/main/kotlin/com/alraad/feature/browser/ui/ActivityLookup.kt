package com.alraad.feature.browser.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper

/**
 * The Activity behind a Compose context. A context wrapper chain is walked
 * because the screen may sit under a themed wrapper. Null when the surface is
 * hosted without an Activity (previews, some tests): fullscreen support then
 * simply reports that it cannot show anything.
 */
internal tailrec fun Context.findActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
