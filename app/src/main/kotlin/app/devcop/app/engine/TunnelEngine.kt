package app.devcop.app.engine

import app.devcop.app.engine.AetherNative.nativeJobCancel
import app.devcop.app.engine.AetherNative.nativeJobFree
import app.devcop.app.engine.AetherNative.nativeJobPoll
import app.devcop.app.engine.AetherNative.nativeTunStart
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** Tunnel lifecycle backed by the same Aether core that scans and validates endpoints. */
interface TunnelEngine {
    /** Starts an Aether MASQUE tunnel over the caller-owned Android TUN descriptor. */
    fun start(identityId: Long, peer: String, autoRescan: Boolean, tunFd: Int, listener: EngineListener): Boolean
    fun stop()
    fun version(): String
}

interface EngineListener {
    fun onConnected(endpoint: String)
    fun onReconnecting(reason: String?)
    fun onDisconnected(error: String?)
    fun onStats(bytesUp: Long, bytesDown: Long)
}

class EngineUnavailableException(message: String) : Exception(message)

private class AetherTunnelEngine : TunnelEngine {
    private val stopping = AtomicBoolean(false)
    private val jobId = AtomicLong(0L)
    @Volatile private var worker: Thread? = null

    override fun start(identityId: Long, peer: String, autoRescan: Boolean, tunFd: Int, listener: EngineListener): Boolean {
        if (identityId < 1 || tunFd < 0) return false
        val start = parse(nativeTunStart(identityId, JSONObject()
            .put("peer", peer)
            .put("transport", "h2")
            .put("ech", false)
            .put("scan_mode", "balanced")
            .put("ip", "both")
            .put("auto_rescan", autoRescan)
            .toString(), tunFd)) ?: return false
        val id = start.optLong("job", 0L)
        if (id < 1L) return false
        jobId.set(id)
        stopping.set(false)
        worker = Thread({ pollTunnel(id, peer, listener) }, "devcop-aether-tunnel").apply {
            isDaemon = true
            start()
        }
        return true
    }

    private fun pollTunnel(id: Long, peer: String, listener: EngineListener) {
        var lastStage = ""
        var lastUp = -1L
        var lastDown = -1L
        var activePeer = peer
        try {
            while (!stopping.get()) {
                val reply = parse(nativeJobPoll(id)) ?: throw EngineUnavailableException("core_reply_invalid")
                when (reply.optString("state")) {
                    "running" -> {
                        val bytesUp = reply.optLong("bytes_up", 0L)
                        val bytesDown = reply.optLong("bytes_down", 0L)
                        if (bytesUp != lastUp || bytesDown != lastDown) {
                            listener.onStats(bytesUp, bytesDown)
                            lastUp = bytesUp
                            lastDown = bytesDown
                        }
                        val stage = reply.optString("stage")
                        val stageName = stage.substringBefore('|')
                        if (stageName == "connecting" && '|' in stage) {
                            activePeer = stage.substringAfter('|')
                        }
                        if (stage != lastStage) {
                            when (stageName) {
                                "connected" -> listener.onConnected(activePeer)
                                "reconnecting" -> listener.onReconnecting("network_changed")
                                "scanning" -> listener.onReconnecting("finding_endpoint")
                            }
                            lastStage = stage
                        }
                    }
                    "done" -> {
                        val result = reply.optJSONObject("result")
                        val ok = result?.optBoolean("ok") == true
                        val state = result?.optString("state")
                        if (stopping.get() || state == "stopped") {
                            listener.onDisconnected(null)
                        } else {
                            listener.onDisconnected(if (ok) "tunnel_closed" else "tunnel_failed")
                        }
                        return
                    }
                    else -> throw EngineUnavailableException("core_job_state_invalid")
                }
                Thread.sleep(150)
            }
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (failure: Exception) {
            if (!stopping.get()) listener.onDisconnected(failure.message ?: "tunnel_failed")
        } finally {
            runCatching { nativeJobFree(id) }
            jobId.compareAndSet(id, 0L)
        }
    }

    override fun stop() {
        stopping.set(true)
        val id = jobId.get()
        if (id > 0) runCatching { nativeJobCancel(id) }
        val thread = worker
        if (thread != null && thread !== Thread.currentThread()) {
            runCatching { thread.join(4_000) }
            if (thread.isAlive) thread.interrupt()
        }
        worker = null
        jobId.set(0L)
    }

    override fun version(): String = runCatching {
        val response = JSONObject(AetherNative.nativeVersion())
        "Aether ${response.optString("version", "")}".trim()
    }.getOrDefault("Aether unavailable")

    private fun parse(raw: String): JSONObject? = runCatching {
        JSONObject(raw).takeIf { it.optBoolean("ok") }
    }.getOrNull()
}

object EngineFactory {
    val isAvailable: Boolean get() = AetherRuntime.available
    val availabilityDiagnostic: String? get() = AetherRuntime.availabilityDiagnostic

    fun create(): TunnelEngine = AetherTunnelEngine()
}
