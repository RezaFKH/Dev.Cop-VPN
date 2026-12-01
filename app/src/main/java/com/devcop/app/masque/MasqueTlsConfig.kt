/*
 * MASQUE TLS configuration, SNI rules, SPKI pins, and Chrome fingerprint alignment adapted from
 * Aether (CluvexStudio, GNU AGPL-3.0, commit d58f9d568083129ce2c767c85054021eb3ee6a38) and PattNG.
 */
package com.devcop.app.masque

import android.net.ssl.SSLSockets
import android.os.Build
import tech.kwik.agent15.TlsConstants
import tech.kwik.core.QuicClientConnection
import java.security.KeyPairGenerator
import java.util.Locale
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLSocket

object MasqueTlsConfig {

    /** Default MASQUE ClientHello SNI matching Aether consts::DEFAULT_MASQUE_SNI & PattNG. */
    const val DEFAULT_MASQUE_SNI = "www.cloudflare.com"

    /** Legacy WARP client CONNECT SNI (still recognized for SAN trust verification). */
    const val LEGACY_CONNECT_SNI = "consumer-masque.cloudflareclient.com"

    /** Inner HTTP CONNECT :authority host (matches Aether consts::CONNECT_URI). */
    const val MASQUE_AUTHORITY = "cloudflareaccess.com"
    const val MASQUE_PATH = "/"

    /**
     * Exact SHA-256 SPKI hashes from Aether consts::MASQUE_PINS (commit d58f9d56...).
     */
    val MASQUE_PIN_HEX_LIST: List<String> = listOf(
        "eb591b36ab26ba617e98371918c10bcdeae3742db6e76543f94be524dce1d555",
        "2a38b69b256696c09a11fbf1474fe3902363633ab00dd9c297b2de649b72d72e",
        "3fbb1d7452d32b3881eb4b5d48421445b6b9d8f5225959f033532d502637b040"
    )

    val MASQUE_SPKI_PINS_SHA256: List<ByteArray> = MASQUE_PIN_HEX_LIST.map(::hexToBytes)

    /** Chrome TLS 1.3 cipher suite order used by BoringSSL on AES-accelerated CPUs. */
    val CHROME_TLS13_CIPHERS: List<String> = listOf(
        "TLS_AES_128_GCM_SHA256",
        "TLS_AES_256_GCM_SHA384",
        "TLS_CHACHA20_POLY1305_SHA256"
    )

    /**
     * Chrome TLS 1.2 cipher suite preference order matching AetherFingerprint.CHROME
     * ("ALL:!aPSK:!ECDSA+SHA1:!3DES": c02b c02f c02c c030 cca9 cca8 c013 c014 009c 009d 002f 0035).
     */
    val CHROME_TLS12_CIPHERS: List<String> = listOf(
        "TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256",
        "TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256",
        "TLS_ECDHE_ECDSA_WITH_AES_256_GCM_SHA384",
        "TLS_ECDHE_RSA_WITH_AES_256_GCM_SHA384",
        "TLS_ECDHE_ECDSA_WITH_CHACHA20_POLY1305_SHA256",
        "TLS_ECDHE_RSA_WITH_CHACHA20_POLY1305_SHA256",
        "TLS_ECDHE_RSA_WITH_AES_128_CBC_SHA",
        "TLS_ECDHE_RSA_WITH_AES_256_CBC_SHA",
        "TLS_RSA_WITH_AES_128_GCM_SHA256",
        "TLS_RSA_WITH_AES_256_GCM_SHA384",
        "TLS_RSA_WITH_AES_128_CBC_SHA",
        "TLS_RSA_WITH_AES_256_CBC_SHA"
    )

    /**
     * Documents the gap between PattNG's AetherFingerprint.CHROME (BoringSSL native binary)
     * and Android's managed Conscrypt / Kwik agent15 TLS stacks.
     */
    const val ANDROID_GREASE_LIMITATION_NOTE =
        "Android Conscrypt SSLSocket and Kwik agent15 do not expose BoringSSL hooks for GREASE " +
            "signature algorithms (SSL_CTX_set_grease_sigalgs_enabled), GREASE extensions/groups/ciphers, " +
            "ML-DSA sigalgs, X25519MLKEM768 key exchange, ALPS (0x44cd), Brotli cert compression, " +
            "trust_anchors (0xca34), server_padding (6000), ECH GREASE, or extension permutation " +
            "without bundling native BoringSSL (libaether.so). Pure-Kotlin alignment configures " +
            "Chrome's TLS 1.3/1.2 cipher order, ALPN (h2, http/1.1), SNI (www.cloudflare.com), " +
            "session tickets, and available X25519/P-256/P-384 groups without unsafe native/dlopen hooks."

