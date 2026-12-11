package com.alraad.core.addon

/** Why an add-on file was rejected. */
enum class AddonManifestError {
    NO_HEADER,
    NO_NAME,
    BAD_VERSION,
    NO_HOSTS,
}

sealed interface AddonManifestResult {
    data class Valid(
        val manifest: AddonManifest,
    ) : AddonManifestResult

    data class Invalid(
        val error: AddonManifestError,
    ) : AddonManifestResult
}

/**
 * Reads the add-on header: a `// ==AlRaadAddon==` line, `// @key value` lines, and a closing
 * `// ==/AlRaadAddon==` line. Everything outside the header is the add-on's own JavaScript and is
 * never touched here.
 */
object AddonManifestParser {
    private const val START = "==AlRaadAddon=="
    private const val END = "==/AlRaadAddon=="
    private const val COMMENT = "//"

    fun parse(source: String): AddonManifestResult {
        val lines = source.lineSequence().map { it.trim() }.toList()
        val start = lines.indexOfFirst { isStart(it) }
        val values = if (start < 0) emptyMap() else headerValues(lines, start)
        return validate(start, values)
    }

    private fun validate(
        start: Int,
        values: Map<String, String>,
    ): AddonManifestResult {
        val name = values["name"].orEmpty()
        val version = values["version"]?.toIntOrNull() ?: 0
        val hosts = splitList(values["hosts"])
        val error =
            when {
                start < 0 -> AddonManifestError.NO_HEADER
                name.isBlank() -> AddonManifestError.NO_NAME
                version <= 0 -> AddonManifestError.BAD_VERSION
                hosts.isEmpty() -> AddonManifestError.NO_HOSTS
                else -> null
            }
        return if (error == null) {
            AddonManifestResult.Valid(
                AddonManifest(
                    name = name,
                    version = version,
                    hosts = hosts,
                    tvTypes = splitList(values["types"]),
                    provides = splitList(values["provides"]),
                ),
            )
        } else {
            AddonManifestResult.Invalid(error)
        }
    }

    private fun isStart(line: String): Boolean = line.startsWith(COMMENT) && line.removePrefix(COMMENT).trim() == START

    private fun headerValues(
        lines: List<String>,
        start: Int,
    ): Map<String, String> =
        lines
            .drop(start + 1)
            .map { it.removePrefix(COMMENT).trim() }
            .takeWhile { it != END }
            .filter { it.startsWith("@") }
            .mapNotNull { entry -> entryPair(entry) }
            .toMap()

    private fun entryPair(entry: String): Pair<String, String>? {
        val key =
            entry
                .substringAfter('@')
                .substringBefore(' ')
                .trim()
                .lowercase()
        return key.takeIf { it.isNotEmpty() }?.let { it to entry.substringAfter(' ', "").trim() }
    }

    private fun splitList(value: String?): List<String> =
        value
            .orEmpty()
            .split(',')
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
}
