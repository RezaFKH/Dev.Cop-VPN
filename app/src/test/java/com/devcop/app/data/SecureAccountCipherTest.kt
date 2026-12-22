package com.devcop.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.AEADBadTagException
import javax.crypto.KeyGenerator

class SecureAccountCipherTest {

    private fun testAesKey() = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    @Test
    fun `encrypt and decrypt roundtrip preserves json credentials`() {
        val key = testAesKey()
        val sampleJson = """{"deviceId":"abc-123","token":"tok-xyz","endpoint":"162.159.198.2:443"}"""

        val encrypted = SecureAccountCipher.encrypt(sampleJson, key)
        assertTrue(SecureAccountCipher.isEncrypted(encrypted))
        assertFalse(encrypted.contains("tok-xyz"))

        val decrypted = SecureAccountCipher.decrypt(encrypted, key)
        assertEquals(sampleJson, decrypted)
    }

    @Test
    fun `encrypt produces distinct ciphertext due to random iv`() {
        val key = testAesKey()
        val sample = """{"deviceId":"same","token":"same"}"""

        val first = SecureAccountCipher.encrypt(sample, key)
        val second = SecureAccountCipher.encrypt(sample, key)
        assertNotEquals(first, second)
        assertEquals(sample, SecureAccountCipher.decrypt(first, key))
        assertEquals(sample, SecureAccountCipher.decrypt(second, key))
    }

    @Test
    fun `legacy plaintext json is not treated as encrypted`() {
        val legacy = """{"deviceId":"legacy","token":"secret"}"""
        assertFalse(SecureAccountCipher.isEncrypted(legacy))
    }

    @Test(expected = AEADBadTagException::class)
    fun `decrypt rejects wrong key`() {
        val encrypted = SecureAccountCipher.encrypt("secret-payload", testAesKey())
        SecureAccountCipher.decrypt(encrypted, testAesKey())
    }
}
