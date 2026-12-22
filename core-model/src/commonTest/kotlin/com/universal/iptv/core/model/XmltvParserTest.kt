package com.universal.iptv.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class XmltvParserTest {

    @Test
    fun parsesChannelsAndProgrammes() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tv>
              <channel id="ch1">
                <display-name>Channel One</display-name>
                <icon src="http://logo/1.png" />
              </channel>
              <channel id="ch2">
                <display-name><![CDATA[Two &amp; More]]></display-name>
              </channel>
              <programme start="20261222180000 +0000" stop="20261222190000 +0000" channel="ch1">
                <title>Evening News</title>
                <desc>Headlines &amp; weather</desc>
                <category>News</category>
              </programme>
              <programme start="20261222190000 +0000" stop="20261222200000 +0000" channel="ch1">
                <title>Late Show</title>
              </programme>
              <programme start="bad" stop="20261222210000 +0000" channel="ch2">
                <title>Dropped</title>
              </programme>
            </tv>
        """.trimIndent()
        val doc = XmltvParser.parse(xml)
        assertEquals(2, doc.channels.size)
        assertEquals("Channel One", doc.channels.first { it.id == "ch1" }.name)
        assertEquals("http://logo/1.png", doc.channels[0].iconUrl)
        assertEquals(2, doc.programs.size)

        val p = doc.programs[0]
        assertEquals("ch1", p.channelId)
        assertEquals("Evening News", p.title)
        assertEquals("Headlines & weather", p.description)
        assertEquals("News", p.category)
        assertEquals(3600_000L, p.endMs - p.startMs)
        assertEquals("Late Show", doc.programs[1].title)
    }

    @Test
    fun parseXmltvTimeHandlesOffsets() {
        val utc = XmltvParser.parseXmltvTime("20261222180000 +0000")
        val plusTwo = XmltvParser.parseXmltvTime("20261222200000 +0200")
        assertNotNull(utc)
        assertEquals(utc, plusTwo)
        assertNull(XmltvParser.parseXmltvTime("nonsense"))
    }

    @Test
    fun progressCallbackFires() {
        var calls = 0
        val xml = buildString {
            append("<tv>\n")
            for (i in 0 until 50) {
                append("<programme start=\"20261222180000 +0000\" stop=\"20261222190000 +0000\" channel=\"c\">\n")
                append("<title>Show $i</title>\n</programme>\n")
            }
            append("</tv>")
        }
        val doc = XmltvParser.parse(xml) { calls++ }
        assertEquals(50, doc.programs.size)
        assertTrue(calls >= 1)
    }
}
