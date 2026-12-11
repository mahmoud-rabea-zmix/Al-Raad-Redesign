package com.alraad.feature.addons

import com.alraad.core.addon.InstalledAddon

/** What the add-ons screen can do, so the screen itself stays a pure function of its state. */
data class AddonsActions(
    val addRepository: (String) -> Unit = {},
    val refresh: (String?) -> Unit = {},
    val install: (AddonRow) -> Unit = {},
    val update: (InstalledAddon) -> Unit = {},
    val toggle: (InstalledAddon) -> Unit = {},
    val deleteAddon: (InstalledAddon) -> Unit = {},
    val deleteRepository: (AddonSection) -> Unit = {},
    val testRun: (InstalledAddon, String) -> Unit = { _, _ -> },
    val openSettings: (InstalledAddon) -> Unit = {},
)
