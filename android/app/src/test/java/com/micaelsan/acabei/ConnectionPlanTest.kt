package com.micaelsan.acabei

import com.micaelsan.acabei.data.ConnectionPlan
import org.junit.Assert.assertEquals
import org.junit.Test

class ConnectionPlanTest {
    @Test
    fun includes_stored_ipv6_even_before_hub_announces_it() {
        val urls = ConnectionPlan.candidates(
            lanUrl = "http://192.168.3.14:4747",
            publicUrl = "",
            announcedIpv6Url = null,
            storedIpv6Url = "http://[2804:a8c::1]:4747",
        )
        assertEquals(
            listOf("http://192.168.3.14:4747", "http://[2804:a8c::1]:4747"),
            urls,
        )
    }

    @Test
    fun ignores_blank_and_duplicate_candidates() {
        val urls = ConnectionPlan.candidates(
            lanUrl = "http://192.168.3.14:4747",
            publicUrl = "http://192.168.3.14:4747",
            announcedIpv6Url = " ",
            storedIpv6Url = "",
        )
        assertEquals(listOf("http://192.168.3.14:4747"), urls)
    }

    @Test
    fun prioritizes_active_endpoint_and_pushes_failures_back() {
        val urls = ConnectionPlan.candidates(
            lanUrl = "http://192.168.3.14:4747",
            publicUrl = "http://203.0.113.5:4747",
            announcedIpv6Url = "http://[2804:a8c::2]:4747",
            storedIpv6Url = "http://[2804:a8c::1]:4747",
            activeUrl = "http://203.0.113.5:4747",
            failures = mapOf(
                "http://192.168.3.14:4747" to 200L,
                "http://[2804:a8c::2]:4747" to 100L,
            ),
        )
        assertEquals(
            listOf(
                "http://203.0.113.5:4747",
                "http://[2804:a8c::1]:4747",
                "http://[2804:a8c::2]:4747",
                "http://192.168.3.14:4747",
            ),
            urls,
        )
    }
}
