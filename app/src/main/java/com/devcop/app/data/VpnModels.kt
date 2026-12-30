package com.devcop.app.data

import com.devcop.app.masque.AetherEndpoint
import com.devcop.app.masque.MasqueTlsConfig
import com.devcop.app.masque.Nat64Config
import com.devcop.app.masque.SplitTunnelConfig
import kotlinx.serialization.Serializable

@Serializable
data class MasqueAccount(
    val deviceId: String,
    val token: String,
    val privateKeyPkcs8Base64: String,
    val publicKeySpkiBase64: String,
    val peerPublicKeyPem: String,
    val ipv4: String,
    val ipv6: String,
    val endpoint: String,
    val createdAt: String,
    val clientCertDerBase64: String = ""
)

@Serializable
data class MasqueKey(
    val id: String,
    val publicKey: String,
    val privateKey: String,
    val endpoint: String,
    val createdAt: String,
    val ipv4: String = "",
    val ipv6: String = ""
)

@Serializable
data class ScannedEndpoint(
    val ipAddress: String,
    val port: Int,
    val pingMs: Int,
    val packetLoss: Double,
    val speedMbps: Double,
    val isOptimal: Boolean,
    val protocol: String = "HTTP/3 & HTTP/2",
    val isFavorite: Boolean = false,
    val isCustom: Boolean = false
) {
    fun formattedEndpoint(): String = AetherEndpoint.formatHostPort(ipAddress, port)
}

@Serializable
data class VpnSettings(
    val themeMode: String = "System Default", // "System Default", "Dark", "Light"
    val accentColor: String = "Indigo",       // "Indigo", "Emerald", "Crimson", "Amber", "Blue"
    val language: String = "English",         // "English", "Persian"
    val protocolVersion: String = "HTTP/3 & HTTP/2", // "HTTP/3 MASQUE", "HTTP/2 MASQUE", "HTTP/3 & HTTP/2"
    val mtu: Int = 1280,
    val enableIPv6: Boolean = true,
    val nat64Enabled: Boolean = false,
    val nat64Prefix: String = Nat64Config.WELL_KNOWN_PREFIX,
    val masqueSni: String = MasqueTlsConfig.DEFAULT_MASQUE_SNI,
    val scanMode: String = "balanced",        // "turbo", "balanced", "verified", "thorough", "ironclad"
    val scanIpVersion: String = "both",       // "v4", "v6", "both"
    val scanTransport: String = "HTTP/2 MASQUE", // HTTP/2, HTTP/3, or automatic H3->H2 fallback
    val scanAddress: String = "162.159.198.255",
    val scanPort: String = "443",
    val zeroTrustScan: Boolean = false,
    val splitTunnelEnabled: Boolean = false,
    val splitTunnelMode: String = SplitTunnelConfig.MODE_BYPASS,
    val splitTunnelApps: Set<String> = emptySet()
)
