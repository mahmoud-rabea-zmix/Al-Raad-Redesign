package com.alraad.core.adblocker.impl

import android.content.Context
import com.alraad.core.common.contracts.AdBlocker
import com.alraad.core.common.contracts.DiagCategory
import com.alraad.core.common.contracts.DiagLevel
import com.alraad.core.common.contracts.DiagnosticsLogger
import com.alraad.core.common.contracts.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.net.URI
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantReadWriteLock
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.concurrent.read
import kotlin.concurrent.write
import kotlinx.coroutines.flow.first
import org.mlm.adblock.AdblockEngine
import org.mlm.adblock.BlockDecision

/** Why the Brave rule engine is or is not active. */
enum class EngineStatus {
    NOT_BUILT,
    READY,
    NATIVE_UNAVAILABLE,

    /** A rebuild failed; the last-known-good engine (if any) keeps serving, otherwise nothing is blocked. */
    BUILD_FAILED,
}

/** A loaded Brave engine: answers network blocking checks. Replaced by a fake in tests (the real one needs the native .so). */
internal interface BraveEngineHandle {
    fun check(
        url: String,
        sourceUrl: String,
        type: String,
    ): BlockDecision

    fun close()
}

/** The real handle over the JNI Brave engine (libadblock_ffi.so, Brave adblock-rust, MPL-2.0). */
internal class RealBraveEngineHandle private constructor(
    private val engine: AdblockEngine,
) : BraveEngineHandle {
    override fun check(
        url: String,
        sourceUrl: String,
        type: String,
    ): BlockDecision = engine.checkNetworkRequest(url, sourceUrl, type)

    override fun close() = engine.close()

    companion object {
        /**
         * Builds an engine from combined rules + resources. Throws
         * [UnsatisfiedLinkError] when libadblock_ffi.so cannot load and
         * [IllegalStateException] when the lists or resources are rejected.
         */
        fun create(
            rules: String,
            resources: String,
        ): RealBraveEngineHandle {
            val engine = AdblockEngine.create()
            try {
                check(engine.loadResources(resources)) { "Brave resources could not be loaded" }
                check(engine.loadFilterList(rules)) { "Brave filter lists could not be loaded" }
            } catch (error: Throwable) {
                engine.close()
                throw error
            }
            return RealBraveEngineHandle(engine)
        }
    }
}

/**
 * The ad blocker, on the Brave engine (libadblock_ffi.so) fed with the eight
 * bundled filter lists from [BraveFilterLists]. The check is synchronous:
 * the engine answers from memory under a read lock, so a page load never
 * waits on a coroutine hop per request — the failure that made the old
 * suspending blocker slow on request-heavy pages. When the engine is not
 * ready yet (still building at startup) requests are allowed through,
 * exactly like the FLASH TV integration this is adapted from; the build
 * happens once at app start from bundled assets, so the window is short.
 * Honors the persisted adBlockEnabled setting and per-site exceptions.
 * Cosmetic hiding stays the Kotlin-side [CosmeticRules] CSS; the native
 * engine only answers network checks.
 */
