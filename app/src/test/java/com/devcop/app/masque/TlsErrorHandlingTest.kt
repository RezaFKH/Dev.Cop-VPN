package com.devcop.app.masque

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import javax.net.ssl.SSLException

class TlsErrorHandlingTest {

    @Test
    fun isTlsRecordMacError_matchesReportedBoringSslMessage() {
        val reported = SSLException(
            "Read error: ssl=0xb400007457c8b988: Failure in SSL library, usually a protocol error " +
                "error:100003fc:SSL routines:OPENSSL_internal:SSLV3_ALERT_BAD_RECORD_MAC " +
                "(external/boringssl/src/ssl/tls_record.cc:491 0xb400007457ce2480:0x00000003)"
        )
        assertTrue(MasqueHttp2Tunnel.isTlsRecordMacError(reported))
    }

    @Test
    fun isTlsRecordMacError_matchesHexCodeAndNestedCause() {
        val hexOnly = SSLException("error:100003fc:SSL routines:OPENSSL_internal:unknown")
        val nested = IOException("Tunnel read failed", hexOnly)
        assertTrue(MasqueHttp2Tunnel.isTlsRecordMacError(nested))

        val decryptionFailed = SSLException("DECRYPTION_FAILED_OR_BAD_RECORD_MAC")
        assertTrue(MasqueHttp2Tunnel.isTlsRecordMacError(decryptionFailed))
    }

    @Test
    fun isTlsRecordMacError_rejectsUnrelatedErrors() {
        assertFalse(MasqueHttp2Tunnel.isTlsRecordMacError(null))
        assertFalse(MasqueHttp2Tunnel.isTlsRecordMacError(IOException("Connection reset by peer")))
        assertFalse(MasqueHttp2Tunnel.isTlsRecordMacError(SSLException("Handshake timed out")))
    }

    @Test
    fun formatUserFacingError_sanitizesBadRecordMacAndGenericBoringSsl() {
        val badRecordMac = SSLException(
            "Read error: ssl=0xb400007457c8b988: Failure in SSL library, usually a protocol error " +
                "error:100003fc:SSL routines:OPENSSL_internal:SSLV3_ALERT_BAD_RECORD_MAC " +
                "(external/boringssl/src/ssl/tls_record.cc:491 0xb400007457ce2480:0x00000003)"
        )
        val formattedMac = MasqueHttp2Tunnel.formatUserFacingError(badRecordMac)
        assertTrue(formattedMac.contains("BAD_RECORD_MAC"))
        assertFalse(formattedMac.contains("ssl=0x"))
        assertFalse(formattedMac.contains("external/boringssl"))

        val genericSsl = SSLException(
            "Read error: ssl=0xb4000074: Failure in SSL library, usually a protocol error " +
                "error:10000410:SSL routines:OPENSSL_internal:SSLV3_ALERT_HANDSHAKE_FAILURE " +
                "(external/boringssl/src/ssl/tls_record.cc:123)"
        )
        val formattedGeneric = MasqueHttp2Tunnel.formatUserFacingError(genericSsl)
        assertTrue(formattedGeneric.contains("SSLV3_ALERT_HANDSHAKE_FAILURE"))
        assertFalse(formattedGeneric.contains("ssl=0x"))
        assertFalse(formattedGeneric.contains("external/boringssl"))

        val noCodeSsl = SSLException("Failure in SSL library (external/boringssl/src/ssl/s3_pkt.cc:1)")
        val formattedNoCode = MasqueHttp2Tunnel.formatUserFacingError(noCodeSsl)
        assertFalse(formattedNoCode.contains("external/boringssl"))
        assertTrue(formattedNoCode.contains("interrupted", ignoreCase = true))
    }

    @Test
    fun formatUserFacingError_preservesNormalMessagesAndDefaultsBlank() {
        assertEquals(
            "Connection timed out",
            MasqueHttp2Tunnel.formatUserFacingError(IOException("Connection timed out"))
        )
        assertEquals(
            "MASQUE connection failed",
            MasqueHttp2Tunnel.formatUserFacingError(null)
        )
        assertEquals(
            "MASQUE connection failed",
            MasqueHttp2Tunnel.formatUserFacingError(IOException("   "))
        )
    }

