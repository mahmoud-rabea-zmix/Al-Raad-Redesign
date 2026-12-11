package com.alraad.feature.addons

import com.alraad.core.addon.AddonChallengeSolver
import com.alraad.core.addon.AddonCookieJar
import com.alraad.core.addon.AddonHttp
import com.alraad.core.addon.AddonRuntime
import dagger.Binds
import dagger.Module
import dagger.Provides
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

    /** The browser's own cookie store, so an add-on reads and writes the same session the user has. */
    @Binds
    @Singleton
    abstract fun bindAddonCookieJar(impl: WebViewAddonCookies): AddonCookieJar

    @Binds
    @Singleton
    abstract fun bindAddonChallengeSolver(impl: WebViewChallengeSolver): AddonChallengeSolver

    companion object {
        @Provides
        @Singleton
        fun provideAddonHttp(cookies: AddonCookieJar): AddonHttp = AddonHttp(cookieJar = cookies)
    }
}
