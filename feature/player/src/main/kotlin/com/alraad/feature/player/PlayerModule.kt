package com.alraad.feature.player

import com.alraad.core.common.contracts.PlayerController
import com.alraad.feature.player.impl.GoogleSubtitleTranslator
import com.alraad.feature.player.impl.HttpSubtitleFetcher
import com.alraad.feature.player.impl.Media3PlayerController
import com.alraad.feature.player.impl.SubtitleFetcher
import com.alraad.feature.player.impl.SubtitleTranslator
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * Media3 player controller (full stream.headers) and RTL player screen.
 * Implemented in Issue #8 (Wave 2); module created in Issue #1.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class PlayerModule {
    @Binds abstract fun bindPlayerController(impl: Media3PlayerController): PlayerController

    /** Arabic subtitles: the keyless translation route and the subtitle file reader. */
    @Binds abstract fun bindSubtitleTranslator(impl: GoogleSubtitleTranslator): SubtitleTranslator

    @Binds abstract fun bindSubtitleFetcher(impl: HttpSubtitleFetcher): SubtitleFetcher
}
