package com.micaelsan.acabei

import com.micaelsan.acabei.util.AcabeiUrls
import com.micaelsan.acabei.util.Pairing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AcabeiUrlsTest {
    @Test
    fun parses_pairing_link() {
        val pairing = AcabeiUrls.parsePairing(
            "acabei://pair?host=192.168.3.14&port=4747&token=UIX9k0NfITkr",
        )
        assertEquals(Pairing("192.168.3.14", 4747, "UIX9k0NfITkr"), pairing)
    }

    @Test
    fun pairing_defaults_port_and_decodes_token() {
        val pairing = AcabeiUrls.parsePairing("acabei://pair?host=hub.local&token=a%20b")
        assertEquals(4747, pairing?.port)
        assertEquals("a b", pairing?.token)
    }

    @Test
    fun keeps_ipv6_brackets_in_server_and_websocket_urls() {
        assertEquals(
            "http://[2804:a8c:5c3:bf98::3]:4747",
            AcabeiUrls.normalizeServerUrl("http://[2804:a8c:5c3:bf98::3]:4747/"),
        )
        assertEquals(
            "ws://[2804:a8c:5c3:bf98::3]:4747/ws?token=abc",
            AcabeiUrls.websocketUrl("http://[2804:a8c:5c3:bf98::3]:4747", "abc"),
        )
    }

    @Test
    fun pairing_with_ipv6_builds_direct_ipv6_url() {
        val pairing = AcabeiUrls.parsePairing(
            "acabei://pair?host=192.168.3.14&port=4747&token=abc&ipv6=2804%3Aa8c%3A%3A1%2C2804%3Aa8c%3A%3A2",
        )
        val direct = pairing?.ipv6Url
        org.junit.Assert.assertNotNull(direct)
        assertEquals("http://[2804:a8c::1]:4747", direct)
    }

    @Test
    fun rejects_other_links() {
        assertNull(AcabeiUrls.parsePairing("https://pair?host=x&token=y"))
        assertNull(AcabeiUrls.parsePairing("acabei://event?id=1"))
        assertNull(AcabeiUrls.parsePairing("acabei://pair?host=x"))
        assertNull(AcabeiUrls.parsePairing(null))
    }

    @Test
    fun normalizes_server_url() {
        assertEquals("http://192.168.3.14:4747", AcabeiUrls.normalizeServerUrl("192.168.3.14"))
        assertEquals("http://192.168.3.14:4747", AcabeiUrls.normalizeServerUrl(" http://192.168.3.14/ "))
        assertEquals("https://hub.local:8443", AcabeiUrls.normalizeServerUrl("https://hub.local:8443/"))
        assertNull(AcabeiUrls.normalizeServerUrl("   "))
    }

    @Test
    fun builds_websocket_and_browser_urls() {
        assertEquals(
            "ws://192.168.3.14:4747/ws?token=abc",
            AcabeiUrls.websocketUrl("192.168.3.14", "abc"),
        )
        assertEquals(
            "wss://hub.local:8443/ws?token=abc",
            AcabeiUrls.websocketUrl("https://hub.local:8443", "abc"),
        )
        assertEquals(
            "http://192.168.3.14:4747/#token=abc",
            AcabeiUrls.browserUrl("192.168.3.14", "abc"),
        )
    }
}
