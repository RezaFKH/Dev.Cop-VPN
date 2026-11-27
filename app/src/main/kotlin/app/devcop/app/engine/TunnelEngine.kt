package app.devcop.app.engine

import app.devcop.app.model.WarpDeviceConfig
import app.devcop.engine.android.Android
import app.devcop.engine.android.Engine as GoEngine
import app.devcop.engine.android.Listener as GoListener
import app.devcop.engine.android.ScanListener as GoScanListener
import app.devcop.engine.android.SocketProtector as GoSocketProtector

/** Facade over the embedded Go MASQUE engine. */
interface TunnelEngine {

    /** Returns false if setup fails before the tunnel supervisor starts. */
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
        config: WarpDeviceConfig,
        candidates: List<String>,
        perProbeTimeoutMs: Long,
        protector: Protector,
        listener: ScanListener,
    )

    fun version(): String
}

fun interface Protector {
    fun protect(fileDescriptor: Int): Boolean
}

interface EngineListener {
    fun onConnected(endpoint: String)
    fun onReconnecting(reason: String?)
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

private class GoTunnelEngine(
    private val delegate: GoEngine = Android.newEngine(),
) : TunnelEngine {
    override fun start(
        config: WarpDeviceConfig,
        tunFd: Int,
        endpointOverride: String?,
        protector: Protector,
        listener: EngineListener,
    ): Boolean = try {
        delegate.start(
            config.toJson().toString(),
            tunFd,
            endpointOverride.orEmpty(),
            GoSocketProtector { fd -> protector.protect(fd) },
            object : GoListener {
                override fun onConnected(endpoint: String) = listener.onConnected(endpoint)
                override fun onReconnecting(reason: String) = listener.onReconnecting(reason)
                override fun onDisconnected(reason: String) = listener.onDisconnected(reason)
                override fun onStats(bytesUp: Long, bytesDown: Long) = listener.onStats(bytesUp, bytesDown)
            },
        )
        true
    } catch (failure: Exception) {
        listener.onDisconnected(failure.message ?: "engine_start_failed")
        false
    }

    override fun stop() = delegate.stop()

    override fun scanEndpoints(
        config: WarpDeviceConfig,
        candidates: List<String>,
        perProbeTimeoutMs: Long,
        protector: Protector,
        listener: ScanListener,
    ) {
        try {
            delegate.scanEndpoints(
                config.toJson().toString(),
                candidates.joinToString(prefix = "[\"", postfix = "\"]", separator = "\",\""),
                perProbeTimeoutMs,
                GoSocketProtector { fd -> protector.protect(fd) },
                object : GoScanListener {
                    override fun onResult(endpoint: String, reachable: Boolean, rttMillis: Double, errorCode: String) {
                        listener.onResult(
                            ScanResult(endpoint, reachable, rttMillis.takeIf { reachable }, errorCode.takeIf { it.isNotBlank() }),
                        )
                    }

                    override fun onDone() = listener.onDone()
                },
            )
        } catch (failure: Exception) {
            candidates.forEach { endpoint ->
                listener.onResult(ScanResult(endpoint, false, null, failure.message ?: "scan_start_failed"))
            }
            listener.onDone()
        }
    }

    override fun version(): String = "Dev.Cop MASQUE + Go"
}

object EngineFactory {
    val isAvailable: Boolean get() = true

    fun create(): TunnelEngine = GoTunnelEngine()
}
