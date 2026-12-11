package com.alraad.feature.addons

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alraad.core.addon.AddonInstaller
import com.alraad.core.addon.AddonKeyValueStore
import com.alraad.core.addon.AddonManifestParser
import com.alraad.core.addon.AddonManifestResult
import com.alraad.core.addon.AddonSetting
import com.alraad.core.addon.AddonsRepository
import com.alraad.core.addon.ScopedAddonStorage
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** One field on the settings screen, with the value the add-on already has. */
data class AddonSettingsField(
    val key: String,
    val label: String,
    val type: String,
    val value: String,
) {
    val secret: Boolean get() = type.equals(AddonSetting.TYPE_PASSWORD, ignoreCase = true)
}

data class AddonSettingsState(
    val loading: Boolean = true,
    val addonName: String = "",
    val fields: List<AddonSettingsField> = emptyList(),
    val message: String? = null,
    val saved: Boolean = false,
)

/**
 * The settings screen for one add-on: it reads the fields the add-on declared in its own header and
 * keeps the values in that add-on's private storage. Nothing here goes anywhere else.
 */
@HiltViewModel
class AddonSettingsViewModel
    @Inject
    constructor(
        private val repository: AddonsRepository,
        private val installer: AddonInstaller,
        private val storage: AddonKeyValueStore,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(AddonSettingsState())
        val state: StateFlow<AddonSettingsState> = mutableState

        private var loadedFor: String? = null

        fun load(addonId: String) {
            if (loadedFor == addonId) return
            loadedFor = addonId
            mutableState.value = AddonSettingsState(loading = true)
            viewModelScope.launch {
                val addon = repository.addonById(addonId)
                if (addon == null) {
                    mutableState.value = AddonSettingsState(loading = false, message = "الإضافة مش متثبتة")
                    return@launch
                }
                val manifest = installer.read(addon.id)?.let { AddonManifestParser.parse(it) }
                val declared = (manifest as? AddonManifestResult.Valid)?.manifest?.settings.orEmpty()
                val scoped = ScopedAddonStorage(storage, addon.id)
                mutableState.value =
                    AddonSettingsState(
                        loading = false,
                        addonName = addon.name,
                        fields =
                            declared.map { setting ->
                                AddonSettingsField(
                                    key = setting.key,
                                    label = setting.label,
                                    type = setting.type,
                                    value = scoped.get(setting.key) ?: setting.default,
                                )
                            },
                        message = if (declared.isEmpty()) "الإضافة دي مش بتطلب أي إعدادات" else null,
                    )
            }
        }

        fun edit(
            key: String,
            value: String,
        ) {
            mutableState.value =
                mutableState.value.copy(
                    fields = mutableState.value.fields.map { field -> if (field.key == key) field.copy(value = value) else field },
                    saved = false,
                )
        }

        fun save(addonId: String) {
            viewModelScope.launch {
                val addon = repository.addonById(addonId) ?: return@launch
                val scoped = ScopedAddonStorage(storage, addon.id)
                mutableState.value.fields.forEach { field ->
                    // An emptied field is removed, so the add-on sees "not set" rather than "".
                    if (field.value.isBlank()) scoped.remove(field.key) else scoped.set(field.key, field.value)
                }
                mutableState.value = mutableState.value.copy(saved = true, message = "تم الحفظ على الجهاز")
            }
        }
    }
