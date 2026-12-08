package com.purestream.app.util

import com.purestream.app.data.model.SubtitleCue
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.util.Locale

/**
 * Lightweight parser for WebVTT (.vtt) and TTML / YouTube TimedText XML (.ttml) subtitles.
 * Produces chronologically sorted [SubtitleCue] items with HTML tags, entities, and line breaks cleaned.
 */
object SubtitleParser {

    private val HTML_TAG_REGEX = Regex("""<[^>]+>""")
    private val BR_TAG_REGEX = Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE)
    private val WHITESPACE_REGEX = Regex("""\s+""")
    private val NUMERIC_DEC_ENTITY_REGEX = Regex("""&#(\d+);""")
    private val NUMERIC_HEX_ENTITY_REGEX = Regex("""&#x([0-9a-fA-F]+);""")

    fun parse(rawContent: String, formatHint: String = ""): List<SubtitleCue> {
        val trimmed = rawContent.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        if (trimmed.isEmpty()) return emptyList()

        val hintUpper = formatHint.uppercase(Locale.ROOT)
        val rawCues = when {
            trimmed.startsWith("WEBVTT", ignoreCase = true) ||
                (hintUpper == "VTT" && !trimmed.startsWith("<")) -> {
                parseVtt(trimmed)
            }
            trimmed.startsWith("<") || hintUpper == "TTML" -> {
                parseTtmlOrTimedTextXml(trimmed)
            }
            trimmed.contains("-->") -> {
                parseVtt(trimmed)
            }
            else -> emptyList()
        }

        return normalizeAndSortCues(rawCues)
    }

    private fun parseVtt(content: String): List<SubtitleCue> {
        val lines = content.replace("\r\n", "\n").replace('\r', '\n').lines()
        val cues = mutableListOf<SubtitleCue>()
        var i = 0

        while (i < lines.size) {
            val line = lines[i].trim()

            // Skip empty lines, WEBVTT header, NOTE/STYLE/REGION metadata blocks
            if (line.isEmpty() || line.startsWith("WEBVTT", ignoreCase = true)) {
                i++
                continue
            }
            if (line.startsWith("NOTE", ignoreCase = true) ||
                line.startsWith("STYLE", ignoreCase = true) ||
                line.startsWith("REGION", ignoreCase = true)
            ) {
                i++
                while (i < lines.size && lines[i].trim().isNotEmpty()) {
                    i++
                }
                continue
            }

            if (line.contains("-->")) {
                val arrowIdx = line.indexOf("-->")
                val startRaw = line.substring(0, arrowIdx).trim()
                val rightSide = line.substring(arrowIdx + 3).trim()
                val endRaw = rightSide.split(' ', '\t').firstOrNull().orEmpty()

                val startMs = parseTimestampMs(startRaw)
                val endMs = parseTimestampMs(endRaw)
                i++

                val textLines = mutableListOf<String>()
                while (i < lines.size) {
                    val cueLine = lines[i]
                    if (cueLine.trim().isEmpty()) {
                        i++
                        break
                    }
                    if (cueLine.contains("-->")) {
                        break
                    }
                    textLines.add(cueLine)
                    i++
                }

                if (startMs != null && textLines.isNotEmpty()) {
                    val cleaned = cleanSubtitleText(textLines.joinToString(" "))
                    if (cleaned.isNotEmpty()) {
                        cues.add(
                            SubtitleCue(
                                startMs = startMs,
                                endMs = endMs ?: -1L,
                                text = cleaned
                            )
                        )
                    }
                }
            } else {
                i++
            }
        }

        return deduplicateRollUpVttCues(cues)
    }

    private fun parseTtmlOrTimedTextXml(xmlContent: String): List<SubtitleCue> {
        val cues = mutableListOf<SubtitleCue>()
        try {
            val factory = XmlPullParserFactory.newInstance().apply {
                isNamespaceAware = false
            }
            val parser = factory.newPullParser()
            parser.setInput(StringReader(xmlContent))

            var tickRate = 10_000_000L
            var eventType = parser.eventType

            var inCueElement = false
            var cueTagName = ""
            var cueDepth = 0
            var currentStartMs: Long? = null
            var currentEndMs: Long? = null
            val currentTextBuilder = StringBuilder()

            while (eventType != XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    XmlPullParser.START_TAG -> {
                        val rawName = parser.name.orEmpty()
                        val localName = rawName.substringAfterLast(':').lowercase(Locale.ROOT)

                        if (localName == "tt") {
                            val tickAttr = parser.findAttr("tickRate")
                            tickAttr?.toLongOrNull()?.takeIf { it > 0L }?.let { tickRate = it }
                        }

                        if (!inCueElement && (localName == "p" || localName == "text")) {
                            val beginAttr = parser.findAttr("begin")
                            val endAttr = parser.findAttr("end")
                            val durAttr = parser.findAttr("dur")
                            val tAttr = parser.findAttr("t")
                            val dAttr = parser.findAttr("d")
                            val startSecAttr = parser.findAttr("start")

                            val startMs = when {
                                beginAttr != null -> parseTimestampMs(beginAttr, tickRate)
                                tAttr != null -> tAttr.toLongOrNull()
                                startSecAttr != null -> startSecAttr.toDoubleOrNull()?.let { (it * 1000.0).toLong() }
                                else -> null
                            }

                            val endMs = when {
                                endAttr != null -> parseTimestampMs(endAttr, tickRate)
                                durAttr != null && startMs != null -> {
                                    val durMs = if (localName == "text" && durAttr.toDoubleOrNull() != null) {
                                        (durAttr.toDouble() * 1000.0).toLong()
                                    } else {
                                        parseTimestampMs(durAttr, tickRate)
                                    }
                                    durMs?.let { startMs + it }
                                }
                                dAttr != null && startMs != null -> dAttr.toLongOrNull()?.let { startMs + it }
                                else -> null
                            }

                            if (startMs != null) {
                                inCueElement = true
                                cueTagName = rawName
                                cueDepth = parser.depth
                                currentStartMs = startMs
                                currentEndMs = endMs
                                currentTextBuilder.setLength(0)
                            }
                        } else if (inCueElement && localName == "br") {
                            currentTextBuilder.append(' ')
                        }
                    }

                    XmlPullParser.TEXT, XmlPullParser.CDSECT -> {
                        if (inCueElement) {
                            currentTextBuilder.append(parser.text.orEmpty())
                        }
                    }

                    XmlPullParser.END_TAG -> {
                        if (inCueElement && parser.depth == cueDepth && parser.name == cueTagName) {
                            val startMs = currentStartMs
                            val cleaned = cleanSubtitleText(currentTextBuilder.toString())
                            if (startMs != null && cleaned.isNotEmpty()) {
                                cues.add(
                                    SubtitleCue(
                                        startMs = startMs,
                                        endMs = currentEndMs ?: -1L,
                                        text = cleaned
                                    )
                                )
                            }
                            inCueElement = false
                            currentStartMs = null
                            currentEndMs = null
                            currentTextBuilder.setLength(0)
                        }
                    }
                }
                eventType = parser.next()
            }
        } catch (_: Exception) {
            // Fallback regex extraction if malformed XML prevents pull parsing
            val pRegex = Regex(
                """<(?:p|text)\b([^>]*)>(.*?)</(?:p|text)>""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
            )
            val attrRegex = Regex("""(\w+)\s*=\s*["']([^"']+)["']""")
            pRegex.findAll(xmlContent).forEach { match ->
                val attrs = attrRegex.findAll(match.groupValues[1])
                    .associate { it.groupValues[1].lowercase(Locale.ROOT) to it.groupValues[2] }
                val startMs = attrs["begin"]?.let { parseTimestampMs(it) }
                    ?: attrs["t"]?.toLongOrNull()
                    ?: attrs["start"]?.toDoubleOrNull()?.let { (it * 1000.0).toLong() }
                val endMs = attrs["end"]?.let { parseTimestampMs(it) }
                    ?: attrs["dur"]?.let { d ->
                        val dMs = d.toDoubleOrNull()?.let { (it * 1000.0).toLong() } ?: parseTimestampMs(d)
                        if (startMs != null && dMs != null) startMs + dMs else null
                    }
                    ?: attrs["d"]?.toLongOrNull()?.let { d -> startMs?.plus(d) }

                val cleaned = cleanSubtitleText(match.groupValues[2])
                if (startMs != null && cleaned.isNotEmpty()) {
                    cues.add(SubtitleCue(startMs = startMs, endMs = endMs ?: -1L, text = cleaned))
                }
            }
        }
        return cues
    }

    private fun XmlPullParser.findAttr(targetLocalName: String): String? {
        for (idx in 0 until attributeCount) {
            val attrName = getAttributeName(idx) ?: continue
            val local = attrName.substringAfterLast(':')
            if (local.equals(targetLocalName, ignoreCase = true)) {
                return getAttributeValue(idx)
            }
        }
        return null
    }

    /**
     * Parses WebVTT and TTML time expressions into milliseconds:
     * - "00:01:23.450" / "01:23.450" / "00:01:23,450"
     * - "00:01:23:15" (frames at ~30fps)
     * - "12.34s" / "12340ms" / "1.5m" / "1h" / "12345678t"
     */
    fun parseTimestampMs(raw: String, tickRate: Long = 10_000_000L): Long? {
        val value = raw.trim()
        if (value.isEmpty()) return null

        // Offset time expressions (TTML)
        when {
            value.endsWith("ms", ignoreCase = true) -> {
                return value.dropLast(2).toDoubleOrNull()?.toLong()
            }
            value.endsWith("s", ignoreCase = true) -> {
                return value.dropLast(1).toDoubleOrNull()?.let { (it * 1000.0).toLong() }
            }
            value.endsWith("m", ignoreCase = true) -> {
                return value.dropLast(1).toDoubleOrNull()?.let { (it * 60_000.0).toLong() }
            }
            value.endsWith("h", ignoreCase = true) -> {
                return value.dropLast(1).toDoubleOrNull()?.let { (it * 3_600_000.0).toLong() }
            }
            value.endsWith("t", ignoreCase = true) -> {
                val ticks = value.dropLast(1).toLongOrNull() ?: return null
                return (ticks * 1000L) / tickRate.coerceAtLeast(1L)
            }
        }

        val normalized = value.replace(',', '.')
        val colonParts = normalized.split(':')
        return try {
            when (colonParts.size) {
                2 -> {
                    val minutes = colonParts[0].toLong()
                    val secondsMillis = parseSecondsAndMillis(colonParts[1])
                    minutes * 60_000L + secondsMillis
                }
                3 -> {
                    val hours = colonParts[0].toLong()
                    val minutes = colonParts[1].toLong()
                    val secondsMillis = parseSecondsAndMillis(colonParts[2])
                    hours * 3_600_000L + minutes * 60_000L + secondsMillis
                }
                4 -> {
                    val hours = colonParts[0].toLong()
                    val minutes = colonParts[1].toLong()
                    val seconds = colonParts[2].toLong()
                    val frames = colonParts[3].toLong()
                    hours * 3_600_000L + minutes * 60_000L + seconds * 1_000L + (frames * 1_000L / 30L)
                }
                else -> normalized.toDoubleOrNull()?.let { (it * 1000.0).toLong() }
            }
        } catch (_: NumberFormatException) {
            null
        }
    }

    private fun parseSecondsAndMillis(secPart: String): Long {
        val dotIndex = secPart.indexOf('.')
        if (dotIndex < 0) {
            return secPart.toLong() * 1_000L
        }
        val secs = secPart.substring(0, dotIndex).ifEmpty { "0" }.toLong()
        val fracRaw = secPart.substring(dotIndex + 1)
        val millis = fracRaw.take(3).padEnd(3, '0').toLong()
        return secs * 1_000L + millis
    }

    /**
     * Cleans `<br>` tags, HTML/VTT styling & karaoke tags, HTML entities, and collapses newlines/spaces.
     */
    fun cleanSubtitleText(raw: String): String {
        if (raw.isBlank()) return ""
        val withoutBr = BR_TAG_REGEX.replace(raw, " ")
        val withoutTags = HTML_TAG_REGEX.replace(withoutBr, "")
        val decoded = decodeHtmlEntities(withoutTags)
        return WHITESPACE_REGEX.replace(decoded, " ").trim()
    }

    private fun decodeHtmlEntities(input: String): String {
        if (!input.contains('&')) return input
        var text = input
            .replace("&nbsp;", " ", ignoreCase = true)
            .replace("&quot;", "\"", ignoreCase = true)
            .replace("&apos;", "'", ignoreCase = true)
            .replace("&#39;", "'")
            .replace("&lt;", "<", ignoreCase = true)
            .replace("&gt;", ">", ignoreCase = true)

        text = NUMERIC_DEC_ENTITY_REGEX.replace(text) { match ->
            val code = match.groupValues[1].toIntOrNull()
            if (code != null && Character.isValidCodePoint(code)) {
                String(Character.toChars(code))
            } else {
                match.value
            }
        }
        text = NUMERIC_HEX_ENTITY_REGEX.replace(text) { match ->
            val code = match.groupValues[1].toIntOrNull(16)
            if (code != null && Character.isValidCodePoint(code)) {
                String(Character.toChars(code))
            } else {
                match.value
            }
        }
        // Decode &amp; last to avoid double-unescaping
        return text.replace("&amp;", "&", ignoreCase = true)
    }

    private fun deduplicateRollUpVttCues(cues: List<SubtitleCue>): List<SubtitleCue> {
        if (cues.size <= 1) return cues
        val filtered = cues.filter { cue ->
            // Drop ultra-short 10ms transition cues emitted by YouTube VTT roll-up captions
            cue.endMs < 0L || (cue.endMs - cue.startMs) > 25L
        }
        if (filtered.isEmpty()) return cues

        val result = mutableListOf<SubtitleCue>()
        for (cue in filtered) {
            val prev = result.lastOrNull()
            if (prev != null && prev.text == cue.text && cue.startMs <= prev.endMs + 150L) {
                result[result.lastIndex] = prev.copy(endMs = maxOf(prev.endMs, cue.endMs))
                continue
            }
            // If roll-up VTT repeats previous line as prefix of current two-line cue, strip the repeated prefix
            val trimmedText = if (prev != null &&
                prev.text.length >= 4 &&
                cue.text.startsWith(prev.text) &&
                cue.text.length > prev.text.length
            ) {
                cue.text.removePrefix(prev.text).trim()
            } else {
                cue.text
            }

            if (trimmedText.isNotEmpty()) {
                result.add(cue.copy(text = trimmedText))
            }
        }
        return result
    }

    private fun normalizeAndSortCues(rawCues: List<SubtitleCue>): List<SubtitleCue> {
        if (rawCues.isEmpty()) return emptyList()
        val sorted = rawCues
            .filter { it.text.isNotBlank() && it.startMs >= 0L }
            .sortedWith(compareBy<SubtitleCue> { it.startMs }.thenBy { it.endMs })

        return sorted.mapIndexed { index, cue ->
            val nextStart = sorted.getOrNull(index + 1)?.startMs
            val resolvedEnd = when {
                cue.endMs > cue.startMs -> cue.endMs
                nextStart != null && nextStart > cue.startMs -> nextStart
                else -> cue.startMs + 3_000L
            }
            cue.copy(endMs = resolvedEnd)
        }
    }
}
