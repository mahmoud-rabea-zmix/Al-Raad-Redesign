package com.alraad.core.common.subtitles

/** One line of a subtitle file: when it shows, when it hides, and the text between. */
data class SubtitleCue(
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

/**
 * Reading, writing and inspecting subtitle files without a player or a device.
 *
 * The player already receives the subtitle files a site offers. This object is what the app needs
 * to take one of those files, keep its timings, and hand back the same file in Arabic.
 */
@Suppress("TooManyFunctions")
object SubtitleText {
    private val ARABIC_RANGE = 0x0600..0x06FF
    private val ARABIC_CODES = setOf("ara", "arabic")
    private val TIMING = Regex("""(\d{1,2}):(\d{2}):(\d{2})[.,](\d{1,3})\s*-->\s*(\d{1,2}):(\d{2}):(\d{2})[.,](\d{1,3})""")
    private val TAG = Regex("<[^>]*>")
    private val BRACE_TAG = Regex("""\{\\[^}]*\}""")

    /** Cues of a WebVTT or SubRip file, in file order. Unreadable blocks are skipped. */
    fun parse(body: String): List<SubtitleCue> {
        val text = body.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
        return text.split(Regex("\n\\s*\n")).mapNotNull(::cueOf)
    }

    /** One block of a subtitle file, or null when it carries no usable cue. */
    private fun cueOf(block: String): SubtitleCue? {
        val lines = block.lines().filter { it.isNotBlank() }
        val timingIndex = lines.indexOfFirst { line -> TIMING.containsMatchIn(line) }
        val timing = lines.getOrNull(timingIndex)?.let { line -> TIMING.find(line) }
        return timing?.let { found -> cueAt(lines, timingIndex, found) }
    }

    private fun cueAt(
        lines: List<String>,
        timingIndex: Int,
        timing: MatchResult,
    ): SubtitleCue? {
        val start = stamp(timing.groupValues, 1)
        val end = stamp(timing.groupValues, 5)
        val text = plain(lines.drop(timingIndex + 1).joinToString("\n"))
        return text.takeIf { it.isNotBlank() && end > start }?.let { cueText ->
            SubtitleCue(startMs = start, endMs = end, text = cueText)
        }
    }

    /** The same cues as a WebVTT file, keeping every timing exactly as it came in. */
    fun toVtt(cues: List<SubtitleCue>): String =
        buildString {
            append("WEBVTT\n\n")
            cues.forEach { cue ->
                append(stampOf(cue.startMs)).append(" --> ").append(stampOf(cue.endMs)).append('\n')
                append(cue.text).append("\n\n")
            }
        }

    /** True when a line is mostly Arabic script, so it needs no translation. */
    fun looksArabic(text: String): Boolean {
        var arabic = 0
        var latin = 0
        for (char in text) {
            if (char.code in ARABIC_RANGE) {
                arabic++
            } else if (char in 'a'..'z' || char in 'A'..'Z') {
                latin++
            }
        }
        return arabic > 0 && arabic >= latin
    }

    /** True when a track already is Arabic, from its language code or the name the site gave it. */
    fun isArabicTrack(
        language: String?,
        label: String,
    ): Boolean {
        val code = language?.trim()?.lowercase().orEmpty()
        val byCode = code.startsWith("ar") || ARABIC_CODES.any { known -> code == known }
        if (byCode) return true
        val name = label.lowercase()
        return "عرب" in name || "arabic" in name
    }

    /**
     * Splits lines into requests small enough for one translation call: a batch never holds more
     * than [maxLines] lines or [maxChars] characters, and the order of the lines never changes.
     */
    fun batches(
        lines: List<String>,
        maxLines: Int = 30,
        maxChars: Int = 1200,
    ): List<List<String>> {
        if (lines.isEmpty()) return emptyList()
        val batches = mutableListOf<List<String>>()
        var current = mutableListOf<String>()
        var chars = 0
        for (line in lines) {
            val tooMany = current.size >= maxLines
            val tooLong = chars + line.length > maxChars && current.isNotEmpty()
            if (tooMany || tooLong) {
                batches.add(current)
                current = mutableListOf()
                chars = 0
            }
            current.add(line)
            chars += line.length
        }
        if (current.isNotEmpty()) batches.add(current)
        return batches
    }

    /** The cue texts in order, with repeats collapsed so one request covers a repeated line. */
    fun uniqueTexts(cues: List<SubtitleCue>): List<String> = cues.map { it.text }.filter { it.isNotBlank() }.distinct()

    /** The cues with their text replaced from [translations], keyed by the original line. */
    fun translated(
        cues: List<SubtitleCue>,
        translations: Map<String, String>,
    ): List<SubtitleCue> = cues.map { cue -> cue.copy(text = translations[cue.text] ?: cue.text) }

    private fun plain(text: String): String =
        text
            .replace(BRACE_TAG, "")
            .replace(TAG, "")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .lines()
            .joinToString("\n") { it.trim() }
            .trim()

    private fun stamp(
        groups: List<String>,
        from: Int,
    ): Long {
        val hours = groups[from].toLong()
        val minutes = groups[from + 1].toLong()
        val seconds = groups[from + 2].toLong()
        val fraction = groups[from + 3].padEnd(3, '0').take(3).toLong()
        return ((hours * 60 + minutes) * 60 + seconds) * 1000 + fraction
    }

    private fun stampOf(millis: Long): String {
        val safe = millis.coerceAtLeast(0)
        val hours = safe / 3_600_000
        val minutes = (safe % 3_600_000) / 60_000
        val seconds = (safe % 60_000) / 1000
        val fraction = safe % 1000
        return "%02d:%02d:%02d.%03d".format(hours, minutes, seconds, fraction)
    }
}
