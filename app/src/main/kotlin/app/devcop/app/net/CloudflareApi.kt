package app.devcop.app.net

import org.json.JSONObject
import app.devcop.app.model.WarpDeviceConfig
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class CloudflareApiException(val httpCode: Int, message: String) : Exception(message)

/**
 * Client for the undocumented WARP registration API used by the official apps
 * (and by usque/wgcf). Two calls are needed:
 *
 *  1. [register] — creates an anonymous device registration (WireGuard-typed key,
 *     switches the account to MASQUE on enrollment).
 *  2. [enrollMasqueKey] — PATCH that swaps in a fresh ECDSA P-256 key pair.
 *
 * Terms of Service acceptance is enforced by the caller UI; this class never
 * registers without the `acceptTos` flag set to true.
 */
object CloudflareApi {

    private const val API_URL = "https://api.cloudflareclient.com"
    private const val API_VERSION = "v0a4471"
    private const val USER_AGENT = "WARP for Android"
    private const val CLIENT_VERSION = "a-6.35-4471"
    private const val CONTENT_TYPE = "application/json; charset=UTF-8"

    /** Full registration flow: POST /reg then PATCH /reg/{id}. Returns the enrolled config. */
    fun register(model: String, locale: String, acceptTos: Boolean): WarpDeviceConfig {
        require(acceptTos) { "Cloudflare Terms of Service must be accepted before registration" }

        // Step 1 — anonymous registration with a random 32-byte WireGuard-like key.
        val wgKey = ByteArray(32)
        SECURE_RANDOM.nextBytes(wgKey)
        val serial = ByteArray(8).also { SECURE_RANDOM.nextBytes(it) }
            .joinToString("") { "%02x".format(it) }

        val regBody = JSONObject().apply {
            put("key", base64(wgKey))
            put("install_id", "")
            put("fcm_token", "")
            put("tos", cfTime())
            put("model", model)
            put("serial_number", serial)
            put("os_version", "")
            put("key_type", "curve25519")
            put("tunnel_type", "wireguard")
            put("locale", locale)
        }

        val registration = request("POST", "$API_URL/$API_VERSION/reg", regBody, bearer = null)
        val deviceId = registration.getString("id")
        val token = registration.optString("token")
        require(token.isNotEmpty()) { "Registration response did not include a device token" }

        // Step 2 — generate the MASQUE ECDSA P-256 key pair and enroll it.
        val (privateSec1, publicPkix) = generateP256()
        val enrollBody = JSONObject().apply {
            put("key", base64(publicPkix))
            put("key_type", "secp256r1")
            put("tunnel_type", "masque")
            put("name", model.ifBlank { "Dev.Cop VPN" })
        }

        val enrolled = request(
            "PATCH", "$API_URL/$API_VERSION/reg/$deviceId", enrollBody, bearer = token,
        )

        val peer = enrolled.getJSONObject("config").getJSONArray("peers").getJSONObject(0)
        val addresses = enrolled.getJSONObject("config").getJSONObject("interface").getJSONObject("addresses")

        return WarpDeviceConfig(
            privateKeySec1Base64 = base64(privateSec1),
            endpointV4 = stripPortSuffix(peer.getJSONObject("endpoint").getString("v4")),
            endpointV6 = stripIpv6Brackets(peer.getJSONObject("endpoint").optString("v6")),
            endpointPubKeyPem = peer.getString("public_key"),
            deviceId = enrolled.optString("id", deviceId),
            accessToken = token, // the PATCH response carries no token; keep the registration one
            ipv4 = addresses.getString("v4"),
            ipv6 = addresses.optString("v6"),
        )
    }

    /** Best-effort remote device deletion (used by "Reset identity"). Returns false on any failure. */
    fun deleteDevice(deviceId: String, accessToken: String): Boolean = try {
        request("DELETE", "$API_URL/$API_VERSION/reg/$deviceId", body = null, bearer = accessToken)
        true
    } catch (_: Exception) {
        false
    }

    // ---- internals -------------------------------------------------------

    private val SECURE_RANDOM = SecureRandom()

    private fun generateP256(): Pair<ByteArray, ByteArray> {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"), SECURE_RANDOM)
        val pair = kpg.generateKeyPair()
        val priv = pair.private as ECPrivateKey
        val pub = pair.public as ECPublicKey
        return Pair(EcUtil.marshalSec1PrivateKey(priv.s, pub), pub.encoded)
    }

    private fun request(method: String, url: String, body: JSONObject?, bearer: String?): JSONObject {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 20_000
            doInput = true
            doOutput = body != null
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("CF-Client-Version", CLIENT_VERSION)
            setRequestProperty("Content-Type", CONTENT_TYPE)
            setRequestProperty("Connection", "Keep-Alive")
            if (bearer != null) setRequestProperty("Authorization", "Bearer $bearer")
        }

        if (body != null) {
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        }

        val code = try {
            connection.responseCode
        } catch (e: IOException) {
            throw CloudflareApiException(-1, "Network request failed: ${e.message}")
        }

        val raw = readStream(connection)
        if (code != HttpURLConnection.HTTP_OK) {
            val message = runCatching { JSONObject(raw).optString("error", raw) }.getOrDefault(raw)
            throw CloudflareApiException(code, "HTTP $code: ${message.take(200)}")
        }
        return if (raw.isBlank()) JSONObject() else JSONObject(raw)
    }

    private fun readStream(connection: HttpURLConnection): String {
        val stream = connection.errorStream ?: runCatching { connection.inputStream }.getOrNull()
        if (stream == null) return ""
        val out = ByteArrayOutputStream()
        stream.use { input -> input.copyTo(out) }
        return out.toString(Charsets.UTF_8.name())
    }

    private fun base64(bytes: ByteArray): String =
        android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)

    /** "2006-01-02T15:04:05.000-07:00" with a colon-separated offset, like Go's reference layout. */
    private fun cfTime(): String = SimpleDateFormat(
        "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
        Locale.US,
    ).apply {
        timeZone = TimeZone.getDefault()
    }.format(Date())

    /** usque strips a trailing ":0" port suffix from the endpoint returned by the API. */
    internal fun stripPortSuffix(endpoint: String): String =
        if (endpoint.endsWith(":0")) endpoint.dropLast(2) else endpoint

    /** Converts "[2606:4700:d0::a29f:c601]:0" → "2606:4700:d0::a29f:c601". */
    internal fun stripIpv6Brackets(endpoint: String): String {
        if (endpoint.isEmpty()) return endpoint
        var s = endpoint
        if (s.endsWith("]:0") || s.endsWith("]:")) s = s.dropLast(3)
        s = s.removePrefix("[").removeSuffix("]")
        return s
    }

}
