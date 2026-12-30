package com.devcop.app.masque

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Nat64ConfigTest {

    @Test
    fun normalizePrefix_acceptsValidPrefixesWithOrWithoutSuffix() {
        assertEquals("64:ff9b::/96", Nat64Config.normalizePrefix("64:ff9b::/96"))
        assertEquals("64:ff9b::/96", Nat64Config.normalizePrefix("64:ff9b::"))
        assertEquals("64:ff9b::/96", Nat64Config.normalizePrefix("[64:FF9B:0:0:0:0:0:0]/96"))
        assertEquals("2001:67c:2b0::/96", Nat64Config.normalizePrefix("2001:67c:2b0::/96"))
        assertEquals("2001:67c:2960:6464::/96", Nat64Config.normalizePrefix("2001:67c:2960:6464::"))
        assertTrue(Nat64Config.PRESET_PREFIXES.all(Nat64Config::isValidPrefix))
    }

    @Test
    fun normalizePrefix_rejectsInvalidOrNon96Prefixes() {
        assertNull(Nat64Config.normalizePrefix(""))
        assertNull(Nat64Config.normalizePrefix("64:ff9b::/64"))
        assertNull(Nat64Config.normalizePrefix("64:ff9b::/128"))
        assertNull(Nat64Config.normalizePrefix("64:ff9b::1/96"))
        assertNull(Nat64Config.normalizePrefix("162.159.198.2"))
        assertNull(Nat64Config.normalizePrefix("nat64.example.com"))
        assertFalse(Nat64Config.isValidPrefix("64:ff9b::/48"))
    }

    @Test
    fun synthesizeAddress_convertsIpv4UsingRfc6052() {
        assertEquals(
            "64:ff9b::a29f:c602",
            Nat64Config.synthesizeAddress("162.159.198.2", nat64Enabled = true, nat64Prefix = "64:ff9b::/96")
        )
        assertEquals(
            "2001:67c:2b0::a29f:c602",
            Nat64Config.synthesizeAddress("162.159.198.2", nat64Enabled = true, nat64Prefix = "2001:67c:2b0::/96")
        )
        assertEquals(
            "64:ff9b::101:101",
            Nat64Config.synthesizeAddress("1.1.1.1", nat64Enabled = true, nat64Prefix = "64:ff9b::")
        )
        assertEquals("64:ff9b::a29f:c602", Nat64Config.previewSynthesis("64:ff9b::/96"))
    }

    @Test
    fun synthesizeAddress_leavesHostUnchangedWhenDisabledOrIpv6OrInvalidPrefix() {
        assertEquals(
            "162.159.198.2",
            Nat64Config.synthesizeAddress("162.159.198.2", nat64Enabled = false, nat64Prefix = "64:ff9b::/96")
        )
        assertEquals(
            "2606:4700:103::",
            Nat64Config.synthesizeAddress("2606:4700:103::", nat64Enabled = true, nat64Prefix = "64:ff9b::/96")
        )
        assertEquals(
            "162.159.198.2",
            Nat64Config.synthesizeAddress("162.159.198.2", nat64Enabled = true, nat64Prefix = "invalid")
        )
    }
}
