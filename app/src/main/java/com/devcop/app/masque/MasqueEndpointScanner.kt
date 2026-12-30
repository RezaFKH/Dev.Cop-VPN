/*
 * Real Cloudflare WARP MASQUE Endpoint Scanner aligned with Aether
 * (CluvexStudio, GNU AGPL-3.0, commit d58f9d568083129ce2c767c85054021eb3ee6a38).
 *
 * Verifies candidates end-to-end with TLS/QUIC handshake, SNI, SPKI pinning,
 * RFC 9484 CONNECT cf-connect-ip (:status == 200), UDP DNS data-plane replies,
 * and Ironclad HTTP/1.1 204 verification.
 */
package com.devcop.app.masque

import com.devcop.app.data.MasqueAccount
import com.devcop.app.data.ScannedEndpoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.KeyPair
import java.security.PrivateKey
import java.security.PublicKey
import java.security.cert.X509Certificate
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

object MasqueEndpointScanner {

    data class ScanProgress(
        val probed: Int,
        val total: Int,
        val found: Int,
        val bestPingMs: Int?
    )

    suspend fun hostHasIpv6(): Boolean = withContext(Dispatchers.IO) {
        var sock: DatagramSocket? = null
        try {
            sock = DatagramSocket(InetSocketAddress(InetAddress.getByName("::"), 0))
            sock.connect(InetAddress.getByName("2606:4700:d0::a29f:c001"), 443)
            true
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { sock?.close() }
        }
    }

