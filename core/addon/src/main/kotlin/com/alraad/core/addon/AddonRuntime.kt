package com.alraad.core.addon

/** Which add-on function a run calls. */
enum class AddonFunction {
    SEARCH,
    HOME,
    DETAIL,
    STREAMS,
}

/** What one add-on run produced. */
sealed interface AddonRunResult {
    data class Items(
        val items: List<AddonItem>,
    ) : AddonRunResult

    data class Payload(
        val json: String,
    ) : AddonRunResult

    /** The add-on file does not define this function, so there is nothing to run. */
    data class Missing(
        val function: AddonFunction,
    ) : AddonRunResult

    data class Failure(
        val message: String,
    ) : AddonRunResult
}

/** The sandbox an add-on runs in. The app implements it with a hidden WebView. */
interface AddonRuntime {
    suspend fun run(
        addon: InstalledAddon,
        function: AddonFunction,
        argument: String,
    ): AddonRunResult
}
