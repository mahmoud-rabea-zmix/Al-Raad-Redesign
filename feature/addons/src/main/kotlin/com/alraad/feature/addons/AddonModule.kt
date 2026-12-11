package com.alraad.feature.addons

import com.alraad.core.addon.AddonRuntime
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Wires the hidden-WebView engine in as the app's add-on runtime. */
@Module
@InstallIn(SingletonComponent::class)
abstract class AddonModule {
    @Binds
    @Singleton
    abstract fun bindAddonRuntime(impl: AddonWebViewRuntime): AddonRuntime
}