    suspend fun huntBestGateway(
        protocolVersion: String = "HTTP/3 & HTTP/2",
        scanMode: ScanMode = ScanMode.BALANCED,
        ipScan: IpScan = IpScan.V4,
        sni: String = MasqueTlsConfig.DEFAULT_MASQUE_SNI,
        team: Boolean = false,
        dataCheck: Boolean = true,
        account: MasqueAccount? = null,
        avoidIps: Set<String> = emptySet(),
        preferredPeer: String? = null,
        onProgress: ((ScanProgress) -> Unit)? = null,
        onCandidateResult: ((String, ScannedEndpoint?) -> Unit)? = null
    ): ScannedEndpoint? = scan(
        protocolVersion = protocolVersion,
        scanMode = scanMode,
        ipScan = ipScan,
        sni = sni,
        team = team,
        dataCheck = dataCheck,
        account = account,
        avoidIps = avoidIps,
        preferredPeer = preferredPeer,
        onProgress = onProgress,
        onCandidateResult = onCandidateResult
    ).firstOrNull()

    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun scan(
        protocolVersion: String,
        scanMode: ScanMode = ScanMode.BALANCED,
        ipScan: IpScan = IpScan.V4,
        sni: String = MasqueTlsConfig.DEFAULT_MASQUE_SNI,
        team: Boolean = false,
        dataCheck: Boolean = true,
        account: MasqueAccount? = null,
        avoidIps: Set<String> = emptySet(),
        preferredPeer: String? = null,
        nat64Enabled: Boolean = false,
        nat64Prefix: String = Nat64Config.WELL_KNOWN_PREFIX,
        onProgress: ((ScanProgress) -> Unit)? = null,
        onCandidateResult: ((String, ScannedEndpoint?) -> Unit)? = null,
        onCandidateError: ((String, String, String) -> Unit)? = null
    ): List<ScannedEndpoint> = withContext(Dispatchers.IO) {
        val resolvedSni = MasqueTlsConfig.masqueSniOrDefault(sni)
        val strategy = scanMode.strategy()
        val ironclad = scanMode == ScanMode.IRONCLAD

        var effectiveIpScan = ipScan
        if (ipScan.wantV6 && !hostHasIpv6()) {
            if (ipScan.wantV4) {
                effectiveIpScan = IpScan.V4
            } else {
                throw IllegalStateException("Host has no IPv6 route; IPv6 scan requires native IPv6 connectivity")
            }
        }

        val candidates = AetherGatewayPool.prioritizePreferredPeer(
            candidates = AetherGatewayPool.leaveOut(
                AetherGatewayPool.buildCandidates(
                    strategy = strategy,
                    ports = AetherGatewayPool.MASQUE_PORTS,
                    ipScan = effectiveIpScan,
                    team = team
                ),
                avoidIps
            ),
            preferredPeer = preferredPeer,
            ipScan = effectiveIpScan,
            avoidIps = avoidIps
        )
        if (candidates.isEmpty()) return@withContext emptyList()

        val identity = resolveProbeIdentity(account)
        val localIpv4Bytes = MasqueDataPlaneProbe.parseIpv4Bytes(account?.ipv4)

        val candidateQueue = Channel<Pair<String, Int>>(capacity = Channel.UNLIMITED)
        for (c in candidates) candidateQueue.trySend(c)
        candidateQueue.close()

        val resultChannel = Channel<ScannedEndpoint?>(capacity = Channel.UNLIMITED)
        val workerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val probedCount = AtomicInteger(0)
        val useHttp3AtAll = protocolVersion != "HTTP/2 MASQUE"
        val sharedCallbackExec = if (useHttp3AtAll) Executors.newFixedThreadPool(4) else null
        val sharedDatagramExec = if (useHttp3AtAll) Executors.newFixedThreadPool(4) else null

        repeat(strategy.concurrency.coerceAtMost(candidates.size)) {
            workerScope.launch {
                for ((ip, port) in candidateQueue) {
                    if (!isActive) break
                    val verified = verifyCandidate(
                        ip = ip,
                        port = port,
                        protocolVersion = protocolVersion,
                        sni = resolvedSni,
                        clientCert = identity.certificate,
                        privateKey = identity.privateKey,
                        peerPublicKey = identity.peerPublicKey,
                        localIpv4Bytes = localIpv4Bytes,
                        dataCheck = dataCheck,
                        ironclad = ironclad,
                        timeoutMs = strategy.perProbeTimeoutMs,
                        sharedCallbackExec = sharedCallbackExec,
                        sharedDatagramExec = sharedDatagramExec,
                        nat64Enabled = nat64Enabled,
                        nat64Prefix = nat64Prefix,
                        onCandidateError = onCandidateError
                    )
                    onCandidateResult?.invoke(AetherEndpoint.formatHostPort(ip, port), verified)
                    resultChannel.trySend(verified)
                }
            }
        }

        val discovered = mutableListOf<ScannedEndpoint>()
        val startMs = System.currentTimeMillis()
        val overallDeadlineMs = startMs + strategy.overallDeadlineMs
        var quietUntilMs: Long? = null
        var receivedCount = 0

        try {
            while (receivedCount < candidates.size) {
                val now = System.currentTimeMillis()
                val effectiveDeadline = minOf(overallDeadlineMs, quietUntilMs ?: Long.MAX_VALUE)
                val remaining = (effectiveDeadline - now).coerceAtLeast(0L)
                if (remaining == 0L) break

                val item: Pair<Boolean, ScannedEndpoint?> = select {
                    resultChannel.onReceiveCatching { res ->
                        if (res.isSuccess) (true to res.getOrNull()) else (false to null)
                    }
                    onTimeout(remaining) {
                        false to null
                    }
                }

                if (!item.first) break
                receivedCount++
                val doneSoFar = probedCount.incrementAndGet()
                val ep = item.second
                if (ep != null) {
                    discovered.add(ep)
                    val bestNow = discovered.minOfOrNull { it.pingMs }
                    onProgress?.invoke(ScanProgress(doneSoFar, candidates.size, discovered.size, bestNow))

                    if (strategy.earlyExitFirst) {
                        break
                    }
                    if (strategy.targetSuccesses > 0 &&
                        discovered.size >= strategy.targetSuccesses &&
                        quietUntilMs == null
                    ) {
                        if (strategy.quietAfterFirstMs > 0L) {
                            quietUntilMs = System.currentTimeMillis() + strategy.quietAfterFirstMs
                        } else {
                            break
                        }
                    }
                } else if (doneSoFar % 8 == 0 || doneSoFar == candidates.size) {
                    onProgress?.invoke(
                        ScanProgress(
                            doneSoFar,
                            candidates.size,
                            discovered.size,
                            discovered.minOfOrNull { it.pingMs }
                        )
                    )
                }
            }
        } finally {
            workerScope.cancel()
            resultChannel.close()
            runCatching { sharedCallbackExec?.shutdownNow() }
            runCatching { sharedDatagramExec?.shutdownNow() }
        }

        if (discovered.isEmpty()) return@withContext emptyList()
        val sorted = discovered.sortedWith(compareBy<ScannedEndpoint> { it.pingMs }.thenBy { it.packetLoss })
        val bestPing = sorted.first().pingMs
        sorted.mapIndexed { index, ep ->
            ep.copy(isOptimal = index == 0 || (index < 3 && ep.packetLoss == 0.0 && ep.pingMs <= bestPing + 25))
        }
    }

