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
import com.alraad.feature.addons.AddonSettingsScreen
import com.alraad.feature.addons.AddonSettingsViewModel

/** One add-on's settings, written straight into that add-on's private storage. */
internal fun NavGraphBuilder.addonSettingsDestination(navController: NavHostController) {
    composable(
        route = Routes.ADDON_SETTINGS,
        arguments = listOf(navArgument(ADDON_ID_ARG) { type = NavType.StringType }),
    ) { entry ->
        val addonId = entry.arguments?.getString(ADDON_ID_ARG).orEmpty()
        val viewModel: AddonSettingsViewModel = hiltViewModel()
        val state by viewModel.state.collectAsState()
        LaunchedEffect(addonId) { viewModel.load(addonId) }
        AddonSettingsScreen(
            state = state,
            onBack = { navController.popBackStack() },
            onEdit = viewModel::edit,
            onSave = { viewModel.save(addonId) },
        )
    }
}