@Singleton
class BraveAdBlocker
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val logger: DiagnosticsLogger,
        private val settings: SettingsRepository,
        private val exceptions: AdblockExceptions,
    ) : AdBlocker {
        private val executor = Executors.newSingleThreadExecutor()
        private val lock = ReentrantReadWriteLock()
        private val initStarted = AtomicBoolean(false)

        @Volatile private var engine: BraveEngineHandle? = null

        @Volatile private var ready = false

        /** Why the rule engine is or is not active; shown in Settings diagnostics. */
        @Volatile var engineStatus: EngineStatus = EngineStatus.NOT_BUILT
            private set

        @Volatile private var lastError: String? = null

        fun lastError(): String? = lastError

        /** Test seam: engine construction (the real one needs the native library). */
        internal var engineFactory: (rules: String, resources: String) -> BraveEngineHandle =
            RealBraveEngineHandle::create

        internal var clock: () -> Long = System::currentTimeMillis

        @Volatile private var enabledCache: Pair<Long, Boolean>? = null

        private suspend fun blockingEnabled(): Boolean {
            val now = clock()
            enabledCache?.let { if (now - it.first < 2_000) return it.second }
            val value = runCatching { settings.observeSettings().first().adBlockEnabled }.getOrDefault(true)
            enabledCache = now to value
            return value
        }

        /**
         * Builds the engine ahead of the first page load on a background
         * thread. Does nothing while blocking is off, so a disabled blocker
         * never holds the engine in memory. Safe to call repeatedly.
         */
        suspend fun warmUp() {
            if (blockingEnabled()) initializeAsync()
        }

        fun initializeAsync() {
            val app = context.applicationContext
            if (ready) return
            if (!initStarted.compareAndSet(false, true)) return
            executor.execute {
                try {
                    install(app)
                    lastError = null
                } catch (error: UnsatisfiedLinkError) {
                    ready = false
                    engineStatus = EngineStatus.NATIVE_UNAVAILABLE
                    lastError = error.message ?: "native library missing"
                    logger.log(DiagCategory.ADBLOCK, DiagLevel.WARN, "Brave native engine unavailable", emptyMap())
                } catch (error: Throwable) {
                    ready = false
                    engineStatus = EngineStatus.BUILD_FAILED
                    lastError = error.message ?: error.javaClass.simpleName
                    logger.log(DiagCategory.ADBLOCK, DiagLevel.WARN, "Brave engine build failed", mapOf("error" to (lastError ?: "")))
                } finally {
                    initStarted.set(false)
                }
            }
        }

        private fun install(app: Context) {
            val resources =
                app.assets.open("adblock/resources.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
            val rules = BraveFilterLists.buildCombinedRules(app)
            val started = System.currentTimeMillis()
            val next = engineFactory(rules, resources)
            var previous: BraveEngineHandle? = null
            lock.write {
                previous = engine
                engine = next
                ready = true
                engineStatus = EngineStatus.READY
            }
            previous?.close()
            logger.log(
                DiagCategory.ADBLOCK,
                DiagLevel.INFO,
                "Brave engine ready",
                mapOf("buildMs" to (System.currentTimeMillis() - started).toString()),
            )
        }

        /** Rebuilds the engine from the current list selection (after toggles or a refresh). */
        fun reload() {
            executor.execute {
                runCatching { install(context.applicationContext) }
                    .onFailure { error ->
                        ready = false
                        engineStatus = EngineStatus.BUILD_FAILED
                        lastError = error.message ?: error.javaClass.simpleName
                    }
            }
        }

        private fun checkBlocked(
            url: String,
            sourceUrl: String,
            resourceType: String,
        ): Boolean {
            if (!ready) return false
            val decision =
                lock.read {
                    engine?.check(url, sourceUrl, resourceType) ?: return@read null
                } ?: return false
            val blocked = decision.matched && !decision.exception
            if (blocked) logger.log(DiagCategory.ADBLOCK, DiagLevel.DEBUG, "Blocked", mapOf("url" to url))
            return blocked
        }

        override suspend fun shouldBlock(url: String): Boolean = shouldBlock(url, "", "other")

        override suspend fun shouldBlock(
            url: String,
            sourceUrl: String,
            resourceType: String,
        ): Boolean {
            val host = runCatching { URI(url).host?.lowercase() }.getOrNull()
            if (host == null || !blockingEnabled() || exceptions.contains(host)) return false
            return checkBlocked(url, sourceUrl, resourceType)
        }

        /**
         * Synchronous fast path for request interception: answers from
         * in-memory state only. Returns null when the answer is not known
         * yet — engine still building or the enabled flag stale — and the
         * caller falls back to the suspending [shouldBlock].
         */
        override fun shouldBlockNow(
            url: String,
            sourceUrl: String,
            resourceType: String,
        ): Boolean? {
            val enabled = enabledCache?.takeIf { clock() - it.first < 2_000 }?.second ?: return null
            if (!enabled) return false
            val host = runCatching { URI(url).host?.lowercase() }.getOrNull() ?: return false
            if (exceptions.contains(host)) return false
            if (!ready) return null
            return checkBlocked(url, sourceUrl, resourceType)
        }

        override suspend fun cosmeticCss(host: String): String = if (blockingEnabled()) CosmeticRules.forHost(host) else ""
    }