    suspend fun probeSingleEndpoint(
        ip: String,
        port: Int,
        protocolVersion: String,
        sni: String = MasqueTlsConfig.DEFAULT_MASQUE_SNI,
        account: MasqueAccount? = null,
        timeoutMs: Long = 5_000L,
        nat64Enabled: Boolean = false,
        nat64Prefix: String = Nat64Config.WELL_KNOWN_PREFIX
    ): ScannedEndpoint? = withContext(Dispatchers.IO) {
        val resolvedSni = MasqueTlsConfig.masqueSniOrDefault(sni)
        val identity = resolveProbeIdentity(account)
        val localIpv4Bytes = MasqueDataPlaneProbe.parseIpv4Bytes(account?.ipv4)
        val useHttp3AtAll = protocolVersion != "HTTP/2 MASQUE"
        val callbackExec = if (useHttp3AtAll) Executors.newSingleThreadExecutor() else null
        val datagramExec = if (useHttp3AtAll) Executors.newSingleThreadExecutor() else null
        try {
            verifyCandidate(
                ip = ip,
                port = port,
                protocolVersion = protocolVersion,
                sni = resolvedSni,
                clientCert = identity.certificate,
                privateKey = identity.privateKey,
                peerPublicKey = identity.peerPublicKey,
                localIpv4Bytes = localIpv4Bytes,
                dataCheck = true,
                ironclad = false,
                timeoutMs = timeoutMs,
                sharedCallbackExec = callbackExec,
                sharedDatagramExec = datagramExec,
                nat64Enabled = nat64Enabled,
                nat64Prefix = nat64Prefix
            )
        } finally {
            runCatching { callbackExec?.shutdownNow() }
            runCatching { datagramExec?.shutdownNow() }
        }
    }

    private data class ProbeIdentity(
        val certificate: X509Certificate,
        val privateKey: PrivateKey,
        val peerPublicKey: PublicKey?
    )

    @Volatile
    private var cachedEphemeralKeyPair: KeyPair? = null

    private fun resolveProbeIdentity(account: MasqueAccount?): ProbeIdentity {
        if (account != null &&
            account.privateKeyPkcs8Base64.isNotBlank() &&
            account.publicKeySpkiBase64.isNotBlank()
        ) {
            val loaded = runCatching {
                val priv = DerCertGenerator.decodePrivateKey(account.privateKeyPkcs8Base64)
                val pub = DerCertGenerator.decodePublicKey(account.publicKeySpkiBase64)
                val (cert, _) = DerCertGenerator.resolveOrCreateClientCertificate(
                    KeyPair(pub, priv),
                    account.clientCertDerBase64
                )
                val peerPub = runCatching {
                    account.peerPublicKeyPem.takeIf { it.isNotBlank() }?.let(DerCertGenerator::parsePemPublicKey)
                }.getOrNull()
                ProbeIdentity(cert, priv, peerPub)
            }.getOrNull()
            if (loaded != null) return loaded
        }

        val kp = cachedEphemeralKeyPair ?: synchronized(this) {
            cachedEphemeralKeyPair ?: DerCertGenerator.generateEcP256KeyPair().also {
                cachedEphemeralKeyPair = it
            }
        }
        val (cert, _) = DerCertGenerator.resolveOrCreateClientCertificate(kp)
        return ProbeIdentity(cert, kp.private, null)
    }