    /**
     * Validates an optional MASQUE SNI override using Aether's `quic::masque_sni_of` rules:
     * blank -> DEFAULT_MASQUE_SNI, strip at most one trailing dot, reject IP literals and invalid labels.
     */
    fun masqueSniOf(raw: String?): Result<String> {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return Result.success(DEFAULT_MASQUE_SNI)
        val normalized = if (trimmed.endsWith('.')) trimmed.dropLast(1) else trimmed
        if (normalized.isEmpty() || normalized.endsWith('.') ||
            AetherEndpoint.isIpLiteral(normalized) || !isValidDomain(normalized)
        ) {
            return Result.failure(IllegalArgumentException("--masque-sni: $trimmed is no domain name"))
        }
        return Result.success(normalized.lowercase(Locale.ROOT))
    }

    fun masqueSniOrDefault(raw: String?): String =
        masqueSniOf(raw).getOrDefault(DEFAULT_MASQUE_SNI)

    internal fun isValidDomain(domain: String): Boolean {
        if (domain.length !in 1..253 || '.' !in domain) return false
        val labels = domain.split('.')
        if (labels.any { it.isEmpty() || it.length > 63 }) return false
        return labels.all { label ->
            val first = label.first()
            val last = label.last()
            first.isLetterOrDigit() && last.isLetterOrDigit() &&
                label.all { ch -> ch.isLetterOrDigit() || ch == '-' || ch == '_' }
        }
    }

    fun selectChromeOrderedCiphers(supported: Array<String>): Array<String> {
        val supportedSet = supported.toHashSet()
        val ordered = mutableListOf<String>()
        for (suite in CHROME_TLS13_CIPHERS + CHROME_TLS12_CIPHERS) {
            if (suite in supportedSet && suite !in ordered) {
                ordered.add(suite)
            }
        }
        return if (ordered.isNotEmpty()) ordered.toTypedArray() else supported
    }

    fun applyChromeH2TlsProfile(
        sslSocket: SSLSocket,
        sni: String,
        alpn: Array<String> = arrayOf("h2", "http/1.1")
    ) {
        val supportedProtocols = sslSocket.supportedProtocols.toSet()
        val wantedProtocols = listOf("TLSv1.3", "TLSv1.2").filter { it in supportedProtocols }
        if (wantedProtocols.isNotEmpty()) {
            sslSocket.enabledProtocols = wantedProtocols.toTypedArray()
        }

        sslSocket.enabledCipherSuites = selectChromeOrderedCiphers(sslSocket.supportedCipherSuites)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                if (SSLSockets.isSupportedSocket(sslSocket)) {
                    SSLSockets.setUseSessionTickets(sslSocket, true)
                }
            }
        }

        val resolvedSni = masqueSniOrDefault(sni)
        sslSocket.sslParameters = sslSocket.sslParameters.apply {
            serverNames = listOf(SNIHostName(resolvedSni))
            applicationProtocols = alpn
        }
    }

    fun applyChromeH3Profile(builder: QuicClientConnection.Builder): QuicClientConnection.Builder {
        builder
            .cipherSuite(TlsConstants.CipherSuite.TLS_AES_128_GCM_SHA256)
            .cipherSuite(TlsConstants.CipherSuite.TLS_AES_256_GCM_SHA384)
            .cipherSuite(TlsConstants.CipherSuite.TLS_CHACHA20_POLY1305_SHA256)

        val x25519Supported = isX25519JcaSupported()
        val supported = if (x25519Supported) {
            listOf(
                TlsConstants.NamedGroup.x25519,
                TlsConstants.NamedGroup.secp256r1,
                TlsConstants.NamedGroup.secp384r1
            )
        } else {
            listOf(
                TlsConstants.NamedGroup.secp256r1,
                TlsConstants.NamedGroup.secp384r1
            )
        }
        val keyShares = if (x25519Supported) {
            listOf(TlsConstants.NamedGroup.x25519)
        } else {
            listOf(TlsConstants.NamedGroup.secp256r1)
        }
        return builder
            .supportedGroups(supported)
            .preferredGroups(keyShares)
    }

    fun isX25519JcaSupported(): Boolean = runCatching {
        KeyPairGenerator.getInstance("X25519")
        true
    }.getOrDefault(false)

    private fun hexToBytes(hex: String): ByteArray {
        val len = hex.length / 2
        return ByteArray(len) { i ->
            hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }
}