    @Test
    fun selectChromeOrderedCiphers_respectsPreferChaCha20Flag() {
        val supported = arrayOf(
            "TLS_AES_128_GCM_SHA256",
            "TLS_AES_256_GCM_SHA384",
            "TLS_CHACHA20_POLY1305_SHA256",
            "TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256",
            "TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256",
            "TLS_ECDHE_ECDSA_WITH_CHACHA20_POLY1305_SHA256",
            "TLS_ECDHE_RSA_WITH_CHACHA20_POLY1305_SHA256"
        )

        val defaultOrder = MasqueTlsConfig.selectChromeOrderedCiphers(supported)
        assertEquals("TLS_AES_128_GCM_SHA256", defaultOrder.first())
        assertEquals(
            "TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256",
            defaultOrder.first { it.startsWith("TLS_ECDHE_") }
        )

        val chaChaOrder = MasqueTlsConfig.selectChromeOrderedCiphers(
            supported = supported,
            preferChaCha20 = true
        )
        assertEquals("TLS_CHACHA20_POLY1305_SHA256", chaChaOrder.first())
        assertEquals(
            "TLS_ECDHE_ECDSA_WITH_CHACHA20_POLY1305_SHA256",
            chaChaOrder.first { it.startsWith("TLS_ECDHE_") }
        )
        assertEquals(supported.size, chaChaOrder.toSet().size)
    }

    @Test
    fun extractConnectRejectionStatus_parsesDirectAndNestedStatuses() {
        val h2Rejected = IOException("MASQUE HTTP/2 CONNECT rejected with status 400")
        assertEquals(400, MasqueHttp2Tunnel.extractConnectRejectionStatus(h2Rejected))

        val nested = IOException("Connect failed", IOException("MASQUE HTTP/3 CONNECT rejected with status 502"))
        assertEquals(502, MasqueHttp2Tunnel.extractConnectRejectionStatus(nested))

        assertEquals(null, MasqueHttp2Tunnel.extractConnectRejectionStatus(IOException("Connection reset by peer")))
        assertEquals(null, MasqueHttp2Tunnel.extractConnectRejectionStatus(null))
    }

    @Test
    fun isTransientConnectError_classifiesRetryableAndPermanentFailures() {
        assertTrue(MasqueHttp2Tunnel.isTransientConnectError(IOException("MASQUE HTTP/2 CONNECT rejected with status 400")))
        assertTrue(MasqueHttp2Tunnel.isTransientConnectError(IOException("MASQUE HTTP/2 CONNECT rejected with status 429")))
        assertTrue(MasqueHttp2Tunnel.isTransientConnectError(IOException("MASQUE HTTP/2 CONNECT rejected with status 503")))
        assertTrue(MasqueHttp2Tunnel.isTransientConnectError(IOException("MASQUE HTTP/2 GOAWAY received")))
        assertTrue(MasqueHttp2Tunnel.isTransientConnectError(IOException("MASQUE HTTP/2 stream reset by peer")))
        assertTrue(MasqueHttp2Tunnel.isTransientConnectError(java.io.EOFException("Unexpected EOF")))
        assertTrue(MasqueHttp2Tunnel.isTransientConnectError(SSLException("SSLV3_ALERT_BAD_RECORD_MAC")))

        assertFalse(MasqueHttp2Tunnel.isTransientConnectError(null))
        assertFalse(MasqueHttp2Tunnel.isTransientConnectError(IOException("MASQUE HTTP/2 CONNECT rejected with status 401")))
        assertFalse(MasqueHttp2Tunnel.isTransientConnectError(IOException("MASQUE HTTP/2 CONNECT rejected with status 403")))
        assertFalse(MasqueHttp2Tunnel.isTransientConnectError(IOException("MASQUE HTTP/2 CONNECT rejected with status 404")))
        assertFalse(MasqueHttp2Tunnel.isTransientConnectError(IllegalArgumentException("Invalid endpoint")))
    }

    @Test
    fun formatUserFacingError_formatsStatus400And5xxClearly() {
        val h2400 = MasqueHttp2Tunnel.formatUserFacingError(IOException("MASQUE HTTP/2 CONNECT rejected with status 400"))
        assertTrue(h2400.contains("HTTP/2"))
        assertTrue(h2400.contains("400"))

        val h3400 = MasqueHttp2Tunnel.formatUserFacingError(IOException("MASQUE HTTP/3 CONNECT rejected with status 400"))
        assertTrue(h3400.contains("HTTP/3"))
        assertTrue(h3400.contains("400"))

        val h2503 = MasqueHttp2Tunnel.formatUserFacingError(IOException("MASQUE HTTP/2 CONNECT rejected with status 503"))
        assertTrue(h2503.contains("temporary error", ignoreCase = true))
        assertTrue(h2503.contains("503"))
    }
}
