package com.devcop.app.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.devcop.app.data.MasqueAccount
import com.devcop.app.data.MasqueKey
import com.devcop.app.data.MasqueStorage
import com.devcop.app.data.ScannedEndpoint
import com.devcop.app.data.VpnSettings
import com.devcop.app.masque.AetherEndpoint
import com.devcop.app.masque.IpScan
import com.devcop.app.masque.MasqueEndpointScanner
import com.devcop.app.masque.MasqueRegistrar
import com.devcop.app.masque.ProtocolConflict
import com.devcop.app.masque.ProtocolConflictResolver
import com.devcop.app.masque.ScanMode
import com.devcop.app.service.VpnConnectionState
import com.devcop.app.service.VpnForegroundService
import com.devcop.app.service.VpnStateHolder
import com.devcop.app.update.AppUpdateInfo
import com.devcop.app.update.AppUpdateManager
import com.devcop.app.update.UpdateCheckResult
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class TrafficStats(
    val downloadMB: Double,
    val uploadMB: Double
)

sealed interface AppUpdateState {
    data object Idle : AppUpdateState
    data object Checking : AppUpdateState
    data class UpToDate(val currentVersion: String) : AppUpdateState
    data class Available(val info: AppUpdateInfo) : AppUpdateState
    data class Downloading(
        val info: AppUpdateInfo,
        val bytesDownloaded: Long,
        val totalBytes: Long,
        val progress: Float?
    ) : AppUpdateState
    data class ReadyToInstall(
        val info: AppUpdateInfo,
        val apkFile: File,
        val needsPermission: Boolean
    ) : AppUpdateState
    data class Error(
        val message: String,
        val retryInfo: AppUpdateInfo? = null
    ) : AppUpdateState
}

class VpnViewModel(application: Application) : AndroidViewModel(application) {

    private val storage = MasqueStorage(application.applicationContext)

