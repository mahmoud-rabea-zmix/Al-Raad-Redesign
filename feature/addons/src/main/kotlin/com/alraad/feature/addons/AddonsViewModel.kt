package com.alraad.feature.addons

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alraad.core.addon.AddonCatalogEntry
import com.alraad.core.addon.AddonFunction
import com.alraad.core.addon.AddonIds
import com.alraad.core.addon.AddonInstallResult
import com.alraad.core.addon.AddonInstaller
import com.alraad.core.addon.AddonKeyValueStore
import com.alraad.core.addon.AddonKind
import com.alraad.core.addon.AddonManifest
import com.alraad.core.addon.AddonManifestError
import com.alraad.core.addon.AddonManifestParser
import com.alraad.core.addon.AddonManifestResult
import com.alraad.core.addon.AddonRepositoryRecord
import com.alraad.core.addon.AddonRunResult
import com.alraad.core.addon.AddonRuntime
import com.alraad.core.addon.AddonVersions
import com.alraad.core.addon.AddonsRepository
import com.alraad.core.addon.InstalledAddon
import com.alraad.core.addon.ScopedAddonStorage
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** One catalog entry as the list shows it: the entry, and what is installed of it. */
data class AddonRow(
    val entry: AddonCatalogEntry,
    val repositoryUrl: String,
    val installed: InstalledAddon?,
    val updateAvailable: Boolean,
)

/** One repository with the add-ons it carries. */
data class AddonSection(
    val record: AddonRepositoryRecord,
    val rows: List<AddonRow>,
)

data class AddonsUiState(
    val loading: Boolean = true,
    val busy: Boolean = false,
    val sections: List<AddonSection> = emptyList(),
    val message: String? = null,
    val runs: Map<String, String> = emptyMap(),
)

