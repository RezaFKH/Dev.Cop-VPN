package app.devcop.app.engine

import android.content.Context
import app.devcop.app.data.Prefs
import app.devcop.app.ui.AppLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/** Secure, process-local facade over Aether's identity, endpoint scanner and tunnel jobs. */
object AetherRuntime {
    private const val SCAN_TIMEOUT_MS = 20 * 60 * 1000L
    private val lock = Mutex()
    @Volatile private var cached: AetherIdentity? = null
    @Volatile private var _availabilityDiagnostic: String? = null

    val availabilityDiagnostic: String? get() = _availabilityDiagnostic

    val available: Boolean
        get() {
            val result = runCatching { JSONObject(AetherNative.nativeVersion()).optBoolean("ok") }
            if (result.isSuccess && result.getOrDefault(false)) {
                _availabilityDiagnostic = null
                return true
            }
            val failure = result.exceptionOrNull()
            _availabilityDiagnostic = if (failure == null) {
                "native_version_rejected"
            } else {
                var root: Throwable = failure!!
                while (true) {
                    val cause = root.cause ?: break
                    if (cause === root) break
                    root = cause
                }
                "${root.javaClass.simpleName}: ${root.message.orEmpty()}".take(240)
            }
            return false
        }

    fun identityFile(context: Context): File =
        File(File(context.noBackupFilesDir, "aether"), "masque-identity.toml")

    fun hasIdentity(context: Context): Boolean = identityFile(context).isFile

    suspend fun openIdentity(context: Context): AetherIdentity = lock.withLock {
        cached?.let { return@withLock it }
        withContext(Dispatchers.IO) {
            val file = identityFile(context.applicationContext)
            file.parentFile?.mkdirs()
            val prefs = Prefs.get(context.applicationContext)
            val locale = if (prefs.language == AppLanguage.FA) "fa_IR" else "en_US"
            val model = (prefs.deviceName.ifBlank { android.os.Build.MODEL })
                .take(32)
                .ifBlank { "Android" }
            val request = JSONObject()
                .put("path", file.absolutePath)
                .put("transport", "masque")
                .put("model", model)
                .put("locale", locale)
            val result = awaitJob(AetherNative.nativeIdentityOpen(request.toString()), IDENTITY_TIMEOUT_MS)
            val summary = result.optJSONObject("summary")
                ?: throw AetherOperationException("identity_summary_missing")
            val identityId = result.optLong("identity", 0L)
            if (identityId < 1L) throw AetherOperationException("identity_handle_missing")
            AetherIdentity(
                id = identityId,
                ipv4 = summary.optString("ipv4"),
                ipv6 = summary.optString("ipv6"),
                assignedEndpoint = summary.optString("assigned_endpoint"),
                deviceId = summary.optString("device_id"),
            ).also { cached = it }
        }
    }

    suspend fun verify(identity: AetherIdentity, peer: String): Boolean = withContext(Dispatchers.IO) {
        val request = JSONObject()
            .put("peer", peer)
            .put("transport", "masque")
            .put("ech", false)
        val result = awaitJob(
            AetherNative.nativeVerifyStart(identity.id, request.toString()),
            VERIFY_TIMEOUT_MS,
        )
        result.optBoolean("reachable")
    }

    suspend fun scan(
        context: Context,
        mode: String = "balanced",
        ipFamily: String = "both",
        masqueTransport: String = "auto",
    ): ScannedEndpoint {
        require(mode in SCAN_MODES) { "invalid_scan_mode" }
        require(ipFamily in IP_FAMILIES) { "invalid_scan_ip_family" }
        require(masqueTransport in MASQUE_TRANSPORTS) { "invalid_masque_transport" }
        val identity = openIdentity(context)
        return withContext(Dispatchers.IO) {
            val request = JSONObject()
                .put("transport", "masque")
                .put("mode", mode)
                .put("ip", ipFamily)
                .put("masque_transport", masqueTransport)
            val result = awaitJob(
                AetherNative.nativeScanStart(identity.id, request.toString()),
                SCAN_TIMEOUT_MS,
            )
            val endpoint = result.optJSONObject("endpoint")
                ?: throw AetherOperationException("scan_endpoint_missing")
            val ip = endpoint.optString("ip")
            val port = endpoint.optInt("port", 0)
            val rtt = endpoint.optLong("rtt_ms", -1L)
            if (ip.isBlank() || port !in 1..65535 || rtt < 0L) {
                throw AetherOperationException("scan_result_invalid")
            }
            ScannedEndpoint(
                peer = formatPeer(ip, port),
                rttMs = rtt,
                masqueTransport = result.optString("masque_transport", "h3"),
            )
        }
    }

    suspend fun freeIdentity(context: Context) = lock.withLock {
        cached?.let { identity ->
            withContext(Dispatchers.IO) {
                runCatching { AetherNative.nativeIdentityFree(identity.id) }
            }
            cached = null
        }
        withContext(Dispatchers.IO) {
            val directory = identityFile(context.applicationContext).parentFile
            directory?.listFiles()?.forEach { file ->
                if (file.isFile) file.delete()
            }
        }
    }

    private suspend fun awaitJob(startReply: String, timeoutMs: Long): JSONObject {
        val start = parseReply(startReply)
        val jobId = start.optLong("job", 0L)
        if (jobId < 1L) throw AetherOperationException("core_job_missing")
        val started = System.currentTimeMillis()
        try {
            while (System.currentTimeMillis() - started < timeoutMs) {
                currentCoroutineContext().ensureActive()
                val poll = parseReply(AetherNative.nativeJobPoll(jobId))
                when (poll.optString("state")) {
                    "running" -> delay(150)
                    "done" -> {
                        val result = poll.optJSONObject("result")
                            ?: throw AetherOperationException("core_result_missing")
                        if (!result.optBoolean("ok")) {
                            throw AetherOperationException(result.optString("error", "core_operation_failed"))
                        }
                        return result
                    }
                    else -> throw AetherOperationException("core_job_state_invalid")
                }
            }
            throw AetherOperationException("core_job_timeout")
        } finally {
            runCatching { AetherNative.nativeJobCancel(jobId) }
            runCatching { AetherNative.nativeJobFree(jobId) }
        }
    }

    private fun parseReply(raw: String): JSONObject {
        val reply = runCatching { JSONObject(raw) }
            .getOrElse { throw AetherOperationException("core_reply_invalid") }
        if (!reply.optBoolean("ok")) {
            throw AetherOperationException(reply.optString("error", "core_operation_failed"))
        }
        return reply
    }

    private fun formatPeer(ip: String, port: Int): String =
        if (ip.contains(':')) "[$ip]:$port" else "$ip:$port"

    private val SCAN_MODES = setOf("balanced", "verified", "thorough", "ironclad")
    private val IP_FAMILIES = setOf("v4", "v6", "both")
    private val MASQUE_TRANSPORTS = setOf("auto", "h2", "h3")
    private const val IDENTITY_TIMEOUT_MS = 180_000L
    private const val VERIFY_TIMEOUT_MS = 20_000L
}

data class AetherIdentity(
    val id: Long,
    val ipv4: String,
    val ipv6: String,
    val assignedEndpoint: String,
    val deviceId: String,
)

data class ScannedEndpoint(val peer: String, val rttMs: Long, val masqueTransport: String)

data class ScanResult(
    val endpoint: String,
    val reachable: Boolean,
    val rttMs: Double?,
    val error: String?,
    val masqueTransport: String? = null,
)

class AetherOperationException(message: String) : Exception(message)