    val connectionState: StateFlow<VpnConnectionState> = VpnStateHolder.runtime
        .map { it.state }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), VpnStateHolder.runtime.value.state)

    val isConnected: StateFlow<Boolean> = VpnStateHolder.runtime
        .map { it.state == VpnConnectionState.CONNECTED }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), false)

    val isConnecting: StateFlow<Boolean> = VpnStateHolder.runtime
        .map { it.state == VpnConnectionState.CONNECTING }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), false)

    val trafficStats: StateFlow<TrafficStats> = VpnStateHolder.runtime
        .map { rt ->
            TrafficStats(
                downloadMB = rt.rxBytes / (1024.0 * 1024.0),
                uploadMB = rt.txBytes / (1024.0 * 1024.0)
            )
        }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), TrafficStats(0.0, 0.0))

    val currentPing: StateFlow<Int> = VpnStateHolder.runtime
        .map { it.pingMs }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), 0)

    val activeProtocolUsed: StateFlow<String> = VpnStateHolder.runtime
        .map { it.activeProtocol }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), "")

    val activeEndpointUsed: StateFlow<String> = VpnStateHolder.runtime
        .map { it.activeEndpoint }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), "")

    private val _connectionTime = MutableStateFlow("00:00:00")
    val connectionTime: StateFlow<String> = _connectionTime.asStateFlow()

    private val _statusError = MutableStateFlow<String?>(null)
    val statusError: StateFlow<String?> = _statusError.asStateFlow()

    private val _currentKey = MutableStateFlow(loadKeyFromStorage())
    val currentKey: StateFlow<MasqueKey> = _currentKey.asStateFlow()

    private val _isGeneratingKey = MutableStateFlow(false)
    val isGeneratingKey: StateFlow<Boolean> = _isGeneratingKey.asStateFlow()

    private val _keyGenError = MutableStateFlow<String?>(null)
    val keyGenError: StateFlow<String?> = _keyGenError.asStateFlow()

    private val _scannedEndpoints = MutableStateFlow(sortEndpoints(storage.loadEndpoints()))
    val scannedEndpoints: StateFlow<List<ScannedEndpoint>> = _scannedEndpoints.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _scanProgress = MutableStateFlow<MasqueEndpointScanner.ScanProgress?>(null)
    val scanProgress: StateFlow<MasqueEndpointScanner.ScanProgress?> = _scanProgress.asStateFlow()

    private val _scanError = MutableStateFlow<String?>(null)
    val scanError: StateFlow<String?> = _scanError.asStateFlow()

    private val _scanLog = MutableStateFlow<List<String>>(emptyList())
    val scanLog: StateFlow<List<String>> = _scanLog.asStateFlow()
    private val _probingEndpointKey = MutableStateFlow<String?>(null)
    val probingEndpointKey: StateFlow<String?> = _probingEndpointKey.asStateFlow()
    private var scanJob: Job? = null

    private val _settings = MutableStateFlow(storage.loadSettings())
    val settings: StateFlow<VpnSettings> = _settings.asStateFlow()

    private val _updateState = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
    val updateState: StateFlow<AppUpdateState> = _updateState.asStateFlow()
    private var updateJob: Job? = null

    val protocolConflict: StateFlow<ProtocolConflict?> = combine(
        _settings,
        _currentKey,
        _scannedEndpoints
    ) { currentSettings, key, endpoints ->
        val selectedEp = endpoints.firstOrNull { it.formattedEndpoint() == key.endpoint }
        ProtocolConflictResolver.detect(currentSettings.protocolVersion, selectedEp)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        viewModelScope.launch {
            VpnStateHolder.runtime.collect { rt ->
                if (rt.state == VpnConnectionState.ERROR && !rt.errorMessage.isNullOrBlank()) {
                    _statusError.value = rt.errorMessage
                } else if (rt.state == VpnConnectionState.CONNECTING || rt.state == VpnConnectionState.CONNECTED) {
                    _statusError.value = null
                }
                if (rt.state == VpnConnectionState.CONNECTED) {
                    // Refresh displayed key in case service auto-enrolled an account on first connect
                    _currentKey.value = loadKeyFromStorage()
                }
            }
        }

        // Run the visible duration clock only during an active connection while the UI is visible;
        // collectLatest cancels the timer immediately when backgrounded or disconnected.
        viewModelScope.launch {
            combine(
                VpnStateHolder.runtime
                    .map { runtime ->
                        runtime.connectedSinceMs.takeIf { runtime.state == VpnConnectionState.CONNECTED } ?: 0L
                    }
                    .distinctUntilChanged(),
                VpnStateHolder.isUiVisible
            ) { connectedSinceMs, uiVisible ->
                connectedSinceMs to uiVisible
            }
                .distinctUntilChanged()
                .collectLatest { (connectedSinceMs, uiVisible) ->
                    if (connectedSinceMs <= 0L) {
                        _connectionTime.value = "00:00:00"
                    } else {
                        fun formatElapsed(): String {
                            val elapsedSec = ((System.currentTimeMillis() - connectedSinceMs) / 1000L)
                                .coerceAtLeast(0L)
                            val hrs = elapsedSec / 3600L
                            val mins = (elapsedSec % 3600L) / 60L
                            val secs = elapsedSec % 60L
                            return String.format(java.util.Locale.US, "%02d:%02d:%02d", hrs, mins, secs)
                        }
                        _connectionTime.value = formatElapsed()
                        if (!uiVisible) return@collectLatest
                        while (true) {
                            delay(1000L)
                            _connectionTime.value = formatElapsed()
                        }
                    }
                }
        }
    }

    private fun loadKeyFromStorage(): MasqueKey {
        val acct = storage.loadAccount()
        return if (acct != null) {
            acct.toMasqueKey()
        } else {
            MasqueKey(
                id = "",
                publicKey = "",
                privateKey = "",
                endpoint = storage.loadEndpoints().firstOrNull()?.formattedEndpoint() ?: "162.159.198.2:443",
                createdAt = ""
            )
        }
    }

    private fun MasqueAccount.toMasqueKey(): MasqueKey = MasqueKey(
        id = deviceId,
        publicKey = publicKeySpkiBase64,
        privateKey = "",
        endpoint = endpoint,
        createdAt = createdAt,
        ipv4 = ipv4,
        ipv6 = ipv6
    )

    fun startVpnConnection(protocolOverride: String? = null) {
        _statusError.value = null
        val endpoint = _currentKey.value.endpoint.ifBlank { "162.159.198.2:443" }
        VpnForegroundService.startConnect(
            context = getApplication(),
            endpoint = endpoint,
            protocol = protocolOverride ?: _settings.value.protocolVersion
        )
    }

    fun stopVpnConnection() {
        if (!VpnForegroundService.stopDisconnect(getApplication())) {
            VpnStateHolder.setDisconnected()
        }
    }

    fun setStatusError(message: String) {
        _statusError.value = message
    }

    fun clearStatusError() {
        _statusError.value = null
    }

    fun generateNewKey() {
        if (_isGeneratingKey.value) return
        viewModelScope.launch {
            _isGeneratingKey.value = true
            _keyGenError.value = null
            val preferredEndpoint = _currentKey.value.endpoint.takeIf { it.isNotBlank() }
                ?: _scannedEndpoints.value.firstOrNull()?.formattedEndpoint()
            val result = MasqueRegistrar.register(defaultEndpoint = preferredEndpoint)
            result.onSuccess { account ->
                storage.saveAccount(account)
                _currentKey.value = account.toMasqueKey()
            }.onFailure { err ->
                _keyGenError.value = err.message ?: "Failed to register MASQUE keys"
            }
            _isGeneratingKey.value = false
        }
    }

    fun startScanning() {
        if (_isScanning.value) return
        scanJob = viewModelScope.launch {
            _isScanning.value = true
            _scanError.value = null
            _scanProgress.value = null
            _scanLog.value = emptyList()
            val currentSettings = _settings.value
            val preferredPeer = AetherEndpoint.of(currentSettings.scanAddress, currentSettings.scanPort)?.toString()
            val nat64Suffix = if (currentSettings.nat64Enabled) ", nat64=${currentSettings.nat64Prefix}" else ""
            appendScanLog("Starting Aether MASQUE scan: ${currentSettings.scanMode}, ${currentSettings.scanIpVersion}, ${currentSettings.scanTransport}, ${preferredPeer ?: "no preferred peer"}$nat64Suffix")
            val loggedFailureKeys = java.util.Collections.synchronizedSet(HashSet<String>())
            try {
                val results = MasqueEndpointScanner.scan(
                    protocolVersion = currentSettings.scanTransport,
                    scanMode = ScanMode.parse(currentSettings.scanMode),
                    ipScan = IpScan.parse(currentSettings.scanIpVersion),
                    sni = currentSettings.masqueSni,
                    team = currentSettings.zeroTrustScan,
                    account = storage.loadAccount(),
                    preferredPeer = preferredPeer,
                    nat64Enabled = currentSettings.nat64Enabled,
                    nat64Prefix = currentSettings.nat64Prefix,
                    onProgress = { progress ->
                        _scanProgress.value = progress
                        if (progress.probed % 32 == 0) {
                            appendScanLog("[*] probed ${progress.probed}/${progress.total}; found=${progress.found}")
                        }
                    },
                    onCandidateResult = { peer, result ->
                        result?.let { appendScanLog("[+] candidate ok $peer rtt=${it.pingMs}ms") }
                    },
                    onCandidateError = { peer, proto, reason ->
                        val dedupKey = "$proto:$reason"
                        if (loggedFailureKeys.size < 6 && loggedFailureKeys.add(dedupKey)) {
                            appendScanLog("[!] probe $peer ($proto) -> $reason")
                        }
                    }
                )
                if (results.isEmpty()) {
                    _scanError.value = "No verified MASQUE endpoints found. Check network connectivity or scan mode."
                    appendScanLog("[-] scan completed: no verified endpoints")
                } else {
                    val existing = _scannedEndpoints.value
                    val preservedByKey = existing
                        .filter { it.isFavorite || it.isCustom }
                        .associateBy { it.formattedEndpoint() }
                    val mergedByKey = LinkedHashMap<String, ScannedEndpoint>()
                    for (ep in results) {
                        val key = ep.formattedEndpoint()
                        val kept = preservedByKey[key]
                        mergedByKey[key] = if (kept != null) {
                            ep.copy(isFavorite = kept.isFavorite, isCustom = kept.isCustom)
                        } else {
                            ep
                        }
                    }
                    for ((key, kept) in preservedByKey) {
                        if (key !in mergedByKey) {
                            mergedByKey[key] = kept
                        }
                    }
                    val sorted = sortEndpoints(mergedByKey.values.toList())
                    _scannedEndpoints.value = sorted
                    storage.saveEndpoints(sorted)
                    val best = results.first()
                    selectEndpoint(best)
                    appendScanLog("[+] selected best endpoint ${best.formattedEndpoint()} (${best.pingMs}ms)")
                }
            } catch (cancelled: CancellationException) {
                appendScanLog("[!] scan cancelled")
                throw cancelled
            } catch (t: Throwable) {
                _scanError.value = t.message ?: "Endpoint scan failed"
                appendScanLog("[-] scan failed: ${t.message ?: "Endpoint scan failed"}")
            } finally {
                _isScanning.value = false
                scanJob = null
            }
        }
    }

    fun cancelScanning() {
        scanJob?.cancel()
    }

    private val scanLogLock = Any()
    private fun appendScanLog(line: String) {
        synchronized(scanLogLock) { _scanLog.value = (_scanLog.value + line).takeLast(250) }
    }

    fun selectEndpoint(endpoint: ScannedEndpoint) {
        val formatted = AetherEndpoint.of(endpoint.ipAddress, endpoint.port.toString())?.toString()
            ?: endpoint.formattedEndpoint()
        _currentKey.value = _currentKey.value.copy(endpoint = formatted)
        storage.loadAccount()?.let { acct ->
            storage.saveAccount(acct.copy(endpoint = formatted))
        }
    }

    fun toggleFavoriteEndpoint(endpoint: ScannedEndpoint) {
        val targetKey = endpoint.formattedEndpoint()
        val updated = sortEndpoints(
            _scannedEndpoints.value.map { ep ->
                if (ep.formattedEndpoint() == targetKey) ep.copy(isFavorite = !ep.isFavorite) else ep
            }
        )
        _scannedEndpoints.value = updated
        storage.saveEndpoints(updated)
    }

    fun addCustomEndpoint(address: String, port: String, protocol: String): String? {
        val parsed = AetherEndpoint.of(address.trim(), port.trim()) ?: return "invalid"
        val key = parsed.toString()
        if (_scannedEndpoints.value.any { it.formattedEndpoint() == key }) return "duplicate"
        val newEp = ScannedEndpoint(
            ipAddress = parsed.host,
            port = parsed.port,
            pingMs = 0,
            packetLoss = 0.0,
            speedMbps = 0.0,
            isOptimal = false,
            protocol = protocol,
            isFavorite = true,
            isCustom = true
        )
        val updated = sortEndpoints(listOf(newEp) + _scannedEndpoints.value)
        _scannedEndpoints.value = updated
        storage.saveEndpoints(updated)
        selectEndpoint(newEp)
        return null
    }

    fun removeEndpoint(endpoint: ScannedEndpoint) {
        val targetKey = endpoint.formattedEndpoint()
        val updated = _scannedEndpoints.value.filterNot { it.formattedEndpoint() == targetKey }
        _scannedEndpoints.value = updated
        storage.saveEndpoints(updated)
        if (_currentKey.value.endpoint == targetKey) {
            updated.firstOrNull()?.let { selectEndpoint(it) }
        }
    }

    fun repingEndpoint(endpoint: ScannedEndpoint) {
        val key = endpoint.formattedEndpoint()
        if (_probingEndpointKey.value != null) return
        viewModelScope.launch {
            _probingEndpointKey.value = key
            _scanError.value = null
            try {
                val probeProto = when {
                    endpoint.protocol == "HTTP/2" -> "HTTP/2 MASQUE"
                    endpoint.protocol == "HTTP/3" -> "HTTP/3 MASQUE"
                    else -> _settings.value.protocolVersion
                }
                val probed = MasqueEndpointScanner.probeSingleEndpoint(
                    ip = endpoint.ipAddress,
                    port = endpoint.port,
                    protocolVersion = probeProto,
                    sni = _settings.value.masqueSni,
                    account = storage.loadAccount(),
                    nat64Enabled = _settings.value.nat64Enabled,
                    nat64Prefix = _settings.value.nat64Prefix
                )
                if (probed != null) {
                    val updated = sortEndpoints(
                        _scannedEndpoints.value.map { ep ->
                            if (ep.formattedEndpoint() == key) {
                                probed.copy(
                                    isFavorite = ep.isFavorite,
                                    isCustom = ep.isCustom,
                                    isOptimal = ep.isOptimal
                                )
                            } else {
                                ep
                            }
                        }
                    )
                    _scannedEndpoints.value = updated
                    storage.saveEndpoints(updated)
                    appendScanLog("[+] re-ping ok $key rtt=${probed.pingMs}ms (${probed.protocol})")
                } else {
                    _scanError.value = "Endpoint $key did not respond to MASQUE probe."
                    appendScanLog("[-] re-ping failed $key")
                }
            } finally {
                _probingEndpointKey.value = null
            }
        }
    }

    fun clearScanError() {
        _scanError.value = null
    }

    fun updateSettings(newSettings: VpnSettings) {
        _settings.value = newSettings
        storage.saveSettings(newSettings)
    }

    fun checkForUpdate() {
        if (_updateState.value is AppUpdateState.Checking ||
            _updateState.value is AppUpdateState.Downloading
        ) return
        updateJob?.cancel()
        updateJob = viewModelScope.launch {
            _updateState.value = AppUpdateState.Checking
            val result = AppUpdateManager.checkLatestRelease()
            result.onSuccess { checkResult ->
                _updateState.value = when (checkResult) {
                    is UpdateCheckResult.UpdateAvailable -> AppUpdateState.Available(checkResult.info)
                    is UpdateCheckResult.UpToDate -> AppUpdateState.UpToDate(checkResult.currentVersion)
                }
            }.onFailure { err ->
                _updateState.value = AppUpdateState.Error(
                    message = err.message ?: "Unable to check for updates."
                )
            }
        }
    }

    fun startUpdateDownload(info: AppUpdateInfo) {
        if (_updateState.value is AppUpdateState.Downloading) return
        updateJob?.cancel()
        updateJob = viewModelScope.launch {
            _updateState.value = AppUpdateState.Downloading(
                info = info,
                bytesDownloaded = 0L,
                totalBytes = info.apkSizeBytes.takeIf { it > 0L } ?: -1L,
                progress = if (info.apkSizeBytes > 0L) 0f else null
            )
            try {
                val result = AppUpdateManager.downloadApk(
                    context = getApplication(),
                    info = info,
                    onProgress = { downloaded, total ->
                        val frac = if (total > 0L) {
                            (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                        } else {
                            null
                        }
                        _updateState.value = AppUpdateState.Downloading(
                            info = info,
                            bytesDownloaded = downloaded,
                            totalBytes = total,
                            progress = frac
                        )
                    }
                )
                result.onSuccess { apkFile ->
                    val needsPerm = !AppUpdateManager.canRequestPackageInstalls(getApplication())
                    _updateState.value = AppUpdateState.ReadyToInstall(
                        info = info,
                        apkFile = apkFile,
                        needsPermission = needsPerm
                    )
                }.onFailure { err ->
                    _updateState.value = AppUpdateState.Error(
                        message = err.message ?: "Failed to download update.",
                        retryInfo = info
                    )
                }
            } catch (ce: CancellationException) {
                if (_updateState.value is AppUpdateState.Downloading) {
                    _updateState.value = AppUpdateState.Idle
                }
                throw ce
            }
        }
    }

    fun cancelUpdateDownload() {
        updateJob?.cancel()
        updateJob = null
        _updateState.value = AppUpdateState.Idle
    }

    fun dismissUpdateDialog() {
        if (_updateState.value is AppUpdateState.Downloading) return
        _updateState.value = AppUpdateState.Idle
    }

    fun refreshInstallPermissionState() {
        val current = _updateState.value
        if (current is AppUpdateState.ReadyToInstall) {
            val needsPerm = !AppUpdateManager.canRequestPackageInstalls(getApplication())
            _updateState.value = current.copy(needsPermission = needsPerm)
        }
    }

    private fun sortEndpoints(list: List<ScannedEndpoint>): List<ScannedEndpoint> {
        return list
            .distinctBy { it.formattedEndpoint() }
            .sortedWith(
                compareByDescending<ScannedEndpoint> { it.isFavorite }
                    .thenBy { if (it.pingMs > 0) it.pingMs else Int.MAX_VALUE }
                    .thenBy { it.packetLoss }
            )
    }
}
