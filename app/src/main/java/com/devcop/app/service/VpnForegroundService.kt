package com.devcop.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import com.devcop.app.MainActivity
import com.devcop.app.R
import com.devcop.app.data.MasqueAccount
import com.devcop.app.data.MasqueStorage
import com.devcop.app.data.VpnSettings
import com.devcop.app.masque.AetherEndpoint
import com.devcop.app.masque.DerCertGenerator
import com.devcop.app.masque.MasqueHttp2Tunnel
import com.devcop.app.masque.MasqueHttp3Tunnel
import com.devcop.app.masque.MasqueRegistrar
import com.devcop.app.masque.MasqueTlsConfig
import com.devcop.app.masque.MasqueTunnel
import com.devcop.app.masque.Nat64Config
import com.devcop.app.masque.SplitTunnelConfig
import com.devcop.app.masque.TunAppFilterPlan
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.KeyPair
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

class VpnForegroundService : VpnService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lifecycleMutex = Mutex()
    private var connectJob: Job? = null
    private var pingJob: Job? = null
    private var handoffJob: Job? = null
    private var reconnectJob: Job? = null

    @Volatile
    private var reconnectAttempt: Int = 0

    @Volatile
    private var forceHardenedTlsRetry: Boolean = false

    @Volatile
    private var activeTunnel: MasqueTunnel? = null

    @Volatile
    private var connectingTunnel: MasqueTunnel? = null

    @Volatile
    private var tunInterface: ParcelFileDescriptor? = null

    private var tunReaderThread: Thread? = null
    private val isTearingDown = AtomicBoolean(false)
    private val sessionGeneration = AtomicLong(0L)

    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private val underlyingLock = Any()
    private val trackedNetworks = LinkedHashMap<Long, Pair<Network, NetworkCapabilities?>>()

    @Volatile
    private var activePhysicalNetworkHandle: Long? = null

    @Volatile
    private var sessionEndpointOverride: String? = null

    @Volatile
    private var sessionProtocolOverride: String? = null

    private val notificationLargeIcon: Bitmap? by lazy {
        runCatching {
            BitmapFactory.decodeResource(resources, R.drawable.ic_launcher_foreground_asset)
        }.getOrNull()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISCONNECT -> {
                disconnectAndStop()
                return START_NOT_STICKY
            }
            ACTION_CONNECT -> {
                val endpointOverride = intent.getStringExtra(EXTRA_ENDPOINT)
                val protocolOverride = intent.getStringExtra(EXTRA_PROTOCOL)
                reconnectAttempt = 0
                forceHardenedTlsRetry = false
                startForegroundWithNotification(getString(R.string.app_name), "Connecting via MASQUE...")
                startTunnelSession(endpointOverride, protocolOverride)
                return START_NOT_STICKY
            }
            else -> {
                startForegroundWithNotification(getString(R.string.app_name), "Disconnecting...")
                disconnectAndStop()
                return START_NOT_STICKY
            }
        }
    }

    private fun startTunnelSession(endpointOverride: String?, protocolOverride: String?) {
        val myGeneration = sessionGeneration.incrementAndGet()
        sessionEndpointOverride = endpointOverride
        sessionProtocolOverride = protocolOverride

        isTearingDown.set(true)
        val prevConnect = connectJob
        val prevPing = pingJob
        val prevHandoff = handoffJob
        val prevReconnect = reconnectJob
        pingJob = null
        handoffJob = null
        reconnectJob = null

        connectJob = serviceScope.launch {
            prevReconnect?.cancel()
            prevHandoff?.cancel()
            prevPing?.cancel()
            prevConnect?.cancel()

            val readyToStart = lifecycleMutex.withLock {
                cleanupTunnelResources()
                runCatching { prevConnect?.join() }
                if (sessionGeneration.get() != myGeneration) {
                    false
                } else {
                    isTearingDown.set(false)
                    true
                }
            }
            if (!readyToStart) return@launch

            try {
                val storage = MasqueStorage(applicationContext)
                val settings = storage.loadSettings()
                val protocol = protocolOverride ?: settings.protocolVersion

                var account = storage.loadAccount()
                val scannedEndpoints = storage.loadEndpoints()
                val scannedBest = scannedEndpoints.firstOrNull()?.formattedEndpoint()
                val explicitEndpoint = endpointOverride ?: scannedBest

                VpnStateHolder.setConnecting(
                    explicitEndpoint ?: account?.endpoint ?: DEFAULT_ENDPOINT,
                    protocol
                )

                if (account == null) {
                    val regResult = MasqueRegistrar.register(explicitEndpoint)
                    account = regResult.getOrElse { err ->
                        throw IOException("MASQUE registration failed: ${err.message}", err)
                    }
                    storage.saveAccount(account)
                }

                val targetEndpoint = explicitEndpoint ?: account.endpoint.ifBlank { DEFAULT_ENDPOINT }
                val parsedEndpoint = parseEndpoint(targetEndpoint)
                val resolvedSni = MasqueTlsConfig.masqueSniOrDefault(settings.masqueSni)
                val privateKey = DerCertGenerator.decodePrivateKey(account.privateKeyPkcs8Base64)
                val publicKey = DerCertGenerator.decodePublicKey(account.publicKeySpkiBase64)
                val keyPair = KeyPair(publicKey, privateKey)
                val (clientCert, updatedCertBase64) = DerCertGenerator.resolveOrCreateClientCertificate(
                    keyPair,
                    account.clientCertDerBase64
                )
                if (updatedCertBase64 != null) {
                    account = account.copy(clientCertDerBase64 = updatedCertBase64)
                    storage.saveAccount(account)
                }
                val peerPubKey = runCatching {
                    DerCertGenerator.parsePemPublicKey(account.peerPublicKeyPem)
                }.getOrNull()

                val tunOutRef = java.util.concurrent.atomic.AtomicReference<FileOutputStream?>(null)
                val tunWriteLock = Any()

                val onPacketFromTunnel: (ByteArray, Int, Int) -> Unit = { packet, offset, length ->
                    val out = tunOutRef.get()
                    if (out != null && isValidIpPacket(packet, offset, length)) {
                        try {
                            synchronized(tunWriteLock) {
                                out.write(packet, offset, length)
                            }
                            VpnStateHolder.addRxBytes(length.toLong())
                        } catch (_: Throwable) {
                            // TUN closing
                        }
                    }
                }

                val sessionEstablished = AtomicBoolean(false)
                val onTunnelDisconnected: (Throwable?) -> Unit = { err ->
                    if (!isTearingDown.get() && sessionGeneration.get() == myGeneration) {
                        Log.w(TAG, "MASQUE tunnel disconnected: ${err?.message}")
                        if (MasqueHttp2Tunnel.isTlsRecordMacError(err)) {
                            forceHardenedTlsRetry = true
                        }
                        if (sessionEstablished.get() && reconnectAttempt < MAX_RECONNECT_ATTEMPTS) {
                            scheduleAutoReconnect(
                                endpointOverride = endpointOverride,
                                protocolOverride = protocolOverride,
                                lastError = err
                            )
                        } else {
                            if (err != null) {
                                VpnStateHolder.setError(MasqueHttp2Tunnel.formatUserFacingError(err))
                            }
                            disconnectAndStop(keepError = err != null)
                        }
                    }
                }

                val matchedScannedProtocol = scannedEndpoints
                    .firstOrNull { it.formattedEndpoint() == parsedEndpoint.toString() }
                    ?.protocol

                val backupEndpoints = if (endpointOverride == null) {
                    buildBackupEndpoints(
                        primary = parsedEndpoint,
                        scannedEndpoints = scannedEndpoints
                    )
                } else {
                    emptyList()
                }

                val (tunnel, connectedEndpoint) = connectBestTunnel(
                    protocol = protocol,
                    primaryEndpoint = parsedEndpoint,
                    backupEndpoints = backupEndpoints,
                    sni = resolvedSni,
                    nat64Enabled = settings.nat64Enabled,
                    nat64Prefix = settings.nat64Prefix,
                    clientCert = clientCert,
                    privateKey = privateKey,
                    peerPubKey = peerPubKey,
                    onPacketReceived = onPacketFromTunnel,
                    onDisconnected = onTunnelDisconnected,
                    scannedEndpointProtocol = matchedScannedProtocol
                )
                if (isTearingDown.get() || sessionGeneration.get() != myGeneration) {
                    runCatching { tunnel.close() }
                    return@launch
                }
                activeTunnel = tunnel

                val pfd = establishTun(account, settings)
                    ?: throw IOException("Failed to establish Android TUN interface")
                if (isTearingDown.get() || sessionGeneration.get() != myGeneration) {
                    runCatching { pfd.close() }
                    runCatching { tunnel.close() }
                    activeTunnel = null
                    return@launch
                }
                tunInterface = pfd
                tunOutRef.set(FileOutputStream(pfd.fileDescriptor))
                startUnderlyingNetworkMonitoring()

                val formattedEndpoint = connectedEndpoint.toString()
                val initialPing = tunnel.measurePingMs() ?: 0
                if (isTearingDown.get() || sessionGeneration.get() != myGeneration) return@launch

                sessionEstablished.set(true)
                reconnectAttempt = 0
                forceHardenedTlsRetry = false
                VpnStateHolder.setConnected(
                    protocol = tunnel.protocolName,
                    endpoint = formattedEndpoint,
                    initialPingMs = initialPing
                )
                updateNotification(
                    title = getString(R.string.app_name),
                    content = "${tunnel.protocolName} • $formattedEndpoint"
                )

                // Start TUN -> Tunnel packet pump
                startTunReader(pfd, tunnel, settings.mtu)

                // Only poll byte counters & tunnel RTT while UI is visible and screen is interactive.
                // When backgrounded or screen-off, suspend cleanly so CPU and mobile radio can sleep.
                val powerManager = getSystemService(PowerManager::class.java)
                pingJob = serviceScope.launch {
                    VpnStateHolder.isUiVisible.collectLatest { uiVisible ->
                        if (!uiVisible) return@collectLatest
                        var elapsedSincePingMs = PING_INTERVAL_MS
                        while (isActive && !isTearingDown.get() && sessionGeneration.get() == myGeneration) {
                            if (powerManager?.isInteractive != false) {
                                VpnStateHolder.flushBytes()
                                if (elapsedSincePingMs >= PING_INTERVAL_MS) {
                                    elapsedSincePingMs = 0L
                                    val ping = runCatching { tunnel.measurePingMs() }.getOrNull()
                                    if (ping != null && ping > 0) {
                                        VpnStateHolder.updatePing(ping)
                                    }
                                }
                                delay(METRICS_INTERVAL_MS)
                                elapsedSincePingMs += METRICS_INTERVAL_MS
                            } else {
                                delay(SCREEN_OFF_POLL_MS)
                            }
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                if (sessionGeneration.get() == myGeneration && !isTearingDown.get()) {
                    Log.e(TAG, "Failed to start MASQUE VPN", t)
                    if (MasqueHttp2Tunnel.isTlsRecordMacError(t)) {
                        forceHardenedTlsRetry = true
                    }
                    if (reconnectAttempt in 1 until MAX_RECONNECT_ATTEMPTS) {
                        scheduleAutoReconnect(
                            endpointOverride = endpointOverride,
                            protocolOverride = protocolOverride,
                            lastError = t
                        )
                    } else {
                        VpnStateHolder.setError(MasqueHttp2Tunnel.formatUserFacingError(t))
                        disconnectAndStop(keepError = true)
                    }
                }
            }
        }
    }

    private fun buildBackupEndpoints(
        primary: AetherEndpoint,
        scannedEndpoints: List<com.devcop.app.data.ScannedEndpoint>
    ): List<AetherEndpoint> {
        val primaryStr = primary.toString()
        val result = mutableListOf<AetherEndpoint>()
        val seen = hashSetOf(primaryStr)
        // Prefer other scanned endpoints first, then well-known Cloudflare MASQUE seed IPs.
        for (ep in scannedEndpoints) {
            val parsed = AetherEndpoint.parse(ep.formattedEndpoint()) ?: continue
            if (seen.add(parsed.toString())) {
                result.add(parsed)
            }
        }
        for (fallback in DEFAULT_BACKUP_ENDPOINTS) {
            val parsed = AetherEndpoint.parse(fallback) ?: continue
            if (seen.add(parsed.toString())) {
                result.add(parsed)
            }
        }
        return result
    }

    private suspend fun connectHttp2WithRetry(
        primaryEndpoint: AetherEndpoint,
        backupEndpoints: List<AetherEndpoint>,
        sni: String,
        nat64Enabled: Boolean,
        nat64Prefix: String,
        clientCert: java.security.cert.X509Certificate,
        privateKey: java.security.PrivateKey,
        peerPubKey: java.security.PublicKey?,
        onPacketReceived: (ByteArray, Int, Int) -> Unit,
        onDisconnected: (Throwable?) -> Unit,
        scannedEndpointProtocol: String? = null,
        explicitH2Only: Boolean = false
    ): Pair<MasqueTunnel, AetherEndpoint> {
        var lastError: Throwable? = null
        var nextPreferChaCha20 = forceHardenedTlsRetry

        for (attempt in 0 until H2_CONNECT_MAX_ATTEMPTS) {
            if (isTearingDown.get()) {
                throw lastError ?: IOException("Connection cancelled")
            }
            val target = if (attempt == H2_CONNECT_MAX_ATTEMPTS - 1 && backupEndpoints.isNotEmpty()) {
                backupEndpoints.first()
            } else {
                primaryEndpoint
            }
            val connectHost = Nat64Config.synthesizeAddress(target.host, nat64Enabled, nat64Prefix)
            val useTickets = if (attempt == 0) !forceHardenedTlsRetry else false
            val preferChaCha = nextPreferChaCha20 || attempt == H2_CONNECT_MAX_ATTEMPTS - 1

            val h2 = MasqueHttp2Tunnel(
                endpointIp = connectHost,
                endpointPort = target.port,
                clientCertificate = clientCert,
                clientPrivateKey = privateKey,
                peerPublicKey = peerPubKey,
                sni = sni,
                useSessionTickets = useTickets,
                preferChaCha20 = preferChaCha,
                protectSocket = { sock -> protect(sock) }
            )
            try {
                connectingTunnel = h2
                h2.connect(onPacketReceived, onDisconnected)
                connectingTunnel = null
                if (attempt > 0) {
                    Log.i(TAG, "HTTP/2 MASQUE connected on retry #${attempt + 1} via $target")
                }
                return h2 to target
            } catch (err: Throwable) {
                connectingTunnel = null
                lastError = err
                if (isTearingDown.get()) throw err
                if (explicitH2Only &&
                    scannedEndpointProtocol != null &&
                    scannedEndpointProtocol.contains("HTTP/3") &&
                    !scannedEndpointProtocol.contains("HTTP/2")
                ) {
                    throw IOException("HTTP/2 MASQUE failed on HTTP/3-verified endpoint. Switch Tunnel Protocol to HTTP/3 MASQUE or Auto.", err)
                }
                if (MasqueHttp2Tunnel.isTlsRecordMacError(err)) {
                    nextPreferChaCha20 = true
                    forceHardenedTlsRetry = true
                }
                val isLastAttempt = attempt == H2_CONNECT_MAX_ATTEMPTS - 1
                if (isLastAttempt || !MasqueHttp2Tunnel.isTransientConnectError(err)) {
                    throw err
                }
                val backoffMs = H2_RETRY_BASE_DELAY_MS * (attempt + 1)
                Log.w(
                    TAG,
                    "HTTP/2 MASQUE attempt ${attempt + 1}/$H2_CONNECT_MAX_ATTEMPTS failed (${err.message}); " +
                        "retrying in ${backoffMs}ms with fresh TLS handshake"
                )
                delay(backoffMs)
            }
        }
        throw lastError ?: IOException("MASQUE HTTP/2 connection failed")
    }

    private suspend fun connectBestTunnel(
        protocol: String,
        primaryEndpoint: AetherEndpoint,
        backupEndpoints: List<AetherEndpoint>,
        sni: String,
        nat64Enabled: Boolean,
        nat64Prefix: String,
        clientCert: java.security.cert.X509Certificate,
        privateKey: java.security.PrivateKey,
        peerPubKey: java.security.PublicKey?,
        onPacketReceived: (ByteArray, Int, Int) -> Unit,
        onDisconnected: (Throwable?) -> Unit,
        scannedEndpointProtocol: String? = null
    ): Pair<MasqueTunnel, AetherEndpoint> {
        if (protocol == "HTTP/2 MASQUE") {
            return connectHttp2WithRetry(
                primaryEndpoint = primaryEndpoint,
                backupEndpoints = backupEndpoints,
                sni = sni,
                nat64Enabled = nat64Enabled,
                nat64Prefix = nat64Prefix,
                clientCert = clientCert,
                privateKey = privateKey,
                peerPubKey = peerPubKey,
                onPacketReceived = onPacketReceived,
                onDisconnected = onDisconnected,
                scannedEndpointProtocol = scannedEndpointProtocol,
                explicitH2Only = true
            )
        }

        val h3ConnectHost = Nat64Config.synthesizeAddress(primaryEndpoint.host, nat64Enabled, nat64Prefix)

        if (protocol == "HTTP/3 MASQUE") {
            return try {
                val h3 = MasqueHttp3Tunnel(
                    endpointIp = h3ConnectHost,
                    endpointPort = primaryEndpoint.port,
                    clientCertificate = clientCert,
                    clientPrivateKey = privateKey,
                    peerPublicKey = peerPubKey,
                    sni = sni,
                    protectDatagramSocket = { sock -> protect(sock) }
                )
                connectingTunnel = h3
                h3.connect(onPacketReceived, onDisconnected)
                connectingTunnel = null
                h3 to primaryEndpoint
            } catch (err: Throwable) {
                connectingTunnel = null
                if (scannedEndpointProtocol != null && scannedEndpointProtocol.contains("HTTP/2") && !scannedEndpointProtocol.contains("HTTP/3")) {
                    throw IOException("HTTP/3 MASQUE failed on HTTP/2-verified endpoint. Switch Tunnel Protocol to HTTP/2 MASQUE or Auto.", err)
                }
                throw err
            }
        }

        // Auto mode ("HTTP/3 & HTTP/2"): try HTTP/3 QUIC first, fall back to HTTP/2 TCP+TLS with retry
        return try {
            val h3 = MasqueHttp3Tunnel(
                endpointIp = h3ConnectHost,
                endpointPort = primaryEndpoint.port,
                clientCertificate = clientCert,
                clientPrivateKey = privateKey,
                peerPublicKey = peerPubKey,
                sni = sni,
                protectDatagramSocket = { sock -> protect(sock) }
            )
            connectingTunnel = h3
            h3.connect(onPacketReceived, onDisconnected)
            connectingTunnel = null
            h3 to primaryEndpoint
        } catch (h3Error: Throwable) {
            connectingTunnel = null
            if (isTearingDown.get()) throw h3Error
            Log.w(TAG, "HTTP/3 MASQUE failed (${h3Error.message}), falling back to HTTP/2 MASQUE")
            connectHttp2WithRetry(
                primaryEndpoint = primaryEndpoint,
                backupEndpoints = backupEndpoints,
                sni = sni,
                nat64Enabled = nat64Enabled,
                nat64Prefix = nat64Prefix,
                clientCert = clientCert,
                privateKey = privateKey,
                peerPubKey = peerPubKey,
                onPacketReceived = onPacketReceived,
                onDisconnected = onDisconnected,
                scannedEndpointProtocol = scannedEndpointProtocol,
                explicitH2Only = false
            )
        }
    }

    private fun startTunReader(pfd: ParcelFileDescriptor, tunnel: MasqueTunnel, mtu: Int) {
        tunReaderThread = thread(start = true, isDaemon = true, name = "devcop-tun-reader") {
            val buf = ByteArray(maxOf(mtu + 128, 4096))
            val input = FileInputStream(pfd.fileDescriptor)
            try {
                while (!isTearingDown.get()) {
                    val read = input.read(buf)
                    if (read < 0) break
                    if (read > 0) {
                        tunnel.sendPacket(buf, read)
                        VpnStateHolder.addTxBytes(read.toLong())
                    }
                }
            } catch (_: Throwable) {
                // Expected when TUN fd is closed on disconnect
            }
        }
    }

    private fun establishTun(account: MasqueAccount, settings: VpnSettings): ParcelFileDescriptor? {
        val cleanV6 = account.ipv6.trim().substringBefore('/')
        if (settings.enableIPv6 && cleanV6.isNotBlank()) {
            try {
                val builder = buildBaseTunBuilder(account, settings).apply {
                    addAddress(cleanV6, 128)
                    addRoute("::", 0)
                    addDnsServer("2606:4700:4700::1111")
                }
                val pfd = builder.establish()
                if (pfd != null) return pfd
            } catch (t: Throwable) {
                Log.w(TAG, "IPv6 TUN setup failed, falling back to IPv4 only: ${t.message}")
            }
        }
        return buildBaseTunBuilder(account, settings).establish()
    }

    private fun buildBaseTunBuilder(account: MasqueAccount, settings: VpnSettings): Builder {
        val cleanV4 = account.ipv4.trim().substringBefore('/').ifBlank { "172.16.0.2" }
        return Builder().apply {
            setSession("Dev.Cop VPN")
            setMtu(settings.mtu.coerceIn(1280, 1500))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                setMetered(false)
            }
            addAddress(cleanV4, 32)
            addRoute("0.0.0.0", 0)
            addDnsServer("1.1.1.1")
            addDnsServer("1.0.0.1")
            when (
                val appPlan = SplitTunnelConfig.resolvePlan(
                    enabled = settings.splitTunnelEnabled,
                    mode = settings.splitTunnelMode,
                    selectedPackages = settings.splitTunnelApps,
                    selfPackageName = packageName
                )
            ) {
                is TunAppFilterPlan.AllowApps -> {
                    var addedCount = 0
                    for (pkg in appPlan.packages) {
                        if (runCatching { addAllowedApplication(pkg) }.isSuccess) {
                            addedCount++
                        }
                    }
                    if (addedCount == 0) {
                        runCatching { addDisallowedApplication(packageName) }
                    }
                }
                is TunAppFilterPlan.DisallowApps -> {
                    for (pkg in appPlan.packages) {
                        runCatching { addDisallowedApplication(pkg) }
                    }
                }
            }
        }
    }

    private fun startUnderlyingNetworkMonitoring() {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        stopUnderlyingNetworkMonitoring(cm)

        val initialOrdered = synchronized(underlyingLock) {
            trackedNetworks.clear()
            @Suppress("DEPRECATION")
            for (net in cm.allNetworks) {
                val caps = runCatching { cm.getNetworkCapabilities(net) }.getOrNull() ?: continue
                if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                ) {
                    trackedNetworks[net.networkHandle] = net to caps
                }
            }
            val ordered = selectOrderedUnderlyingNetworksLocked()
            activePhysicalNetworkHandle = ordered.firstOrNull()?.networkHandle
            ordered
        }
        if (initialOrdered.isNotEmpty()) {
            runCatching { setUnderlyingNetworks(initialOrdered.toTypedArray()) }
        }

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val caps = runCatching { cm.getNetworkCapabilities(network) }.getOrNull()
                if (caps != null && !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) return
                val ordered = synchronized(underlyingLock) {
                    trackedNetworks[network.networkHandle] = network to caps
                    selectOrderedUnderlyingNetworksLocked()
                }
                handleUnderlyingNetworksUpdated(ordered)
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                if (!networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) return
                val ordered = synchronized(underlyingLock) {
                    trackedNetworks[network.networkHandle] = network to networkCapabilities
                    selectOrderedUnderlyingNetworksLocked()
                }
                handleUnderlyingNetworksUpdated(ordered)
            }

            override fun onLost(network: Network) {
                val ordered = synchronized(underlyingLock) {
                    trackedNetworks.remove(network.networkHandle)
                    selectOrderedUnderlyingNetworksLocked()
                }
                handleUnderlyingNetworksUpdated(ordered)
            }
        }

        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        runCatching {
            cm.registerNetworkCallback(request, callback)
            networkCallback = callback
        }
    }

    private fun stopUnderlyingNetworkMonitoring(
        cm: ConnectivityManager? = getSystemService(ConnectivityManager::class.java)
    ) {
        val cb = networkCallback ?: return
        networkCallback = null
        runCatching { cm?.unregisterNetworkCallback(cb) }
        synchronized(underlyingLock) {
            trackedNetworks.clear()
        }
        activePhysicalNetworkHandle = null
    }

    private fun selectOrderedUnderlyingNetworksLocked(): List<Network> {
        return trackedNetworks.values
            .sortedByDescending { (_, caps) -> scoreNetworkCapabilities(caps) }
            .map { (net, _) -> net }
    }

    private fun scoreNetworkCapabilities(caps: NetworkCapabilities?): Int {
        if (caps == null) return 0
        var score = 0
        if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) score += 100
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) score += 30
        else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) score += 20
        else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) score += 10
        return score
    }

    private fun handleUnderlyingNetworksUpdated(ordered: List<Network>) {
        if (isTearingDown.get() || tunInterface == null) return
        runCatching {
            setUnderlyingNetworks(if (ordered.isNotEmpty()) ordered.toTypedArray() else emptyArray())
        }

        val newPrimaryHandle = ordered.firstOrNull()?.networkHandle
        if (newPrimaryHandle == null) {
            // Mark loss of all physical networks so returning connectivity triggers migration/reconnect
            activePhysicalNetworkHandle = -1L
            return
        }
        val currentHandle = activePhysicalNetworkHandle
        if (currentHandle == null) {
            activePhysicalNetworkHandle = newPrimaryHandle
            return
        }
        if (newPrimaryHandle == currentHandle || activeTunnel == null) return

        handoffJob?.cancel()
        handoffJob = serviceScope.launch {
            delay(HANDOFF_DEBOUNCE_MS)
            if (isTearingDown.get()) return@launch
            val latestPrimary = synchronized(underlyingLock) {
                selectOrderedUnderlyingNetworksLocked().firstOrNull()?.networkHandle
            } ?: return@launch
            if (latestPrimary == activePhysicalNetworkHandle) return@launch
            val tunnel = activeTunnel ?: return@launch

            Log.i(TAG, "Network changed ($activePhysicalNetworkHandle -> $latestPrimary), migrating tunnel")
            val migrated = runCatching { tunnel.migrateNetwork() }.getOrDefault(false)
            if (migrated && !isTearingDown.get()) {
                activePhysicalNetworkHandle = latestPrimary
                Log.i(TAG, "QUIC connection migration succeeded")
            } else if (!isTearingDown.get()) {
                Log.i(TAG, "Reconnecting ${tunnel.protocolName} on new underlying network")
                startTunnelSession(sessionEndpointOverride, sessionProtocolOverride)
            }
        }
    }

    private fun isValidIpPacket(packet: ByteArray, offset: Int, length: Int): Boolean {
        if (offset < 0 || length <= 0 || offset + length > packet.size) return false
        val version = (packet[offset].toInt() ushr 4) and 0x0F
        return (version == 4 && length >= 20) || (version == 6 && length >= 40)
    }

    private fun parseEndpoint(endpoint: String): AetherEndpoint {
        AetherEndpoint.parse(endpoint)?.let { return it }
        AetherEndpoint.of(endpoint, "443")?.let { return it }
        throw IllegalArgumentException("Invalid MASQUE endpoint '$endpoint': expected canonical IPv4:port or [IPv6]:port")
    }

    private fun scheduleAutoReconnect(
        endpointOverride: String?,
        protocolOverride: String?,
        lastError: Throwable?
    ) {
        val nextAttempt = ++reconnectAttempt
        val isBadRecordMac = MasqueHttp2Tunnel.isTlsRecordMacError(lastError)
        val delayMs = if (isBadRecordMac && nextAttempt == 1) {
            750L
        } else {
            RECONNECT_BASE_DELAY_MS * (1L shl (nextAttempt - 1).coerceAtMost(2))
        }
        Log.i(TAG, "Scheduling auto-reconnect attempt $nextAttempt/$MAX_RECONNECT_ATTEMPTS in ${delayMs}ms (${lastError?.message})")

        val prevGen = sessionGeneration.incrementAndGet()
        isTearingDown.set(true)
        val prevConnect = connectJob
        val prevPing = pingJob
        val prevHandoff = handoffJob
        connectJob = null
        pingJob = null
        handoffJob = null

        val targetDisplay = endpointOverride ?: sessionEndpointOverride ?: DEFAULT_ENDPOINT
        val protoDisplay = protocolOverride ?: sessionProtocolOverride ?: ""
        VpnStateHolder.setConnecting(targetDisplay, protoDisplay)
        updateNotification(
            title = getString(R.string.app_name),
            content = "Reconnecting ($nextAttempt/$MAX_RECONNECT_ATTEMPTS)..."
        )

        reconnectJob?.cancel()
        reconnectJob = serviceScope.launch {
            prevHandoff?.cancel()
            prevPing?.cancel()
            prevConnect?.cancel()
            lifecycleMutex.withLock {
                cleanupTunnelResources()
                runCatching { prevConnect?.join() }
            }
            delay(delayMs)
            if (sessionGeneration.get() == prevGen) {
                startTunnelSession(endpointOverride, protocolOverride)
            }
        }
    }

    private fun disconnectAndStop(keepError: Boolean = false) {
        val myDisconnectGen = sessionGeneration.incrementAndGet()
        isTearingDown.set(true)
        reconnectAttempt = 0
        forceHardenedTlsRetry = false
        val prevConnect = connectJob
        val prevPing = pingJob
        val prevHandoff = handoffJob
        val prevReconnect = reconnectJob
        connectJob = null
        pingJob = null
        handoffJob = null
        reconnectJob = null

        serviceScope.launch {
            prevReconnect?.cancel()
            prevHandoff?.cancel()
            prevPing?.cancel()
            prevConnect?.cancel()
            lifecycleMutex.withLock {
                cleanupTunnelResources()
                runCatching { prevConnect?.join() }
                if (sessionGeneration.get() == myDisconnectGen) {
                    if (!keepError) {
                        VpnStateHolder.setDisconnected()
                    }
                    withContext(Dispatchers.Main.immediate) {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                }
            }
        }
    }

    private fun cleanupTunnelResources() {
        stopUnderlyingNetworkMonitoring()
        runCatching { connectingTunnel?.close() }
        connectingTunnel = null
        runCatching { activeTunnel?.close() }
        activeTunnel = null
        runCatching { tunInterface?.close() }
        tunInterface = null
        runCatching { tunReaderThread?.interrupt() }
        tunReaderThread = null
    }

    private fun startForegroundWithNotification(title: String, content: String) {
        ensureNotificationChannel()
        val notification = buildNotification(title, content)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(title: String, content: String) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.notify(NOTIFICATION_ID, buildNotification(title, content))
    }

    private fun ensureNotificationChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val existing = nm.getNotificationChannel(CHANNEL_ID)
        if (existing == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Dev.Cop VPN Tunnel",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Active MASQUE VPN connection status"
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(title: String, content: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val disconnectIntent = Intent(this, VpnForegroundService::class.java).apply {
            action = ACTION_DISCONNECT
        }
        val disconnectPending = PendingIntent.getService(
            this,
            1,
            disconnectIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(content)
            .setSmallIcon(R.drawable.ic_vpn_notification)
            .apply {
                notificationLargeIcon?.let { setLargeIcon(it) }
            }
            .setColor(0xFF0284C7.toInt())
            .setContentIntent(openPending)
            .setOngoing(true)
            .addAction(0, getString(R.string.disconnect), disconnectPending)
            .build()
    }

    override fun onRevoke() {
        disconnectAndStop()
        super.onRevoke()
    }

    override fun onDestroy() {
        sessionGeneration.incrementAndGet()
        isTearingDown.set(true)
        connectJob?.cancel()
        pingJob?.cancel()
        handoffJob?.cancel()
        reconnectJob?.cancel()
        runCatching {
            val cm = getSystemService(ConnectivityManager::class.java)
            networkCallback?.let { cm?.unregisterNetworkCallback(it) }
            networkCallback = null
        }
        val toCloseConnecting = connectingTunnel
        val toCloseActive = activeTunnel
        val toCloseTun = tunInterface
        val readerToInterrupt = tunReaderThread
        connectingTunnel = null
        activeTunnel = null
        tunInterface = null
        tunReaderThread = null
        if (toCloseConnecting != null || toCloseActive != null || toCloseTun != null) {
            thread(start = true, isDaemon = true, name = "devcop-vpn-destroy-cleanup") {
                runCatching { toCloseConnecting?.close() }
                runCatching { toCloseActive?.close() }
                runCatching { toCloseTun?.close() }
                runCatching { readerToInterrupt?.interrupt() }
            }
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "DevCopVpnService"
        private const val CHANNEL_ID = "devcop_vpn_channel"
        private const val NOTIFICATION_ID = 1001
        private const val DEFAULT_ENDPOINT = "162.159.198.2:443"
        private val DEFAULT_BACKUP_ENDPOINTS = listOf(
            "162.159.198.1:443",
            "162.159.197.2:443",
            "162.159.197.1:443"
        )
        private const val METRICS_INTERVAL_MS = 1_000L
        private const val PING_INTERVAL_MS = 20_000L
        private const val SCREEN_OFF_POLL_MS = 5_000L
        private const val HANDOFF_DEBOUNCE_MS = 350L
        private const val MAX_RECONNECT_ATTEMPTS = 3
        private const val RECONNECT_BASE_DELAY_MS = 1_500L
        private const val H2_CONNECT_MAX_ATTEMPTS = 3
        private const val H2_RETRY_BASE_DELAY_MS = 350L

        const val ACTION_CONNECT = "com.devcop.app.action.CONNECT"
        const val ACTION_DISCONNECT = "com.devcop.app.action.DISCONNECT"
        const val EXTRA_ENDPOINT = "extra_endpoint"
        const val EXTRA_PROTOCOL = "extra_protocol"

        fun startConnect(context: Context, endpoint: String?, protocol: String?) {
            val intent = Intent(context, VpnForegroundService::class.java).apply {
                action = ACTION_CONNECT
                if (!endpoint.isNullOrBlank()) putExtra(EXTRA_ENDPOINT, endpoint)
                if (!protocol.isNullOrBlank()) putExtra(EXTRA_PROTOCOL, protocol)
            }
            context.startForegroundService(intent)
        }

        fun stopDisconnect(context: Context): Boolean {
            val intent = Intent(context, VpnForegroundService::class.java).apply {
                action = ACTION_DISCONNECT
            }
            return runCatching {
                context.startService(intent)
                true
            }.getOrDefault(false)
        }
    }
}