    private suspend fun verifyCandidate(
        ip: String,
        port: Int,
        protocolVersion: String,
        sni: String,
        clientCert: X509Certificate,
        privateKey: PrivateKey,
        peerPublicKey: PublicKey?,
        localIpv4Bytes: ByteArray,
        dataCheck: Boolean,
        ironclad: Boolean,
        timeoutMs: Long,
        sharedCallbackExec: ExecutorService?,
        sharedDatagramExec: ExecutorService?,
        nat64Enabled: Boolean = false,
        nat64Prefix: String = Nat64Config.WELL_KNOWN_PREFIX,
        onCandidateError: ((String, String, String) -> Unit)? = null
    ): ScannedEndpoint? {
        return when (protocolVersion) {
            "HTTP/2 MASQUE" -> verifyOverProtocol(
                ip, port, useHttp3 = false, sni, clientCert, privateKey, peerPublicKey,
                localIpv4Bytes, dataCheck, ironclad, timeoutMs, sharedCallbackExec, sharedDatagramExec,
                nat64Enabled, nat64Prefix, onCandidateError
            )
            "HTTP/3 MASQUE" -> verifyOverProtocol(
                ip, port, useHttp3 = true, sni, clientCert, privateKey, peerPublicKey,
                localIpv4Bytes, dataCheck, ironclad, timeoutMs, sharedCallbackExec, sharedDatagramExec,
                nat64Enabled, nat64Prefix, onCandidateError
            )
            else -> verifyOverProtocol(
                ip, port, useHttp3 = true, sni, clientCert, privateKey, peerPublicKey,
                localIpv4Bytes, dataCheck, ironclad, timeoutMs, sharedCallbackExec, sharedDatagramExec,
                nat64Enabled, nat64Prefix, onCandidateError
            ) ?: verifyOverProtocol(
                ip, port, useHttp3 = false, sni, clientCert, privateKey, peerPublicKey,
                localIpv4Bytes, dataCheck, ironclad, timeoutMs, sharedCallbackExec, sharedDatagramExec,
                nat64Enabled, nat64Prefix, onCandidateError
            )
        }
    }

