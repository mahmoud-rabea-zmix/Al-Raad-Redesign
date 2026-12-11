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
        val header = if (start < 0) emptyList() else headerLines(lines, start)
        val values = header.filter { it.startsWith("@") }.mapNotNull { entry -> entryPair(entry) }.toMap()
        return validate(start, values, header.mapNotNull { settingOf(it) })
    }

    private fun validate(
        start: Int,
        values: Map<String, String>,
        settings: List<AddonSetting>,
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
                    settings = settings,
                ),
            )
        } else {
            AddonManifestResult.Invalid(error)
        }
    }

    private fun isStart(line: String): Boolean = line.startsWith(COMMENT) && line.removePrefix(COMMENT).trim() == START

    private fun headerLines(
        lines: List<String>,
        start: Int,
    ): List<String> = lines.drop(start + 1).map { it.removePrefix(COMMENT).trim() }.takeWhile { it != END }

    /** `@setting key|label|type` — the fields the add-on wants the user to fill. */
    private fun settingOf(line: String): AddonSetting? {
        val parts =
            if (line.startsWith("@setting")) {
                line
                    .removePrefix("@setting")
                    .trim()
                    .split('|')
                    .map { it.trim() }
            } else {
                emptyList()
            }
        val key = parts.firstOrNull().orEmpty()
        return if (key.isEmpty()) {
            null
        } else {
            AddonSetting(
                key = key,
                label = parts.getOrNull(1).orEmpty().ifEmpty { key },
                type = parts.getOrNull(2).orEmpty().ifEmpty { AddonSetting.TYPE_TEXT },
                default = parts.getOrNull(3).orEmpty(),
            )
        }
    }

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
