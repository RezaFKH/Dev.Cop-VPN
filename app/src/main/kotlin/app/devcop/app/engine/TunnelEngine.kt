package app.devcop.app.engine

import app.devcop.app.model.WarpDeviceConfig

/**
 * Abstraction over the native MASQUE engine. The production implementation will
 * be provided by `RezaFKH/devcop-masque-engine` as an Android AAR (gomobile bind),
 * exposing registration-safe JNI handles and CONNECT-IP pumping. Until it is
 * embedded, [EngineFactory] returns [UnavailableEngine] and the UI reports that
 * this build cannot tunnel.
 *
 * The tunnelfd/protect flow mirrors wireguard-android: the Go side creates the
 * outbound UDP socket, calls back into [Protector] (Kotlin → VpnService.protect)
 * and only then starts the QUIC handshake, so tunnel traffic never loops into
 * the TUN it is supposed to evade.
 */
interface TunnelEngine {

    /** Blocks starting the pump; returns false when the engine is unusable. */
    fun start(
        config: WarpDeviceConfig,
        tunFd: Int,
        endpointOverride: String?,
        protector: Protector,
        listener: EngineListener,
    ): Boolean

    /** Idempotent; safe to call from any thread. */
    fun stop()

    /** Probes candidates with a real MASQUE handshake; results trickle via [listener]. */
    fun scanEndpoints(
        candidates: List<String>,
        perProbeTimeoutMs: Long,
        listener: ScanListener,
    )

    /** Engine version string for About screen, e.g. "usque v0.1.0 + go1.26". */
    fun version(): String
}

fun interface Protector {
    fun protect(fileDescriptor: Int): Boolean
}

interface EngineListener {
    fun onConnected(endpoint: String)
    fun onDisconnected(error: String?)
    fun onStats(bytesUp: Long, bytesDown: Long)
}

interface ScanListener {
    fun onResult(result: ScanResult)
    fun onDone()
}

data class ScanResult(
    val endpoint: String,
    val reachable: Boolean,
    val rttMs: Double?,
    val error: String?,
)

class EngineUnavailableException(message: String) : Exception(message)

/** Placeholder engine: reports honest errors instead of pretending to tunnel. */
private class UnavailableEngine : TunnelEngine {
    override fun start(
        config: WarpDeviceConfig,
        tunFd: Int,
        endpointOverride: String?,
        protector: Protector,
        listener: EngineListener,
    ): Boolean = false

    override fun stop() = Unit

    override fun scanEndpoints(
        candidates: List<String>,
        perProbeTimeoutMs: Long,
        listener: ScanListener,
    ) {
        candidates.forEach {
            listener.onResult(
                ScanResult(it, reachable = false, rttMs = null, error = "engine_not_embedded"),
            )
        }
        listener.onDone()
    }

    override fun version(): String = "not-embedded (build 0.x)"
}

object EngineFactory {
    /** True once the AAR engine is linked; see docs/engine.md. */
    val isAvailable: Boolean get() = false

    fun create(): TunnelEngine = UnavailableEngine()
}
