package app.devcop.app.model

import org.json.JSONObject

/**
 * A registered WARP MASQUE device. `privateKeySec1Base64`, `deviceId` and
 * `accessToken` are secret material and must only be persisted through
 * [app.devcop.app.data.SecureStore].
 */
data class WarpDeviceConfig(
    val privateKeySec1Base64: String,
    val endpointV4: String,
    val endpointV6: String,
    /** PEM-encoded ECDSA public key of the endpoint (pinned at connect time). */
    val endpointPubKeyPem: String,
    val deviceId: String,
    val accessToken: String,
    val ipv4: String,
    val ipv6: String,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("privateKey", privateKeySec1Base64)
        put("endpointV4", endpointV4)
        put("endpointV6", endpointV6)
        put("endpointPubKey", endpointPubKeyPem)
        put("id", deviceId)
        put("accessToken", accessToken)
        put("ipv4", ipv4)
        put("ipv6", ipv6)
    }

    /** Redacted representation safe for logs/UI diagnostics. Never prints secrets. */
    fun debugSummary(): String =
        "WarpDeviceConfig(id=$deviceId, endpoint=$endpointV4, ipv4=$ipv4, ipv6=$ipv6)"

    companion object {
        fun fromJson(json: JSONObject): WarpDeviceConfig = WarpDeviceConfig(
            privateKeySec1Base64 = json.getString("privateKey"),
            endpointV4 = json.getString("endpointV4"),
            endpointV6 = json.optString("endpointV6"),
            endpointPubKeyPem = json.getString("endpointPubKey"),
            deviceId = json.getString("id"),
            accessToken = json.getString("accessToken"),
            ipv4 = json.getString("ipv4"),
            ipv6 = json.optString("ipv6"),
        )
    }
}