/** Repositories, the add-ons they carry, and what is installed from them. */
@Suppress("TooManyFunctions")
@HiltViewModel
class AddonsViewModel
    @Inject
    constructor(
        private val repository: AddonsRepository,
        private val client: AddonRepositoryClient,
        private val installer: AddonInstaller,
        private val runtime: AddonRuntime,
        private val storage: AddonKeyValueStore,
    ) : ViewModel() {
        private val busy = MutableStateFlow(false)
        private val message = MutableStateFlow<String?>(null)
        private val runs = MutableStateFlow<Map<String, String>>(emptyMap())

        val state: StateFlow<AddonsUiState> =
            combine(
                repository.observeRepositories(),
                repository.observeAddons(),
                busy,
                message,
                runs,
            ) { repositories, addons, isBusy, currentMessage, currentRuns ->
                AddonsUiState(
                    loading = false,
                    busy = isBusy,
                    sections = repositories.map { record -> section(record, addons) },
                    message = currentMessage,
                    runs = currentRuns,
                )
            }.stateIn(viewModelScope, SharingStarted.Eagerly, AddonsUiState())

        fun clearMessage() {
            message.value = null
        }

        fun addRepository(url: String) {
            val trimmed = url.trim()
            if (trimmed.isEmpty()) return
            viewModelScope.launch {
                busy.value = true
                val manifest = client.fetchRepository(trimmed).getOrElse {
                    message.value = "المستودع مش راضي يتحمّل: ${it.message}"
                    busy.value = false
                    return@launch
                }
                val catalog = client.fetchCatalog(manifest)
                repository.saveRepository(
                    AddonRepositoryRecord(
                        url = trimmed,
                        name = manifest.name,
                        description = manifest.description,
                        iconUrl = manifest.iconUrl,
                        catalog = catalog,
                        addedAt = System.currentTimeMillis(),
                        lastFetchedAt = System.currentTimeMillis(),
                    ),
                )
                val supported = catalog.count { entry -> entry.kind == AddonKind.JS }
                message.value = "تمت إضافة ${manifest.name}: $supported إضافة مدعومة"
                busy.value = false
            }
        }

        fun refresh(url: String? = null) {
            viewModelScope.launch {
                busy.value = true
                val targets = repository.observeRepositories().first().filter { url == null || it.url == url }
                targets.forEach { record -> refreshOne(record) }
                busy.value = false
            }
        }

        fun install(
            entry: AddonCatalogEntry,
            repositoryUrl: String,
        ) {
            viewModelScope.launch {
                busy.value = true
                message.value = installEntry(entry, repositoryUrl, existing = null)
                busy.value = false
            }
        }

        fun update(addon: InstalledAddon) {
            viewModelScope.launch {
                busy.value = true
                val entry = catalogEntryOf(addon)
                message.value =
                    if (entry == null) {
                        "الإضافة مش موجودة في المستودع بعد التحديث"
                    } else {
                        installEntry(entry, addon.repositoryUrl, existing = addon)
                    }
                busy.value = false
            }
        }

        fun toggle(addon: InstalledAddon) {
            viewModelScope.launch { repository.setEnabled(addon.id, !addon.enabled) }
        }

        fun deleteAddon(addon: InstalledAddon) {
            viewModelScope.launch {
                installer.remove(addon.id)
                ScopedAddonStorage(storage, addon.id).clear()
                repository.deleteAddon(addon.id)
                message.value = "تم حذف ${addon.name}"
            }
        }

        fun deleteRepository(record: AddonRepositoryRecord) {
            viewModelScope.launch {
                repository.observeAddons().first().filter { it.repositoryUrl == record.url }.forEach { addon ->
                    installer.remove(addon.id)
                    ScopedAddonStorage(storage, addon.id).clear()
                }
                repository.deleteAddonsOfRepository(record.url)
                repository.deleteRepository(record.url)
                message.value = "تم حذف ${record.name}"
            }
        }

        fun testRun(
            addon: InstalledAddon,
            query: String,
        ) {
            viewModelScope.launch {
                busy.value = true
                runs.value = runs.value + (addon.id to describe(runtime.run(addon, AddonFunction.SEARCH, query)))
                busy.value = false
            }
        }

        private suspend fun refreshOne(record: AddonRepositoryRecord) {
            val manifest = client.fetchRepository(record.url).getOrNull()
            if (manifest == null) {
                repository.saveRepository(record.copy(lastError = "تعذّر تحديث المستودع"))
                return
            }
            repository.saveRepository(
                record.copy(
                    name = manifest.name,
                    description = manifest.description,
                    iconUrl = manifest.iconUrl,
                    catalog = client.fetchCatalog(manifest),
                    lastFetchedAt = System.currentTimeMillis(),
                    lastError = null,
                ),
            )
        }

        private suspend fun installEntry(
            entry: AddonCatalogEntry,
            repositoryUrl: String,
            existing: InstalledAddon?,
        ): String {
            val bytes = client.fetchAddonBytes(entry.url).getOrElse {
                return "تعذّر تحميل الإضافة: ${it.message}"
            }
            val manifest = AddonManifestParser.parse(bytes.toString(Charsets.UTF_8))
            return when (manifest) {
                is AddonManifestResult.Invalid -> manifestMessage(manifest.error)
                is AddonManifestResult.Valid ->
                    saveInstall(
                        entry = entry,
                        repositoryUrl = repositoryUrl,
                        existing = existing,
                        manifest = manifest.manifest,
                        bytes = bytes,
                    )
            }
        }

        private suspend fun saveInstall(
            entry: AddonCatalogEntry,
            repositoryUrl: String,
            existing: InstalledAddon?,
            manifest: AddonManifest,
            bytes: ByteArray,
        ): String {
            val id = existing?.id ?: AddonIds.of(repositoryUrl, entry.internalName ?: entry.name)
            return when (val installed = installer.install(id, bytes, entry.fileHash)) {
                is AddonInstallResult.HashMismatch -> "الملف مش مطابق للهاش اللي في المستودع، اترفض"
                is AddonInstallResult.Failed -> "تعذّر تركيب الإضافة: ${installed.reason}"
                is AddonInstallResult.Installed -> saveInstalled(entry, repositoryUrl, existing, manifest, id, installed.path)
            }
        }

        private suspend fun saveInstalled(
            entry: AddonCatalogEntry,
            repositoryUrl: String,
            existing: InstalledAddon?,
            manifest: AddonManifest,
            id: String,
            path: String,
        ): String {
            repository.saveAddon(
                InstalledAddon(
                    id = id,
                    repositoryUrl = repositoryUrl,
                    name = manifest.name,
                    internalName = entry.internalName ?: entry.name,
                    version = manifest.version,
                    enabled = existing?.enabled ?: true,
                    hosts = manifest.hosts,
                    filePath = path,
                    iconUrl = entry.iconUrl,
                    description = entry.description,
                    tvTypes = manifest.tvTypes,
                    installedAt = existing?.installedAt ?: System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis(),
                ),
            )
            return if (existing == null) {
                "تم تركيب ${manifest.name}"
            } else {
                "تم تحديث ${manifest.name} للإصدار ${manifest.version}"
            }
        }

        private suspend fun catalogEntryOf(addon: InstalledAddon): AddonCatalogEntry? =
            repository
                .observeRepositories()
                .first()
                .firstOrNull { it.url == addon.repositoryUrl }
                ?.catalog
                ?.firstOrNull { (it.internalName ?: it.name) == addon.internalName }

    }

    private fun section(
        record: AddonRepositoryRecord,
        addons: List<InstalledAddon>,
    ): AddonSection =
        AddonSection(
            record = record,
            rows =
                record.catalog
                    .filter { it.kind == AddonKind.JS }
                    .map { entry -> row(record.url, entry, addons) },
        )

    private fun row(
        repositoryUrl: String,
        entry: AddonCatalogEntry,
        addons: List<InstalledAddon>,
    ): AddonRow {
        val internalName = entry.internalName ?: entry.name
        val installed = addons.firstOrNull { it.repositoryUrl == repositoryUrl && it.internalName == internalName }
        return AddonRow(
            entry = entry,
            repositoryUrl = repositoryUrl,
            installed = installed,
            updateAvailable = installed != null && AddonVersions.isNewer(entry.version, installed.version),
        )
    }

    private fun describe(result: AddonRunResult): String =
        when (result) {
            is AddonRunResult.Failure -> result.message
            is AddonRunResult.Payload -> result.json
            is AddonRunResult.Items ->
                if (result.items.isEmpty()) {
                    "الإضافة ردّت بقائمة فاضية"
                } else {
                    result.items.joinToString("\n") { item -> "${item.title}: ${item.url}" }
                }
        }

    private fun manifestMessage(error: AddonManifestError): String =
        when (error) {
            AddonManifestError.NO_HEADER -> "الملف مش إضافة الرعد: مفيش هيدر AlRaadAddon"
            AddonManifestError.NO_NAME -> "الهيدر مفيهوش اسم للإضافة"
            AddonManifestError.BAD_VERSION -> "الهيدر فيه رقم إصدار غلط"
            AddonManifestError.NO_HOSTS -> "الهيدر مفيهوش المواقع اللي الإضافة بتكلمها"
        }
