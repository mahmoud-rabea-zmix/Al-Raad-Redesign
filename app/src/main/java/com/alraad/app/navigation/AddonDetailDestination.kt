package com.alraad.app.navigation

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.alraad.core.addon.AddonBrowse
import com.alraad.core.addon.AddonStreamLink
import com.alraad.core.common.contracts.PlaybackRequest
import com.alraad.core.common.contracts.StreamFormat
import com.alraad.core.common.contracts.StreamSource
import com.alraad.core.common.contracts.StreamUrl
import com.alraad.feature.addons.AddonDetailScreen
import com.alraad.feature.addons.AddonDetailViewModel
import com.alraad.feature.player.ui.PlayerViewModel

/** One add-on item's page, and the play button that hands a resolved link to the player. */
internal fun NavGraphBuilder.addonDetailDestination(navController: NavHostController) {
    composable(
        route = Routes.ADDON_DETAIL,
        arguments =
            listOf(
                navArgument(ADDON_ID_ARG) { type = NavType.StringType },
                navArgument(ADDON_ITEM_ARG) { type = NavType.StringType },
            ),
    ) { entry ->
        val addonId = entry.arguments?.getString(ADDON_ID_ARG).orEmpty()
        val url = entry.arguments?.getString(ADDON_ITEM_ARG).orEmpty()
        val viewModel: AddonDetailViewModel = hiltViewModel()
        val playerViewModel: PlayerViewModel = hiltViewModel()
        val state by viewModel.state.collectAsState()
        LaunchedEffect(addonId, url) { viewModel.load(addonId, url) }
        AddonDetailScreen(
            state = state,
            onBack = { navController.popBackStack() },
            onRetry = { viewModel.retry(addonId, url) },
            onPlay = { episodeUrl ->
                viewModel.play(addonId, url, episodeUrl) { links ->
                    // Every link the add-on returned goes to the player, so a dead source can be
                    // switched away from without leaving the screen.
                    playerViewModel.controller.play(playbackRequestOf(links))
                    navController.navigate(Routes.PLAYER)
                }
            },
        )
    }
}

private fun playbackRequestOf(links: List<AddonStreamLink>): PlaybackRequest =
    PlaybackRequest(
        sources =
            links.map { link ->
                StreamUrl(
                    url = link.url,
                    format = formatOf(link),
                    source = StreamSource.REMOTE,
                    headers = link.headers,
                )
            },
    )

private fun formatOf(link: AddonStreamLink): StreamFormat =
    when (AddonBrowse.formatOf(link.url, link.format)) {
        "hls" -> StreamFormat.HLS
        "dash" -> StreamFormat.DASH
        "mp4" -> StreamFormat.MP4
        "webm" -> StreamFormat.WEBM
        "mkv" -> StreamFormat.MKV
        else -> StreamFormat.UNKNOWN
    }
