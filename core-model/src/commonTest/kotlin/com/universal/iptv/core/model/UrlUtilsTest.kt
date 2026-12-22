package com.universal.iptv.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UrlUtilsTest {

    @Test
    fun normalizesBaseUrl() {
        assertEquals("http://example.com:8080", UrlUtils.normalizeBase("example.com:8080/"))
        assertEquals("https://example.com", UrlUtils.normalizeBase("https://example.com//"))
        assertEquals("http://example.com", UrlUtils.normalizeBase("  http://example.com  "))
    }

    @Test
    fun validatesHttpUrls() {
        assertTrue(UrlUtils.isValidHttpUrl("http://example.com"))
        assertTrue(UrlUtils.isValidHttpUrl("https://example.com/path"))
        assertFalse(UrlUtils.isValidHttpUrl("ftp://example.com"))
        assertFalse(UrlUtils.isValidHttpUrl("http://"))
    }

    @Test
    fun encodesComponents() {
        assertEquals("a%20b%2Fc", UrlUtils.encodeComponent("a b/c"))
        assertEquals("user~1", UrlUtils.encodeComponent("user~1"))
    }
}
