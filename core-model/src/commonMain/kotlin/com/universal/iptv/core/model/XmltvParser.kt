package com.universal.iptv.core.model

/**
 * Tolerant XMLTV parser. Works as a line-oriented state machine so multi-MB
 * guides parse in one pass without building a DOM.
 */
object XmltvParser {

    fun parse(xml: String, onProgress: ((Int) -> Unit)? = null): EpgDocument {
        val channels = ArrayList<EpgChannelInfo>()
        val programs = ArrayList<EpgProgram>()

        var inChannel = false
        var channelId: String? = null
        var channelName: String? = null
        var channelIcon: String? = null

        var current: PartialProgram? = null

        fun flushChannel() {
            val id = channelId
            if (id != null) {
                channels.add(EpgChannelInfo(id, channelName?.takeIf { it.isNotBlank() } ?: id, channelIcon))
            }
            inChannel = false
            channelId = null
            channelName = null
            channelIcon = null
        }

        fun flushProgram() {
            current?.let { p ->
                if (p.channelId != null && p.startMs != null && p.endMs != null && p.endMs!! > p.startMs!! && p.title != null) {
                    programs.add(
                        EpgProgram(
                            channelId = p.channelId!!,
                            startMs = p.startMs!!,
                            endMs = p.endMs!!,
                            title = p.title!!,
                            description = p.description,
                            category = p.category
                        )
                    )
                }
            }
            current = null
        }

        for (raw in xml.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            when {
                line.startsWith("<channel ", ignoreCase = true) -> {
                    flushChannel()
                    inChannel = true
                    channelId = attr(line, "id")
                }
                inChannel && line.startsWith("<display-name", ignoreCase = true) -> {
                    if (channelName == null) channelName = textOf(line)
                }
                inChannel && line.startsWith("<icon", ignoreCase = true) -> {
                    if (channelIcon == null) channelIcon = attr(line, "src")
                }
                inChannel && line.startsWith("</channel>", ignoreCase = true) -> flushChannel()
                line.startsWith("<programme ", ignoreCase = true) -> {
                    flushProgram()
                    current = PartialProgram(
                        channelId = attr(line, "channel"),
                        startMs = parseXmltvTime(attr(line, "start")),
                        endMs = parseXmltvTime(attr(line, "stop"))
                    )
                    // Single-line <programme>...</programme> entries exist too.
                    if (line.contains("</programme>")) {
                        current?.let { p -> captureInline(line, p) }
                        flushProgram()
                    }
                }
                current != null && line.startsWith("<title", ignoreCase = true) ->
                    if (current!!.title == null) current!!.title = textOf(line)
                current != null && line.startsWith("<desc", ignoreCase = true) ->
                    if (current!!.description == null) current!!.description = textOf(line)?.takeIf { it.isNotBlank() }
                current != null && line.startsWith("<category", ignoreCase = true) ->
                    if (current!!.category == null) current!!.category = textOf(line)?.takeIf { it.isNotBlank() }
                current != null && line.startsWith("</programme>", ignoreCase = true) -> {
                    flushProgram()
                    if (onProgress != null && programs.size % 1000 == 0) onProgress(programs.size)
                }
            }
        }
        flushChannel()
        flushProgram()
        onProgress?.invoke(programs.size)
        return EpgDocument(channels, programs)
    }

    private fun captureInline(line: String, p: PartialProgram) {
        if (p.title == null) p.title = tagText(line, "title")
        if (p.description == null) p.description = tagText(line, "desc")?.takeIf { it.isNotBlank() }
        if (p.category == null) p.category = tagText(line, "category")?.takeIf { it.isNotBlank() }
    }

    private class PartialProgram(
        val channelId: String?,
        val startMs: Long?,
        val endMs: Long?,
        var title: String? = null,
        var description: String? = null,
        var category: String? = null
    )

    private fun attr(tag: String, name: String): String? {
        val regex = Regex("\\b" + Regex.escape(name) + "\\s*=\\s*\"([^\"]*)\"")
        return regex.find(tag)?.groupValues?.get(1)?.let { unescape(it) }
    }

    private fun textOf(tag: String): String? =
        tag.substringAfter('>', "").substringBeforeLast("</", tag.substringAfter('>', ""))
            .trim().takeIf { it.isNotEmpty() }?.let { unescape(stripCdata(it)) }

    private fun tagText(line: String, tag: String): String? {
        val regex = Regex("<$tag[^>]*>(.*?)</$tag>", RegexOption.IGNORE_CASE)
        return regex.find(line)?.groupValues?.get(1)?.let { unescape(stripCdata(it.trim())) }
    }

    private fun stripCdata(text: String): String =
        text.removePrefix("<![CDATA[").removeSuffix("]]>").trim()

    private fun unescape(text: String): String = text
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&#39;", "'")

    /** Parses `YYYYMMDDHHMMSS +ZZZZ` (or without offset → UTC). */
    fun parseXmltvTime(raw: String?): Long? {
        val value = raw?.trim().orEmpty()
        if (value.length < 14) return null
        val digits = value.takeWhile { it.isDigit() }
        if (digits.length < 14) return null
        val year = digits.substring(0, 4).toIntOrNull() ?: return null
        val month = digits.substring(4, 6).toIntOrNull() ?: return null
        val day = digits.substring(6, 8).toIntOrNull() ?: return null
        val hour = digits.substring(8, 10).toIntOrNull() ?: return null
        val minute = digits.substring(10, 12).toIntOrNull() ?: return null
        val second = digits.substring(12, 14).toIntOrNull() ?: return null
        val base = daysFromCivil(year, month, day) * 86_400_000L +
            (hour * 3600L + minute * 60L + second) * 1000L
        val offset = value.substring(14).trim()
        val offsetMs = if (offset.length == 5 && (offset[0] == '+' || offset[0] == '-')) {
            val sign = if (offset[0] == '-') -1 else 1
            val h = offset.substring(1, 3).toIntOrNull() ?: 0
            val m = offset.substring(3, 5).toIntOrNull() ?: 0
            sign * (h * 60L + m) * 60_000L
        } else 0L
        return base - offsetMs
    }

    /** Howard Hinnant's days-from-civil algorithm (1970-01-01 → 0). */
    private fun daysFromCivil(year: Int, month: Int, day: Int): Long {
        val y = if (month <= 2) year - 1 else year
        val era = (if (y >= 0) y else y - 399) / 400
        val yoe = y - era * 400
        val mp = (month + 9) % 12
        val doy = (153 * mp + 2) / 5 + day - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097L + doe - 719468L
    }
}
