package com.universal.iptv.provider.m3u

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class M3uParserTest {

    private val sample = """
        #EXTM3U url-tvg="http://epg.example/guide.xml"
        #EXTINF:-1 tvg-id="ch1" tvg-name="One HD" tvg-logo="http://logo/1.png" group-title="News",Channel One
        http://stream.example/one.m3u8
        #EXTINF:0 group-title="Sports",Sport TV
        #EXTVLCOPT:http-user-agent=CustomUA/1.0
        #EXTVLCOPT:http-referrer=http://ref.example/
        http://stream.example/sport.ts
        #EXTGRP:Movies
        #EXTINF:-1 tvg-id=bareid,No Group Name
        http://stream.example/movie.mp4
    """.trimIndent()

    @Test
    fun detectsPlaylistButNotHlsMedia() {
        assertTrue(M3uParser.isPlaylist(sample))
        assertFalse(M3uParser.isPlaylist("#EXT-X-TARGETDURATION:6\n#EXTINF:6,\nseg1.ts"))
        assertTrue(M3uParser.isHlsMediaPlaylist("#EXTM3U\n#EXT-X-TARGETDURATION:6\nseg.ts"))
        assertFalse(M3uParser.isHlsMediaPlaylist(sample))
    }

    @Test
    fun parsesChannelsWithAttributesAndHeaders() {
        val result = M3uParser.parse(sample)
        assertEquals("http://epg.example/guide.xml", result.epgUrl)
        assertEquals(3, result.channels.size)

        val first = result.channels[0]
        assertEquals("Channel One", first.name)
        assertEquals("http://stream.example/one.m3u8", first.streamUrl)
        assertEquals("ch1", first.tvgId)
        assertEquals("One HD", first.tvgName)
        assertEquals("http://logo/1.png", first.logoUrl)
        assertEquals("News", first.categoryName)

        val second = result.channels[1]
        assertEquals("Sport TV", second.name)
        assertEquals("Sports", second.categoryName)
        assertEquals("CustomUA/1.0", second.extraAttrs["userAgent"])
        assertEquals("http://ref.example/", second.extraAttrs["referer"])

        val third = result.channels[2]
        assertEquals("No Group Name", third.name)
        assertEquals("bareid", third.tvgId)
        assertEquals("Movies", third.categoryName)
        assertNull(third.logoUrl)
    }

    @Test
    fun parseAttributesHandlesQuotedAndBarePairs() {
        val attrs = M3uParser.parseAttributes("""tvg-id="a b" group-title=Sports tvg-logo="http://x/y.png" """)
        assertEquals("a b", attrs["tvg-id"])
        assertEquals("Sports", attrs["group-title"])
        assertEquals("http://x/y.png", attrs["tvg-logo"])
    }
}
