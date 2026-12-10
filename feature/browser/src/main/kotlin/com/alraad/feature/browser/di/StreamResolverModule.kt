package com.alraad.feature.browser.di

import com.alraad.core.common.contracts.StreamResolver
import com.alraad.feature.browser.resolver.WebViewStreamResolver
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Binds the background stream re-resolver used by the Library refresh button. */
@Module
@InstallIn(SingletonComponent::class)
abstract class StreamResolverModule {
    @Binds
    @Singleton
    abstract fun bindStreamResolver(impl: WebViewStreamResolver): StreamResolver
}
