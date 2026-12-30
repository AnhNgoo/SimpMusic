package com.maxrave.simpmusic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class UpdateDiscoveryTest {
    @Test
    fun discoveredPrivateAddressKeepsCanonicalTlsHostname() {
        val address = InetAddress.getByName("192.168.8.25")
        val endpoint = discoveredUpdateEndpoint(address, 8443)!!
        assertEquals("https://agplayer-update.local:8443", endpoint.origin)
        assertEquals(address, endpoint.address)
    }

    @Test
    fun rejectsPublicLoopbackAndInvalidPortAdvertisements() {
        for (host in listOf("8.8.8.8", "127.0.0.1", "224.0.0.251", "::1")) {
            assertEquals(null, discoveredUpdateEndpoint(InetAddress.getByName(host), 8443))
        }
        assertEquals(null, discoveredUpdateEndpoint(InetAddress.getByName("192.168.8.25"), 0))
    }

    @Test
    fun autoOfferDoesNotRepeatDismissedOrInstalledBuilds() {
        assertTrue(shouldOfferUpdate(73, 72, 0))
        assertFalse(shouldOfferUpdate(73, 72, 73))
        assertFalse(shouldOfferUpdate(72, 72, 0))
        assertFalse(shouldOfferUpdate(71, 72, 0))
        assertTrue(shouldOfferUpdate(74, 72, 73))
    }
}
