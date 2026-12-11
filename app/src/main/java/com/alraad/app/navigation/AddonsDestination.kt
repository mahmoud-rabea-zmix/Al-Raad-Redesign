package com.alraad.app.navigation

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import com.alraad.feature.addons.AddonsActions
import com.alraad.feature.addons.AddonsScreen
import com.alraad.feature.addons.AddonsViewModel

/** The add-ons screen: repositories the user adds, and the add-ons installed from them. */
internal fun NavGraphBuilder.addonsDestination(navController: NavHostController) {
    composable(Routes.ADDONS) {
        val addonsViewModel: AddonsViewModel = hiltViewModel()
        val addonsState by addonsViewModel.state.collectAsState()
        AddonsScreen(
            state = addonsState,
            actions =
                AddonsActions(
                    addRepository = addonsViewModel::addRepository,
                    refresh = addonsViewModel::refresh,
                    install = { row -> addonsViewModel.install(row.entry, row.repositoryUrl) },
                    update = addonsViewModel::update,
                    toggle = addonsViewModel::toggle,
                    deleteAddon = addonsViewModel::deleteAddon,
                    deleteRepository = { section -> addonsViewModel.deleteRepository(section.record) },
                    testRun = addonsViewModel::testRun,
                    openSettings = { addon -> navController.navigate(Routes.addonSettings(addon.id)) },
                ),
        )
    }
}
