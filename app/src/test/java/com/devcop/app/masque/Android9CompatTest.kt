package com.devcop.app.masque

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.kwik.core.QuicClientConnection

class Android9CompatTest {

    @Test
    fun `qpack encodes masque connect headers cleanly`() {
        val block = QpackSupport.encodeRequestHeaders(
            listOf(
                ":method" to "CONNECT",
                ":protocol" to "cf-connect-ip",
                ":scheme" to "https",
                ":authority" to "cloudflareaccess.com",
                ":path" to "/",
                "capsule-protocol" to "?1",
                "user-agent" to ""
            )
        )
        // Starts with Required Insert Count = 0, Delta Base = 0
        assertEquals(0x00.toByte(), block[0])
        assertEquals(0x00.toByte(), block[1])
        // :method=CONNECT is static index 15 -> 0xC0 | 15 = 0xCF
        assertEquals(0xCF.toByte(), block[2])
        // Contains literal :protocol and capsule-protocol strings
        val asAscii = String(block, Charsets.US_ASCII)
        assertTrue(asAscii.contains(":protocol"))
        assertTrue(asAscii.contains("cf-connect-ip"))
        assertTrue(asAscii.contains("cloudflareaccess.com"))
        assertTrue(asAscii.contains("capsule-protocol"))
        assertTrue(asAscii.contains("?1"))
    }

    @Test
    fun `qpack decodes static, literal, and huffman status codes safely`() {
        // Static index 25 (:status: 200) -> 0x80 | 0x40 | 25 = 0xD9
        assertEquals(200, QpackSupport.decodeStatusCode(byteArrayOf(0x00, 0x00, 0xD9.toByte())))
        // Static index 27 (:status: 404) -> 0x80 | 0x40 | 27 = 0xDB
        assertEquals(404, QpackSupport.decodeStatusCode(byteArrayOf(0x00, 0x00, 0xDB.toByte())))
        // Static index 64 (:status: 204) -> 0xFF, (64 - 63) = 0x01
        assertEquals(204, QpackSupport.decodeStatusCode(byteArrayOf(0x00, 0x00, 0xFF.toByte(), 0x01)))
        // Static index 68 (:status: 403) -> 0xFF, (68 - 63) = 0x05
        assertEquals(403, QpackSupport.decodeStatusCode(byteArrayOf(0x00, 0x00, 0xFF.toByte(), 0x05)))

        // Literal with static name ref (index 25 = :status -> 0x50 | 15 = 0x5F, 25 - 15 = 10 = 0x0A), Huffman "200" (0x82, 0x10, 0x01)
        assertEquals(
            200,
            QpackSupport.decodeStatusCode(
                byteArrayOf(0x00, 0x00, 0x5F, 0x0A, 0x82.toByte(), 0x10, 0x01)
            )
        )

        // Literal with literal name ":status" (length 7 == 3-bit prefix mask -> 0x27, 0x00) = "429"
        val literalStatus = byteArrayOf(
            0x00, 0x00,
            0x27, 0x00, // 001 | N=0 | H=0 | NameLen=7 (requires 0x00 continuation)
            ':'.code.toByte(), 's'.code.toByte(), 't'.code.toByte(), 'a'.code.toByte(),
            't'.code.toByte(), 'u'.code.toByte(), 's'.code.toByte(),
            0x03, // H=0, len=3
            '4'.code.toByte(), '2'.code.toByte(), '9'.code.toByte()
        )
        assertEquals(429, QpackSupport.decodeStatusCode(literalStatus))

        // Skips non-status header before static :status 200
        val mixed = byteArrayOf(
            0x00, 0x00,
            0x24, 'x'.code.toByte(), '-'.code.toByte(), 'i'.code.toByte(), 'd'.code.toByte(),
            0x01, '1'.code.toByte(),
            0xD9.toByte()
        )
        assertEquals(200, QpackSupport.decodeStatusCode(mixed))

        // Truncated / malformed inputs return 0 cleanly
        assertEquals(0, QpackSupport.decodeStatusCode(byteArrayOf()))
        assertEquals(0, QpackSupport.decodeStatusCode(byteArrayOf(0x00, 0x00, 0xFF.toByte())))
        assertEquals(0, QpackSupport.decodeStatusCode(byteArrayOf(0x00, 0x00, 0x27, 'a'.code.toByte())))
    }

    @Test
    fun `alpn wire format encodes length-prefixed protocol list`() {
        val encoded = MasqueTlsConfig.encodeAlpnProtocolsWireFormat(arrayOf("h2", "http/1.1"))
        val expected = byteArrayOf(
            2, 'h'.code.toByte(), '2'.code.toByte(),
            8, 'h'.code.toByte(), 't'.code.toByte(), 't'.code.toByte(), 'p'.code.toByte(),
            '/'.code.toByte(), '1'.code.toByte(), '.'.code.toByte(), '1'.code.toByte()
        )
        assertArrayEquals(expected, encoded)

        val filtered = MasqueTlsConfig.encodeAlpnProtocolsWireFormat(arrayOf("", "h2"))
        assertArrayEquals(byteArrayOf(2, 'h'.code.toByte(), '2'.code.toByte()), filtered)
    }

    @Test
    fun `h3 profile and agent15 platform mapping configure cleanly without errors`() {
        MasqueTlsConfig.ensureAgent15PlatformMapping()
        val builder = QuicClientConnection.newBuilder()
            .host("www.cloudflare.com")
            .proxy("162.159.198.2")
            .port(443)
        MasqueTlsConfig.applyChromeH3Profile(builder)
        assertTrue(MasqueTlsConfig.CHROME_TLS13_CIPHERS.contains("TLS_AES_128_GCM_SHA256"))
    }
}
