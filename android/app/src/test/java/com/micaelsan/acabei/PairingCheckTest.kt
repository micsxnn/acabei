package com.micaelsan.acabei

import com.micaelsan.acabei.data.HubHttpException
import com.micaelsan.acabei.data.PairingCheck
import com.micaelsan.acabei.util.Pairing
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingCheckTest {
    @Test
    fun orders_pairing_endpoints_without_duplicates() {
        val pairing = Pairing(
            host = "192.168.0.10",
            port = 4747,
            token = "tok",
            publicUrl = "http://203.0.113.5:4747",
            ipv6Url = "http://[2001:db8::1]:4747",
        )
        assertEquals(
            listOf(
                "http://192.168.0.10:4747",
                "http://203.0.113.5:4747",
                "http://[2001:db8::1]:4747",
            ),
            PairingCheck.endpoints(pairing),
        )
        val duplicate = Pairing(
            host = "192.168.0.10",
            port = 4747,
            token = "tok",
            publicUrl = "http://192.168.0.10:4747",
        )
        assertEquals(listOf("http://192.168.0.10:4747"), PairingCheck.endpoints(duplicate))
    }

    @Test
    fun explains_auth_failure_and_network_failure() {
        assertTrue(PairingCheck.failureMessage(HubHttpException(401, "token")).contains("recusou o token"))
        assertTrue(PairingCheck.failureMessage(HubHttpException(500, "erro")).contains("500"))
        assertTrue(PairingCheck.failureMessage(IOException("offline")).contains("Não consegui conectar"))
        assertTrue(PairingCheck.failureMessage(null).contains("Não consegui conectar"))
    }
}
