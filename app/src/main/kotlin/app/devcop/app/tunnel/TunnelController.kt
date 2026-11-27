package app.devcop.app.tunnel

import android.content.Context
import android.content.Intent
import app.devcop.app.data.Prefs
import app.devcop.app.data.SecureStore
import app.devcop.app.engine.EngineFactory
import app.devcop.app.engine.ScanResult
import app.devcop.app.net.CloudflareApi
import app.devcop.app.ui.EndpointInput
import app.devcop.app.vpn.DevCopVpnService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * App-wide tunnel orchestrator, owned by the process. Compose reads [state] and
 * [stats]; [DevCopVpnService] reports engine events back into it via the
 * companion callbacks. All public methods are safe to call from the main thread.
 */
object TunnelController {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow<TunnelState>(TunnelState.Idle)
    val state: StateFlow<TunnelState> = _state.asStateFlow()

    private val _stats = MutableStateFlow(TunnelStats())
    val stats: StateFlow<TunnelStats> = _stats.asStateFlow()

    private val _scanResults = MutableStateFlow<List<ScanResult>?>(null)
    val scanResults: StateFlow<List<ScanResult>?> = _scanResults.asStateFlow()

    fun isRegistered(context: Context): Boolean = SecureStore.get(context).hasIdentity()

    /** Registers a fresh anonymous device (requires TOS acceptance recorded in Prefs). */
    fun register(context: Context, onDone: (Result<Unit>) -> Unit) {
        if (_state.value is TunnelState.Registering) return
        _state.value = TunnelState.Registering
        val appContext = context.applicationContext
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val prefs = Prefs.get(appContext)
                    check(prefs.tosAccepted) { "tos_not_accepted" }
                    val locale = when (prefs.language) {
                        app.devcop.app.ui.AppLanguage.FA -> "fa_IR"
                        else -> "en_US"
                    }
                    val model = (prefs.deviceName.ifBlank { android.os.Build.MODEL })
                        .take(32)
                        .ifBlank { "Android" }
                    val config = CloudflareApi.register(model = model, locale = locale, acceptTos = true)
                    SecureStore.get(appContext).save(config)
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
     * Connects the tunnel. Assumes VPN consent has been granted by the caller
     * (VpnService.prepare == null or accepted via activity result).
     */
    fun connect(context: Context) {
        val appContext = context.applicationContext
        when (val current = _state.value) {
            is TunnelState.Connected, is TunnelState.Connecting,
            TunnelState.Registering, TunnelState.Disconnecting -> return
            is TunnelState.Error -> if (current.canDisconnect) return
            else -> Unit
        }
        if (!SecureStore.get(appContext).hasIdentity()) {
            _state.value = TunnelState.Error("not_registered")
            return
        }
        if (!EngineFactory.isAvailable) {
            _state.value = TunnelState.Error("engine_not_embedded")
            return
        }
        val prefs = Prefs.get(appContext)
        val config = SecureStore.get(appContext).load()
        val endpointHost = prefs.endpointOverride
            .ifBlank { prefs.lastScannedBest.orEmpty() }
            .ifBlank { config?.endpointV4.orEmpty() }
        val endpoint = endpointHost.takeIf { it.isNotBlank() }?.let { "$it:443" } ?: "unknown:443"
        _state.value = TunnelState.Connecting(endpoint)
        val intent = Intent(appContext, DevCopVpnService::class.java)
            .setAction(DevCopVpnService.ACTION_CONNECT)
        appContext.startForegroundService(intent)
    }

    fun disconnect(context: Context) {
        val appContext = context.applicationContext
        if (_state.value is TunnelState.Idle || _state.value is TunnelState.Disconnecting) return
        _state.value = TunnelState.Disconnecting
        val intent = Intent(appContext, DevCopVpnService::class.java)
            .setAction(DevCopVpnService.ACTION_DISCONNECT)
        appContext.startService(intent)
    }

    /** Stops any active tunnel, then deletes the device remotely (best effort) and wipes local secrets. */
    fun resetIdentity(context: Context) {
        val appContext = context.applicationContext
        scope.launch {
            if (_state.value !is TunnelState.Idle) {
                disconnect(appContext)
                // Never delete credentials while the native engine may still be using them.
                withTimeout(10_000) { state.first { it is TunnelState.Idle } }
            }
            withContext(Dispatchers.IO) {
                SecureStore.get(appContext).load()?.let { cfg ->
                    CloudflareApi.deleteDevice(cfg.deviceId, cfg.accessToken)
                }
                SecureStore.get(appContext).clear()
            }
            _state.value = TunnelState.Idle
        }
    }

    /** Starts a bounded endpoint scan. Results accumulate in [scanResults]. */
    fun scanEndpoints(context: Context, candidates: List<String>, perProbeTimeoutMs: Long = 5_000) {
        _scanResults.value = emptyList()
        if (!EngineFactory.isAvailable) return
        val validated = runCatching { EndpointInput.parse(candidates.joinToString(",")) }.getOrNull()
            ?: return
        val appContext = context.applicationContext
        val config = SecureStore.get(appContext).load() ?: return
        val engine = EngineFactory.create()
        engine.scanEndpoints(
            config,
            validated,
            perProbeTimeoutMs,
            app.devcop.app.engine.Protector { fd -> DevCopVpnService.protectSocket(fd) },
            object : app.devcop.app.engine.ScanListener {
                override fun onResult(result: ScanResult) {
                    _scanResults.value = (_scanResults.value ?: emptyList()) + result
                }

                override fun onDone() {
                    val best = _scanResults.value
                        ?.filter { it.reachable }
                        ?.minByOrNull { it.rttMs ?: Double.MAX_VALUE }
                    if (best != null) Prefs.get(context.applicationContext).lastScannedBest = best.endpoint
                }
            },
        )
    }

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
