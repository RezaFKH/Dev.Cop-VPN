package com.devcop.app.masque

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests mirroring PattNG's AetherEndpointTest.kt plus edge cases for port/IP canonicalization.
 */
class AetherEndpointTest {

    @Test
    fun `of accepts valid IPv4 host and port`() {
        val ep = AetherEndpoint.of("162.159.198.2", "443")
        assertEquals(AetherEndpoint("162.159.198.2", 443), ep)
        assertEquals("162.159.198.2:443", ep.toString())
    }

    @Test
    fun `of trims surrounding brackets and compresses IPv6 to RFC 5952`() {
        val ep = AetherEndpoint.of("[2606:4700:0103:0000:0000:0000:0000:0001]", "443")
        assertEquals(AetherEndpoint("2606:4700:103::1", 443), ep)
        assertEquals("[2606:4700:103::1]:443", ep.toString())
    }

    @Test
    fun `of accepts IPv4-mapped IPv6 addresses`() {
        val ep = AetherEndpoint.of("::ffff:162.159.192.1", "8443")
        assertEquals(AetherEndpoint("::ffff:a29f:c001", 8443), ep)
        assertEquals("[::ffff:a29f:c001]:8443", ep.toString())
    }

    @Test
    fun `of accepts Persian and Arabic-Indic digits`() {
        val ep = AetherEndpoint.of("۱۶۲.۱۵۹.۱۹۸.۱", "۴۴۳")
        assertEquals(AetherEndpoint("162.159.198.1", 443), ep)
        assertEquals("162.159.198.1:443", ep.toString())
    }

    @Test
    fun `of rejects domains, leading zeroes, IPv6 zone IDs, and invalid ports`() {
        assertNull(AetherEndpoint.of("www.cloudflare.com", "443"))
        assertNull(AetherEndpoint.of("162.159.01.1", "443"))
        assertNull(AetherEndpoint.of("fe80::1%wlan0", "443"))
        assertNull(AetherEndpoint.of("162.159.198.1", "0"))
        assertNull(AetherEndpoint.of("162.159.198.1", "65536"))
        assertNull(AetherEndpoint.of("162.159.198.1", ""))
        assertNull(AetherEndpoint.of(" ", "443"))
    }

    @Test
    fun `parse requires bracketed IPv6 and valid host port pair`() {
        assertEquals(AetherEndpoint("162.159.199.1", 1701), AetherEndpoint.parse(" 162.159.199.1:1701 "))
        assertEquals(AetherEndpoint("2606:4700:103::1", 443), AetherEndpoint.parse("[2606:4700:103::1]:443"))
        assertNull(AetherEndpoint.parse("2606:4700:103::1:443"))
        assertNull(AetherEndpoint.parse("162.159.198.2"))
        assertNull(AetherEndpoint.parse(":443"))
    }

    @Test
    fun `isIpLiteral identifies literals accurately`() {
        assertTrue(AetherEndpoint.isIpLiteral("162.159.198.2"))
        assertTrue(AetherEndpoint.isIpLiteral("[2606:4700:103::1]"))
        assertFalse(AetherEndpoint.isIpLiteral("www.cloudflare.com"))
    }
}
