package com.devcop.app.masque

import com.devcop.app.data.MasqueAccount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.net.ssl.HttpsURLConnection

object MasqueRegistrar {

    private const val REG_URL = "https://api.devices.cloudflare.com/v0a4471/reg"
    private const val REG_FALLBACK_URL = "https://api.cloudflareclient.com/v0a4471/reg"
    private const val USER_AGENT = "WARP for Android"
    private const val CLIENT_VERSION = "a-6.35-4471"

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Serializable
    private data class RegPostBody(
        val key: String,
        @SerialName("key_type") val keyType: String = "curve25519",
        @SerialName("tunnel_type") val tunnelType: String = "wireguard",
        @SerialName("install_id") val installId: String = "",
        @SerialName("fcm_token") val fcmToken: String = "",
        val tos: String,
        val model: String = "Android",
        @SerialName("serial_number") val serialNumber: String,
        @SerialName("os_version") val osVersion: String = "10",
        val locale: String = "en_US"
    )

    @Serializable
    private data class RegPatchBody(
        val key: String,
        @SerialName("key_type") val keyType: String = "secp256r1",
        @SerialName("tunnel_type") val tunnelType: String = "masque",
        val name: String = "devcop-vpn"
    )

    @Serializable
    private data class RegResponse(
        val id: String = "",
        val token: String = "",
        val config: RegConfig? = null
    )

    @Serializable
    private data class RegConfig(
        val peers: List<RegPeer> = emptyList(),
        @SerialName("interface") val iface: RegInterface? = null
    )

    @Serializable
    private data class RegPeer(
        @SerialName("public_key") val publicKey: String = "",
        val endpoint: RegEndpoint? = null
    )

    @Serializable
    private data class RegEndpoint(
        val v4: String = "",
        val v6: String = "",
        val ports: List<Int> = emptyList()
    )

    @Serializable
    private data class RegInterface(
        val addresses: RegAddresses? = null
    )

    @Serializable
    private data class RegAddresses(
        val v4: String = "",
        val v6: String = ""
    )

    suspend fun register(defaultEndpoint: String? = null): Result<MasqueAccount> =
        withContext(Dispatchers.IO) {
            runCatching {
                val rng = SecureRandom()
                val dummyKey = ByteArray(32).also { rng.nextBytes(it) }
                val serialBytes = ByteArray(8).also { rng.nextBytes(it) }

                val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                val nowIso = isoFormat.format(Date())

                val postPayload = json.encodeToString(
                    RegPostBody(
                        key = Base64.getEncoder().encodeToString(dummyKey),
                        tos = nowIso,
                        serialNumber = Base64.getEncoder().encodeToString(serialBytes)
                    )
                )

                val (activeBaseUrl, postRespText) = runCatching {
                    REG_URL to executeRequest(
                        url = REG_URL,
                        method = "POST",
                        body = postPayload,
                        bearerToken = null
                    )
                }.getOrElse {
                    REG_FALLBACK_URL to executeRequest(
                        url = REG_FALLBACK_URL,
                        method = "POST",
                        body = postPayload,
                        bearerToken = null
                    )
                }

                val postResp = json.decodeFromString<RegResponse>(postRespText)
                require(postResp.id.isNotBlank() && postResp.token.isNotBlank()) {
                    "Cloudflare registration returned empty device id or token"
                }

                // Step 2: Generate ECDSA NIST P-256 keypair and enroll MASQUE tunnel
                val keyPair = DerCertGenerator.generateEcP256KeyPair()
                val pubSpkiBase64 = DerCertGenerator.encodePublicKeyBase64(keyPair.public)
                val privPkcs8Base64 = DerCertGenerator.encodePrivateKeyBase64(keyPair.private)

                val patchPayload = json.encodeToString(RegPatchBody(key = pubSpkiBase64))
                val patchRespText = executeRequest(
                    url = "$activeBaseUrl/${postResp.id}",
                    method = "PATCH",
                    body = patchPayload,
                    bearerToken = postResp.token
                )
                val patchResp = json.decodeFromString<RegResponse>(patchRespText)
                val firstPeer = patchResp.config?.peers?.firstOrNull()
                val peerPem = firstPeer?.publicKey.orEmpty()
                val rawV4Endpoint = firstPeer?.endpoint?.v4.orEmpty()
                val rawV6Endpoint = firstPeer?.endpoint?.v6.orEmpty()
                val apiV4Host = AetherEndpoint.parse(rawV4Endpoint)?.host
                    ?: rawV4Endpoint.substringBefore(':').trim()
                val apiV6Host = AetherEndpoint.parse(rawV6Endpoint)?.host
                    ?: rawV6Endpoint.trim().removeSurrounding("[", "]")
                val apiPort = firstPeer?.endpoint?.ports?.firstOrNull() ?: 443
                val apiEndpoint = AetherEndpoint.of(apiV4Host, apiPort.toString())?.toString()
                    ?: AetherEndpoint.of(apiV6Host, apiPort.toString())?.toString()
                    ?: "162.159.198.2:443"

                val rawV4 = patchResp.config?.iface?.addresses?.v4.orEmpty()
                val rawV6 = patchResp.config?.iface?.addresses?.v6.orEmpty()

                val cleanV4 = rawV4.substringBefore('/').ifBlank { "172.16.0.2" }
                val cleanV6 = rawV6.substringBefore('/')

                require(peerPem.isNotBlank()) {
                    "Cloudflare MASQUE enrollment did not return peer public key"
                }

                val dateLabel = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
                val (_, initialCertBase64) = DerCertGenerator.resolveOrCreateClientCertificate(keyPair)

                MasqueAccount(
                    deviceId = postResp.id,
                    token = postResp.token,
                    privateKeyPkcs8Base64 = privPkcs8Base64,
                    publicKeySpkiBase64 = pubSpkiBase64,
                    peerPublicKeyPem = peerPem,
                    ipv4 = cleanV4,
                    ipv6 = cleanV6,
                    endpoint = defaultEndpoint?.let { AetherEndpoint.parse(it)?.toString() } ?: apiEndpoint,
                    createdAt = dateLabel,
                    clientCertDerBase64 = initialCertBase64.orEmpty()
                )
            }
        }

    private fun executeRequest(
        url: String,
        method: String,
        body: String,
        bearerToken: String?
    ): String {
        val conn = (URL(url).openConnection() as HttpsURLConnection).apply {
            requestMethod = method
            connectTimeout = 10_000
            readTimeout = 10_000
            doInput = true
            doOutput = true
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("CF-Client-Version", CLIENT_VERSION)
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
            if (!bearerToken.isNullOrBlank()) {
                setRequestProperty("Authorization", "Bearer $bearerToken")
            }
        }
        try {
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(body)
                writer.flush()
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = if (stream != null) {
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
            } else {
                ""
            }
            if (code !in 200..299) {
                throw IllegalStateException("Cloudflare API $method $code: ${text.ifBlank { conn.responseMessage.orEmpty() }}")
            }
            return text
        } finally {
            conn.disconnect()
        }
    }
}
