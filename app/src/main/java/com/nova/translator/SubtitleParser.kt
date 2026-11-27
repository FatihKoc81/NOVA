package com.nova.translator

/** A time-coded subtitle line. Times are milliseconds on the source film timeline. */
data class SubtitleCue(
    val index: Int,
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val speakerLabel: String?
)

data class SubtitleDocument(
    val cues: List<SubtitleCue>,
    val format: String
) {
    val durationMs: Long get() = cues.maxOfOrNull { it.endMs } ?: 0L
}

object SubtitleParser {
    private val timestamp = Regex(
        """(\\d{1,2}):(\\d{2}):(\\d{2})[,.](\\d{3})\\s*-->\\s*(\\d{1,2}):(\\d{2}):(\\d{2})[,.](\\d{3})"""
    )

    /** Parses common SRT and WebVTT files without changing their original timing. */
    fun parse(source: String): SubtitleDocument {
        val normalized = source.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
        val blocks = normalized.split(Regex("\\n\\s*\\n"))
        val cues = mutableListOf<SubtitleCue>()
        for (block in blocks) {
            val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
            val timeIndex = lines.indexOfFirst { timestamp.containsMatchIn(it) }
            if (timeIndex < 0) continue
            val match = timestamp.find(lines[timeIndex]) ?: continue
            val start = toMs(match.groupValues[1], match.groupValues[2], match.groupValues[3], match.groupValues[4])
            val end = toMs(match.groupValues[5], match.groupValues[6], match.groupValues[7], match.groupValues[8])
            if (end <= start) continue
            val rawText = lines.drop(timeIndex + 1).joinToString(" ")
            val cleanText = rawText
                .replace(Regex("<[^>]*>"), "")
                .replace(Regex("\\{\\\\an[1-9]\\}"), "")
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .trim()
            if (cleanText.isBlank()) continue
            val speakerMatch = Regex("^\\[([^]]{1,40})]\\s*(.*)$").matchEntire(cleanText)
            val speaker = speakerMatch?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() }
            val text = speakerMatch?.groupValues?.get(2)?.trim().takeUnless { it.isNullOrBlank() } ?: cleanText
            cues += SubtitleCue(cues.size + 1, start, end, text, speaker)
        }
        require(cues.isNotEmpty()) { "Dosyada okunabilir zaman kodlu altyazı bulunamadı." }
        val sorted = cues.sortedWith(compareBy<SubtitleCue> { it.startMs }.thenBy { it.endMs })
        return SubtitleDocument(sorted.mapIndexed { i, cue -> cue.copy(index = i + 1) },
            if (normalized.trimStart().startsWith("WEBVTT")) "WebVTT" else "SRT")
    }

    private fun toMs(hours: String, minutes: String, seconds: String, millis: String): Long =
        (((hours.toLong() * 60 + minutes.toLong()) * 60 + seconds.toLong()) * 1000) + millis.toLong()
}
