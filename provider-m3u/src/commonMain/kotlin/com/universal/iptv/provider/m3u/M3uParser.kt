package com.universal.iptv.provider.m3u

import com.universal.iptv.core.model.Channel

/**
 * Line-based M3U/M3U8 playlist parser. Works on large playlists without
 * materializing every line: [kotlin.text.lineSequence] streams over the text.
 */
object M3uParser {

    data class ParseResult(
        val channels: List<Channel>,
        val epgUrl: String? = null,
        val headers: Map<String, String> = emptyMap()
    )

    private val ATTR_REGEX = Regex("([A-Za-z0-9_\\-]+)=\"([^\"]*)\"")
    private val BARE_ATTR_REGEX = Regex("([A-Za-z0-9_\\-]+)=([^\\s\"]+)")

    /** True when the text is an M3U playlist (starts with #EXTM3U before any URL). */
    fun isPlaylist(text: String): Boolean {
        var checked = 0
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            if (checked++ > 8) break
            if (line.startsWith("#EXTM3U", ignoreCase = true)) return true
            if (!line.startsWith("#")) return false
        }
        return false
    }

    /** True when the text is an HLS media playlist (segments), not a channel list. */
    fun isHlsMediaPlaylist(text: String): Boolean {
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.startsWith("#EXT-X-TARGETDURATION", ignoreCase = true) ||
                line.startsWith("#EXT-X-STREAM-INF", ignoreCase = true) ||
                line.startsWith("#EXT-X-MEDIA-SEQUENCE", ignoreCase = true)
            ) return true
        }
        return false
    }

    fun parse(text: String, onProgress: ((Int) -> Unit)? = null): ParseResult {
        val channels = ArrayList<Channel>()
        var epgUrl: String? = null
        val headerAttrs = LinkedHashMap<String, String>()

        var pendingName: String? = null
        var pendingAttrs: Map<String, String> = emptyMap()
        var pendingGroup: String? = null
        var pendingDuration: Long? = null
        var pendingUserAgent: String? = null
        var pendingReferer: String? = null
        var currentGroup: String? = null

        fun resetPending() {
            pendingName = null
            pendingAttrs = emptyMap()
            pendingGroup = null
            pendingDuration = null
            pendingUserAgent = null
            pendingReferer = null
        }

        var lines = 0
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            lines++
            if (line.startsWith("#EXTM3U", ignoreCase = true)) {
                headerAttrs.clear()
                headerAttrs.putAll(parseAttributes(line.substringAfter("#EXTM3U", "")))
                epgUrl = headerAttrs["url-tvg"] ?: headerAttrs["x-tvg-url"]
                    ?: headerAttrs["tvg-url"]
                continue
            }
            if (line.startsWith("#EXTINF", ignoreCase = true)) {
                val body = line.substringAfter("#EXTINF:", line.substringAfter("#EXTINF", ""))
                val commaIdx = body.indexOf(',')
                val meta = if (commaIdx >= 0) body.substring(0, commaIdx) else body
                val displayName = if (commaIdx >= 0) body.substring(commaIdx + 1).trim() else ""
                pendingDuration = meta.trim().substringBefore(' ').toLongOrNull()?.takeIf { it > 0 }
                pendingAttrs = parseAttributes(meta)
                pendingName = displayName.ifBlank { pendingAttrs["tvg-name"].orEmpty() }
                continue
            }
            if (line.startsWith("#EXTGRP:", ignoreCase = true)) {
                currentGroup = line.substringAfter('#', "").substringAfter(':', "").trim().ifBlank { null }
                continue
            }
            if (line.startsWith("#EXTVLCOPT:", ignoreCase = true)) {
                val opt = line.substringAfter('#', "").substringAfter(':', "").trim()
                when {
                    opt.startsWith("http-user-agent=", ignoreCase = true) ->
                        pendingUserAgent = opt.substringAfter('=').trim()
                    opt.startsWith("http-referrer=", ignoreCase = true) || opt.startsWith("http-referer=", ignoreCase = true) ->
                        pendingReferer = opt.substringAfter('=').trim()
                }
                continue
            }
            if (line.startsWith("#")) continue

            // A non-comment line is a stream URL.
            val url = line
            val attrs = pendingAttrs
            val name = pendingName?.takeIf { it.isNotBlank() }
                ?: attrs["tvg-name"]?.takeIf { it.isNotBlank() }
                ?: url.substringAfterLast('/').substringBefore('?').ifBlank { "Channel" }
            val group = pendingGroup ?: attrs["group-title"]?.takeIf { it.isNotBlank() } ?: currentGroup
            val extra = LinkedHashMap<String, String>()
            pendingUserAgent?.let { extra["userAgent"] = it }
            pendingReferer?.let { extra["referer"] = it }
            channels.add(
                Channel(
                    externalId = attrs["tvg-id"]?.takeIf { it.isNotBlank() },
                    name = name,
                    streamUrl = url,
                    logoUrl = attrs["tvg-logo"]?.takeIf { it.isNotBlank() },
                    categoryName = group,
                    channelNumber = attrs["tvg-chno"]?.toIntOrNull() ?: attrs["channel-number"]?.toIntOrNull(),
                    tvgId = attrs["tvg-id"]?.takeIf { it.isNotBlank() },
                    tvgName = attrs["tvg-name"]?.takeIf { it.isNotBlank() },
                    durationSec = pendingDuration,
                    extraAttrs = extra
                )
            )
            if (onProgress != null && channels.size % 250 == 0) onProgress(channels.size)
            resetPending()
        }
        onProgress?.invoke(channels.size)
        return ParseResult(channels = channels, epgUrl = epgUrl, headers = headerAttrs)
    }

    /** Parses `key="value"` quoted pairs plus tolerant bare `key=value` pairs. */
    fun parseAttributes(text: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        var consumedSpans = ArrayList<IntRange>()
        for (m in ATTR_REGEX.findAll(text)) {
            out[m.groupValues[1].lowercase()] = m.groupValues[2]
            consumedSpans.add(m.range)
        }
        // Bare attributes only outside of quoted matches (e.g. `tvg-id=abc`).
        val stripped = buildString {
            var last = 0
            for (r in consumedSpans) {
                if (r.first > last) append(text.substring(last, r.first))
                append(' ')
                last = r.last + 1
            }
            if (last < text.length) append(text.substring(last))
        }
        for (m in BARE_ATTR_REGEX.findAll(stripped)) {
            val key = m.groupValues[1].lowercase()
            if (!out.containsKey(key)) out[key] = m.groupValues[2]
        }
        return out
    }
}
