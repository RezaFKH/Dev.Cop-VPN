package app.devcop.app.tunnel

import android.content.Context
import android.content.Intent
import app.devcop.app.data.Prefs
import app.devcop.app.data.SecureStore
import app.devcop.app.engine.AetherIdentity
import app.devcop.app.engine.AetherRuntime
import app.devcop.app.engine.EngineFactory
import app.devcop.app.engine.ScanResult
import app.devcop.app.net.CloudflareApi
import app.devcop.app.vpn.DevCopVpnService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** App-wide Aether tunnel and endpoint-scan orchestrator. */
object TunnelController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow<TunnelState>(TunnelState.Idle)
    val state: StateFlow<TunnelState> = _state.asStateFlow()

    private val _stats = MutableStateFlow(TunnelStats())
    val stats: StateFlow<TunnelStats> = _stats.asStateFlow()

    private val _scanResults = MutableStateFlow<List<ScanResult>?>(null)
    val scanResults: StateFlow<List<ScanResult>?> = _scanResults.asStateFlow()
    private val _scanRunning = MutableStateFlow(false)
    val scanRunning: StateFlow<Boolean> = _scanRunning.asStateFlow()
    private var scanTask: Job? = null
    private var connectTask: Job? = null

    fun isRegistered(context: Context): Boolean = AetherRuntime.hasIdentity(context)

    /** Provisions and securely persists an Aether MASQUE identity after TOS consent. */
    fun register(context: Context, onDone: (Result<Unit>) -> Unit) {
        if (_state.value is TunnelState.Registering) return
        if (!EngineFactory.isAvailable) {
            onDone(Result.failure(IllegalStateException("engine_not_embedded")))
            return
        }
        _state.value = TunnelState.Registering
        val appContext = context.applicationContext
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    check(Prefs.get(appContext).tosAccepted) { "tos_not_accepted" }
                    AetherRuntime.openIdentity(appContext)
                }
            }
            if (result.isSuccess) {
                withContext(Dispatchers.IO) {
                    // Best-effort revocation of the retired Go prototype registration before deleting its token.
                    runCatching {
                        SecureStore.get(appContext).load()?.let { old ->
                            CloudflareApi.deleteDevice(old.deviceId, old.accessToken)
                        }
                    }
                    runCatching { SecureStore.get(appContext).clear() }
                }
            }
            _state.value = if (result.isFailure) {
                TunnelState.Error(result.exceptionOrNull()?.message ?: "registration_failed")
            } else {
                TunnelState.Idle
            }
            onDone(result.map { })
        }
    }

    /**
     * Start the foreground VPN service; it verifies a cached endpoint or runs Aether's scan
     * under the installed socket protector before bringing up the tunnel.
     */
    fun connect(context: Context) {
        val appContext = context.applicationContext
        when (val current = _state.value) {
            is TunnelState.Connected, is TunnelState.Connecting,
            TunnelState.Registering, TunnelState.Disconnecting -> return
            is TunnelState.Error -> if (current.canDisconnect) return
            else -> Unit
        }
        if (!isRegistered(appContext)) {
            _state.value = TunnelState.Error("not_registered")
            return
        }
        if (!EngineFactory.isAvailable) {
            _state.value = TunnelState.Error("engine_not_embedded")
            return
        }

        _state.value = TunnelState.Connecting("Aether MASQUE")
        connectTask = scope.launch {
            try {
                val connection = withContext(Dispatchers.IO) {
                    val identity = AetherRuntime.openIdentity(appContext)
                    val prefs = Prefs.get(appContext)
                    val manualPeer = normalizePeer(prefs.endpointOverride)
                    val cachedPeer = normalizePeer(prefs.lastScannedBest.orEmpty())
                    // Service verifies a cached peer or scans while running foreground; this keeps
                    // long scans cancellable and ensures outbound probes use the installed protector.
                    Connection(identity, manualPeer ?: cachedPeer.orEmpty(), manualPeer == null)
                }
                val intent = Intent(appContext, DevCopVpnService::class.java)
                    .setAction(DevCopVpnService.ACTION_CONNECT)
                    .putExtra(DevCopVpnService.EXTRA_IDENTITY_ID, connection.identity.id)
                    .putExtra(DevCopVpnService.EXTRA_PEER, connection.peer)
                    .putExtra(DevCopVpnService.EXTRA_AUTO_RESCAN, connection.autoRescan)
                    .putExtra(DevCopVpnService.EXTRA_IPV4, connection.identity.ipv4)
                    .putExtra(DevCopVpnService.EXTRA_IPV6, connection.identity.ipv6)
                appContext.startForegroundService(intent)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                _state.value = TunnelState.Error(failure.message ?: "endpoint_scan_failed")
            } finally {
                connectTask = null
            }
        }
    }

    fun disconnect(context: Context) {
        val appContext = context.applicationContext
        if (_state.value is TunnelState.Idle || _state.value is TunnelState.Disconnecting) return
        connectTask?.cancel()
        _state.value = TunnelState.Disconnecting
        val intent = Intent(appContext, DevCopVpnService::class.java)
            .setAction(DevCopVpnService.ACTION_DISCONNECT)
        appContext.startService(intent)
    }

    /** Deletes the local Aether identity and cached endpoint; it does not log or export secrets. */
    fun resetIdentity(context: Context) {
        val appContext = context.applicationContext
        scope.launch {
            if (_state.value !is TunnelState.Idle) {
                disconnect(appContext)
                withTimeout(10_000) { state.first { it is TunnelState.Idle } }
            }
            withContext(Dispatchers.IO) {
                AetherRuntime.freeIdentity(appContext)
                runCatching { SecureStore.get(appContext).clear() }
                Prefs.get(appContext).lastScannedBest = null
            }
            _state.value = TunnelState.Idle
        }
    }

    /** Run Aether's transport-aware scan; the core returns its best data-validated endpoint. */
    fun scanEndpoints(
        context: Context,
        mode: String = "balanced",
        ipFamily: String = "both",
        masqueTransport: String = "auto",
    ) {
        if (_scanRunning.value || _state.value is TunnelState.Connecting || _state.value is TunnelState.Registering) return
        val appContext = context.applicationContext
        if (!isRegistered(appContext)) {
            _scanResults.value = listOf(ScanResult("", false, null, "not_registered"))
            return
        }
        if (!EngineFactory.isAvailable) {
            _scanResults.value = listOf(ScanResult("", false, null, "engine_not_embedded"))
            return
        }
        _scanResults.value = emptyList()
        _scanRunning.value = true
        scanTask = scope.launch {
            try {
                val endpoint = withContext(Dispatchers.IO) {
                    AetherRuntime.scan(appContext, mode, ipFamily, masqueTransport)
                }
                Prefs.get(appContext).lastScannedBest = endpoint.peer
                _scanResults.value = listOf(
                    ScanResult(
                        endpoint = endpoint.peer,
                        reachable = true,
                        rttMs = endpoint.rttMs.toDouble(),
                        error = null,
                        masqueTransport = endpoint.masqueTransport,
                    ),
                )
            } catch (cancelled: CancellationException) {
                _scanResults.value = emptyList()
                throw cancelled
            } catch (failure: Exception) {
                _scanResults.value = listOf(
                    ScanResult("", false, null, failure.message ?: "endpoint_scan_failed"),
                )
            } finally {
                _scanRunning.value = false
                scanTask = null
            }
        }
    }

    fun cancelEndpointScan() {
        scanTask?.cancel()
    }

    private fun normalizePeer(raw: String): String? {
        val value = raw.trim()
        if (value.isEmpty()) return null
        if (value.startsWith("[") && value.contains("]:")) return value
        if (value.count { it == ':' } > 1) return "[$value]:443"
        if (value.contains(':')) return value
        return "$value:443"
    }

    private data class Connection(val identity: AetherIdentity, val peer: String, val autoRescan: Boolean)

    // ---- callbacks used by DevCopVpnService ----
    internal fun onEngineConnected(endpoint: String) {
        _state.value = TunnelState.Connected(endpoint, System.currentTimeMillis())
        _stats.value = TunnelStats()
    }

    internal fun onEngineDisconnected(error: String?, canDisconnect: Boolean = false) {
        _state.value = if (error == null) TunnelState.Idle else TunnelState.Error(error, canDisconnect)
    }

    internal fun onEngineReconnecting(reason: String?) {
        _state.value = TunnelState.Reconnecting(reason)
    }

    internal fun onEngineStats(bytesUp: Long, bytesDown: Long) {
        _stats.value = TunnelStats(bytesUp, bytesDown)
    }

    internal fun onTunnelStopped() {
        if (_state.value !is TunnelState.Error) _state.value = TunnelState.Idle
    }
}