    private suspend fun verifyOverProtocol(
        ip: String,
        port: Int,
        useHttp3: Boolean,
        sni: String,
        clientCert: X509Certificate,
        privateKey: PrivateKey,
        peerPublicKey: PublicKey?,
        localIpv4Bytes: ByteArray,
        dataCheck: Boolean,
        ironclad: Boolean,
        timeoutMs: Long,
        sharedCallbackExec: ExecutorService?,
        sharedDatagramExec: ExecutorService?,
        nat64Enabled: Boolean = false,
        nat64Prefix: String = Nat64Config.WELL_KNOWN_PREFIX,
        onCandidateError: ((String, String, String) -> Unit)? = null
    ): ScannedEndpoint? {
        val connectIp = Nat64Config.synthesizeAddress(ip, nat64Enabled, nat64Prefix)
        val packetChannel = Channel<ByteArray>(capacity = 32)
        val tunnel: MasqueTunnel = if (useHttp3) {
            MasqueHttp3Tunnel(
                endpointIp = connectIp,
                endpointPort = port,
                clientCertificate = clientCert,
                clientPrivateKey = privateKey,
                peerPublicKey = peerPublicKey,
                sni = sni,
                connectTimeoutMs = timeoutMs,
                sharedCallbackExecutor = sharedCallbackExec,
                sharedDatagramExecutor = sharedDatagramExec,
                protectDatagramSocket = { true }
            )
        } else {
            MasqueHttp2Tunnel(
                endpointIp = connectIp,
                endpointPort = port,
                clientCertificate = clientCert,
                clientPrivateKey = privateKey,
                peerPublicKey = peerPublicKey,
                sni = sni,
                connectTimeoutMs = timeoutMs,
                protectSocket = { true }
            )
        }

        val startNs = System.nanoTime()
        return try {
            withTimeout(timeoutMs) {
                val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
                    if (cause != null) {
                        runCatching { tunnel.close() }
                    }
                }
                try {
                    tunnel.connect(
                        onPacketReceived = { pkt, off, len ->
                            packetChannel.trySend(pkt.copyOfRange(off, off + len))
                        },
                        onDisconnected = { packetChannel.close() }
                    )

                    if (ironclad) {
                        MasqueDataPlaneProbe.runIroncladHttp204Probe(
                            localIpv4 = localIpv4Bytes,
                            sendPacket = { pkt -> tunnel.sendPacket(pkt, pkt.size) },
                            incomingPackets = packetChannel,
                            timeoutMs = minOf(timeoutMs, MasqueDataPlaneProbe.IRONCLAD_TCPING_TIMEOUT_MS)
                        )
                    } else if (dataCheck) {
                        val probePacket = MasqueDataPlaneProbe.buildDnsProbePacket(localIpv4Bytes)
                        tunnel.sendPacket(probePacket, probePacket.size)
                        var successes = 0
                        var lastSendMs = System.currentTimeMillis()
                        while (successes < MasqueDataPlaneProbe.DATA_PROBE_REQUIRED_SUCCESSES) {
                            val waitSlice = (MasqueDataPlaneProbe.DATA_PROBE_RESEND_MS -
                                (System.currentTimeMillis() - lastSendMs)).coerceIn(50L, 250L)
                            val received = withTimeoutOrNull(waitSlice) { packetChannel.receive() }
                            if (received != null && HpackSupport.looksLikeIpPacket(received)) {
                                successes++
                                if (successes >= MasqueDataPlaneProbe.DATA_PROBE_REQUIRED_SUCCESSES) break
                                tunnel.sendPacket(probePacket, probePacket.size)
                                lastSendMs = System.currentTimeMillis()
                            } else if (System.currentTimeMillis() - lastSendMs >= MasqueDataPlaneProbe.DATA_PROBE_RESEND_MS) {
                                tunnel.sendPacket(probePacket, probePacket.size)
                                lastSendMs = System.currentTimeMillis()
                            }
                        }
                    }
                } finally {
                    cancelHandle?.dispose()
                }
            }

            val totalMs = ((System.nanoTime() - startNs) / 1_000_000L).toInt().coerceAtLeast(1)
            val measuredPing = tunnel.measurePingMs()?.takeIf { it > 0 } ?: totalMs
            val estimatedMbps = (((1200.0 / measuredPing.coerceAtLeast(15)) * if (useHttp3) 4.0 else 3.5) * 10).roundToInt() / 10.0

            ScannedEndpoint(
                ipAddress = AetherEndpoint.of(ip, port.toString())?.host ?: ip,
                port = port,
                pingMs = measuredPing,
                packetLoss = 0.0,
                speedMbps = estimatedMbps.coerceIn(5.0, 250.0),
                isOptimal = false,
                protocol = if (useHttp3) "HTTP/3" else "HTTP/2"
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            onCandidateError?.invoke(
                AetherEndpoint.formatHostPort(ip, port),
                if (useHttp3) "HTTP/3" else "HTTP/2",
                formatProbeError(t)
            )
            null
        } finally {
            runCatching { packetChannel.close() }
            runCatching { tunnel.close() }
        }
    }

    private fun formatProbeError(t: Throwable): String {
        val type = t.javaClass.simpleName.ifBlank { "Error" }
        val msg = t.message?.replace('\n', ' ')?.trim()?.take(100).orEmpty()
        return if (msg.isNotEmpty()) "$type: $msg" else type
    }
}
