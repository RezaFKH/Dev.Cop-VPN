package com.devcop.app.masque

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.security.cert.CertificateException
import kotlin.random.Random

/**
 * Verifies scanner & MASQUE parity against Aether commit d58f9d568083129ce2c767c85054021eb3ee6a38
 * and the corresponding scanner and option behavior.
 */
class MasqueScannerParityTest {

    @Test
    fun `gateway pool and ports match Aether prober constants`() {
        assertEquals(listOf(443, 500, 1701, 4500, 4443, 8443, 8095), AetherGatewayPool.MASQUE_PORTS)
        assertEquals(297, AetherGatewayPool.MASQUE_GATEWAYS_V4.size)
        assertEquals(297, AetherGatewayPool.MASQUE_GATEWAYS_V4.toSet().size)
        assertTrue(
            AetherGatewayPool.MASQUE_GATEWAYS_V4.all {
                it.startsWith("162.159.198.") || it.startsWith("162.159.199.")
            }
        )
        assertEquals("162.159.198.183", AetherGatewayPool.MASQUE_GATEWAYS_V4.first())
        assertEquals("162.159.199.93", AetherGatewayPool.MASQUE_GATEWAYS_V4.last())
        assertEquals(listOf("2606:4700:103::1"), AetherGatewayPool.MASQUE_GATEWAYS_V6)
    }

    @Test
    fun `scan modes and ip defaults match Aether prober defaults`() {
        assertEquals(ScanMode.BALANCED, ScanMode.parse(null))
        assertEquals(ScanMode.BALANCED, ScanMode.parse("unknown"))
        assertEquals(ScanMode.TURBO, ScanMode.parse("turbo"))
        assertEquals(ScanMode.THOROUGH, ScanMode.parse("thorough"))
        assertEquals(ScanMode.VERIFIED, ScanMode.parse("verified"))
        assertEquals(ScanMode.VERIFIED, ScanMode.parse(ScanMode.STEALTH))
        assertEquals(ScanMode.IRONCLAD, ScanMode.parse("ironclad"))

        assertEquals(IpScan.V4, IpScan.parse(null))
        assertEquals(IpScan.V6, IpScan.parse("v6"))
        assertEquals(IpScan.BOTH, IpScan.parse("both"))
        assertEquals(IpScan.BOTH, IpScan.parse("dual-stack"))

        val turbo = ScanMode.TURBO.strategy()
        assertTrue(turbo.earlyExitFirst)
        assertEquals(20, turbo.concurrency)

        val balanced = ScanMode.BALANCED.strategy()
        assertFalse(balanced.earlyExitFirst)
        assertEquals(6, balanced.targetSuccesses)
        assertEquals(20_000L, balanced.quietAfterFirstMs)

        val ironclad = ScanMode.IRONCLAD.strategy()
        assertEquals(4, ironclad.concurrency)
        assertEquals(15_000L, ironclad.perProbeTimeoutMs)
        assertEquals(3, ironclad.targetSuccesses)
    }

    @Test
    fun `buildCandidates follows exact Aether port family and team ordering`() {
        val balanced = ScanMode.BALANCED.strategy()

        // Non-team IPv4 scans all 297 curated gateways on 443 first, then each alternate port in MASQUE_PORTS order
        val v4 = AetherGatewayPool.buildCandidates(balanced, AetherGatewayPool.MASQUE_PORTS, IpScan.V4, team = false)
        assertEquals(297 * 7, v4.size)
        assertEquals("162.159.198.183" to 443, v4[0])
        assertEquals("162.159.199.93" to 443, v4[296])
        assertEquals("162.159.198.183" to 500, v4[297])
        assertEquals("162.159.198.183" to 1701, v4[298])
        assertEquals("162.159.198.183" to 8095, v4[302])

        // Dual-stack puts all primary 443 v4 before primary 443 v6, then secondary ports
        val dual = AetherGatewayPool.buildCandidates(
            balanced,
            AetherGatewayPool.MASQUE_PORTS,
            IpScan.BOTH,
            team = false,
            rng = Random(42)
        )
        assertEquals("162.159.198.183" to 443, dual[0])
        assertEquals("2606:4700:103::1" to 443, dual[297])
        assertTrue(dual.any { (ip, port) -> ip.startsWith("2606:4700:103:") && port == 443 })
        val firstAltV4Idx = dual.indexOf("162.159.198.183" to 500)
        assertTrue(firstAltV4Idx > 297)

        // Team mode prioritizes ZT CIDR hosts (162.159.197.x) immediately after MASQUE_SEEDS
        val teamCandidates = AetherGatewayPool.buildCandidates(
            balanced,
            AetherGatewayPool.MASQUE_PORTS,
            IpScan.V4,
            team = true,
            rng = Random(7)
        )
        assertEquals("162.159.196.1" to 443, teamCandidates.first())
        val afterSeeds = teamCandidates[AetherGatewayPool.MASQUE_SEEDS.size]
        assertEquals(443, afterSeeds.second)
        assertTrue("Expected ZT 162.159.197.x host first in interleaved CIDRs, got $afterSeeds", afterSeeds.first.startsWith("162.159.197."))

        // leaveOut excludes canonical avoided IPs across all ports
        val filtered = AetherGatewayPool.leaveOut(v4, setOf("162.159.198.183"))
        assertEquals(296 * 7, filtered.size)
        assertFalse(filtered.any { it.first == "162.159.198.183" })
    }

    @Test
    fun `preferred peer is first when included in the selected IP family`() {
        val pool = listOf("162.159.198.1" to 443, "162.159.198.255" to 443)
        val preferred = AetherGatewayPool.prioritizePreferredPeer(
            candidates = pool,
            preferredPeer = "162.159.198.255:443",
            ipScan = IpScan.V4
        )
        assertEquals("162.159.198.255" to 443, preferred.first())
        assertEquals(1, preferred.count { it == ("162.159.198.255" to 443) })

        val ignoredForV6 = AetherGatewayPool.prioritizePreferredPeer(pool, "162.159.198.255:443", IpScan.V6)
        assertEquals(pool, ignoredForV6)
        val excluded = AetherGatewayPool.prioritizePreferredPeer(
            pool,
            "162.159.198.255:443",
            IpScan.V4,
            avoidIps = setOf("162.159.198.255")
        )
        assertEquals(pool, excluded)
    }

    @Test
    fun `masqueSniOf validates domains per Aether quic rules`() {
        assertEquals("www.cloudflare.com", MasqueTlsConfig.masqueSniOf(null).getOrThrow())
        assertEquals("www.cloudflare.com", MasqueTlsConfig.masqueSniOf("   ").getOrThrow())
        assertEquals("www.cloudflare.com", MasqueTlsConfig.masqueSniOf("").getOrThrow())
        assertEquals("chatgpt.com", MasqueTlsConfig.masqueSniOf("chatgpt.com").getOrThrow())
        assertEquals("chatgpt.com", MasqueTlsConfig.masqueSniOf(" ChatGPT.COM ").getOrThrow())
        assertEquals("example.cloudflare.com", MasqueTlsConfig.masqueSniOf(" Example.Cloudflare.com. ").getOrThrow())

        assertTrue(MasqueTlsConfig.masqueSniOf("162.159.198.2").isFailure)
        assertTrue(MasqueTlsConfig.masqueSniOf("162.159").isFailure)
        assertTrue(MasqueTlsConfig.masqueSniOf("[2606:4700:103::1]").isFailure)
        assertTrue(MasqueTlsConfig.masqueSniOf("invalid..domain.com").isFailure)
        assertTrue(MasqueTlsConfig.masqueSniOf("nodot").isFailure)
        assertTrue(MasqueTlsConfig.masqueSniOf("chatgpt.c").isFailure)
        assertTrue(MasqueTlsConfig.masqueSniOf("chatgpt.com:443").isFailure)
        assertTrue(MasqueTlsConfig.masqueSniOf("https://chatgpt.com").isFailure)
        assertTrue(MasqueTlsConfig.masqueSniOf("bad/domain.com").isFailure)
    }

    @Test
    fun `spki pins and trust manager enforce Aether MASQUE pins`() {
        assertEquals(3, MasqueTlsConfig.MASQUE_SPKI_PINS_SHA256.size)
        assertTrue(MasqueTlsConfig.MASQUE_SPKI_PINS_SHA256.all { it.size == 32 })

        // Unknown self-signed cert must be rejected when not matching peer key, Aether pin, or CA+SAN
        val untrustedCert = DerCertGenerator.generateSelfSignedX509(
            DerCertGenerator.generateEcP256KeyPair(),
            commonName = "untrusted.example"
        )
        val tm = DerCertGenerator.createPinningTrustManager(
            expectedPeerPublicKey = null,
            expectedSni = MasqueTlsConfig.DEFAULT_MASQUE_SNI
        )
        var rejected = false
        try {
            tm.checkServerTrusted(arrayOf(untrustedCert), "EC")
        } catch (_: CertificateException) {
            rejected = true
        }
        assertTrue("Trust manager must reject unpinned self-signed certificate", rejected)
    }

    @Test
    fun `hpack decoder decodes static, literal, and Huffman status codes without false 200`() {
        // Static index 8 -> :status 200 (0x88)
        assertEquals(200, HpackSupport.extractH2StatusCode(byteArrayOf(0x88.toByte())))
        // Static index 13 -> :status 404 (0x8D)
        assertEquals(404, HpackSupport.extractH2StatusCode(byteArrayOf(0x8D.toByte())))
        // Literal without indexing, name index 8 (:status), Huffman "403" (0x83, 0x0e, 0x06, 0x3f -> wait use ASCII first, and test Huffman "200")
        // ASCII ":status 403" with name index 8: 0x08, len=3, '4','0','3'
        assertEquals(403, HpackSupport.extractH2StatusCode(byteArrayOf(0x08, 0x03, '4'.code.toByte(), '0'.code.toByte(), '3'.code.toByte())))
        // Huffman "200": '2'=00010(5b), '0'=00000(5b), '0'=00000(5b) + 1 bit EOS pad '1' -> 00010_000 00_00000_1 -> 0x10, 0x01 (len=2, H=1 -> 0x82)
        assertEquals(200, HpackSupport.extractH2StatusCode(byteArrayOf(0x08, 0x82.toByte(), 0x10, 0x01)))
        // Missing :status header returns 0 rather than assuming 200
        assertEquals(0, HpackSupport.extractH2StatusCode(byteArrayOf(0x00, 0x04, 'x'.code.toByte(), '-'.code.toByte(), 'i'.code.toByte(), 'd'.code.toByte(), 0x01, '1'.code.toByte())))
    }

    @Test
    fun `stripDatagramContext accepts context zero varint prefix and bare IP packets`() {
        val bareIp = MasqueDataPlaneProbe.buildDnsProbePacket()
        assertArrayEquals(bareIp, HpackSupport.stripDatagramContext(bareIp))

        val contextZeroPrefixed = byteArrayOf(0x00) + bareIp
        assertArrayEquals(bareIp, HpackSupport.stripDatagramContext(contextZeroPrefixed))

        assertNull(HpackSupport.stripDatagramContext(byteArrayOf(0x00, 0x01, 0x02)))
    }

    @Test
    fun `chrome cipher selector preserves Chrome TLS 1_3 and 1_2 order`() {
        val reversed = (MasqueTlsConfig.CHROME_TLS12_CIPHERS + MasqueTlsConfig.CHROME_TLS13_CIPHERS).reversed().toTypedArray()
        val ordered = MasqueTlsConfig.selectChromeOrderedCiphers(reversed)
        assertEquals("TLS_AES_128_GCM_SHA256", ordered[0])
        assertEquals("TLS_AES_256_GCM_SHA384", ordered[1])
        assertEquals("TLS_CHACHA20_POLY1305_SHA256", ordered[2])
        assertEquals("TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256", ordered[3])
    }

    @Test
    fun `ironclad probe resolves DNS and validates HTTP 204 over synthetic TCP IPv4 packets`() {
        runBlocking {
            val localIp = byteArrayOf(172.toByte(), 16, 0, 2)
            val gstaticIp = byteArrayOf(142.toByte(), 250.toByte(), 184.toByte(), 196.toByte())
            val serverDnsIp = byteArrayOf(1, 1, 1, 1)
            val incoming = Channel<ByteArray>(capacity = 16)
            var serverSeq = 900_000L

            val sendPacket: (ByteArray) -> Unit = { pkt ->
                val proto = pkt[9].toInt() and 0xFF
                if (proto == 17) {
                    val sport = ((pkt[20].toInt() and 0xFF) shl 8) or (pkt[21].toInt() and 0xFF)
                    val txIdHi = pkt[28]
                    val txIdLo = pkt[29]
                    val qname = byteArrayOf(
                        3, 'w'.code.toByte(), 'w'.code.toByte(), 'w'.code.toByte(),
                        7, 'g'.code.toByte(), 's'.code.toByte(), 't'.code.toByte(), 'a'.code.toByte(), 't'.code.toByte(), 'i'.code.toByte(), 'c'.code.toByte(),
                        3, 'c'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(),
                        0
                    )
                    val dnsResp = ByteArrayOutputStream().apply {
                        write(txIdHi.toInt() and 0xFF); write(txIdLo.toInt() and 0xFF)
                        write(0x81); write(0x80)
                        write(0x00); write(0x01)
                        write(0x00); write(0x01)
                        write(0x00); write(0x00); write(0x00); write(0x00)
                        write(qname); write(0x00); write(0x01); write(0x00); write(0x01)
                        write(0xC0); write(0x0C)
                        write(0x00); write(0x01)
                        write(0x00); write(0x01)
                        write(0x00); write(0x00); write(0x00); write(0x3C)
                        write(0x00); write(0x04)
                        write(gstaticIp)
                    }.toByteArray()
                    incoming.trySend(
                        MasqueDataPlaneProbe.buildIpv4UdpPacket(
                            srcIp = serverDnsIp,
                            dstIp = localIp,
                            srcPort = 53,
                            dstPort = sport,
                            payload = dnsResp
                        )
                    )
                } else if (proto == 6) {
                    val sport = ((pkt[20].toInt() and 0xFF) shl 8) or (pkt[21].toInt() and 0xFF)
                    val clientSeq = ((pkt[24].toLong() and 0xFFL) shl 24) or
                        ((pkt[25].toLong() and 0xFFL) shl 16) or
                        ((pkt[26].toLong() and 0xFFL) shl 8) or
                        (pkt[27].toLong() and 0xFFL)
                    val flags = pkt[33].toInt() and 0x3F
                    val dataOffset = ((pkt[32].toInt() ushr 4) and 0x0F) * 4
                    val payloadLen = pkt.size - 20 - dataOffset

                    if ((flags and 0x02) != 0) {
                        incoming.trySend(
                            MasqueDataPlaneProbe.buildIpv4TcpPacket(
                                srcIp = gstaticIp,
                                dstIp = localIp,
                                srcPort = 80,
                                dstPort = sport,
                                seqNum = serverSeq,
                                ackNum = clientSeq + 1L,
                                flags = 0x12
                            )
                        )
                        serverSeq += 1L
                    } else if (payloadLen > 0) {
                        val req = String(pkt, 20 + dataOffset, payloadLen, StandardCharsets.US_ASCII)
                        assertTrue(req.startsWith("GET /generate_204 HTTP/1.1"))
                        val httpResp = "HTTP/1.1 204 No Content\r\nContent-Length: 0\r\n\r\n".toByteArray(StandardCharsets.US_ASCII)
                        incoming.trySend(
                            MasqueDataPlaneProbe.buildIpv4TcpPacket(
                                srcIp = gstaticIp,
                                dstIp = localIp,
                                srcPort = 80,
                                dstPort = sport,
                                seqNum = serverSeq,
                                ackNum = clientSeq + payloadLen,
                                flags = 0x18,
                                payload = httpResp
                            )
                        )
                    }
                }
            }

            MasqueDataPlaneProbe.runIroncladHttp204Probe(
                localIpv4 = localIp,
                sendPacket = sendPacket,
                incomingPackets = incoming,
                timeoutMs = 3_000L
            )
            assertNotNull(incoming)
            incoming.close()
        }
    }

    @Test
    fun `ironclad probe retries DNS when first query is dropped`() {
        runBlocking {
            val localIp = byteArrayOf(172.toByte(), 16, 0, 2)
            val gstaticIp = byteArrayOf(142.toByte(), 250.toByte(), 184.toByte(), 196.toByte())
            val serverDnsIp = byteArrayOf(1, 1, 1, 1)
            val incoming = Channel<ByteArray>(capacity = 16)
            var dnsAttempts = 0
            var serverSeq = 42_000L

            val sendPacket: (ByteArray) -> Unit = { pkt ->
                val proto = pkt[9].toInt() and 0xFF
                if (proto == 17) {
                    dnsAttempts++
                    if (dnsAttempts >= 2) {
                        val sport = ((pkt[20].toInt() and 0xFF) shl 8) or (pkt[21].toInt() and 0xFF)
                        val txIdHi = pkt[28]
                        val txIdLo = pkt[29]
                        val qname = byteArrayOf(
                            3, 'w'.code.toByte(), 'w'.code.toByte(), 'w'.code.toByte(),
                            7, 'g'.code.toByte(), 's'.code.toByte(), 't'.code.toByte(), 'a'.code.toByte(), 't'.code.toByte(), 'i'.code.toByte(), 'c'.code.toByte(),
                            3, 'c'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(),
                            0
                        )
                        val dnsResp = ByteArrayOutputStream().apply {
                            write(txIdHi.toInt() and 0xFF); write(txIdLo.toInt() and 0xFF)
                            write(0x81); write(0x80)
                            write(0x00); write(0x01)
                            write(0x00); write(0x01)
                            write(0x00); write(0x00); write(0x00); write(0x00)
                            write(qname); write(0x00); write(0x01); write(0x00); write(0x01)
                            write(0xC0); write(0x0C)
                            write(0x00); write(0x01)
                            write(0x00); write(0x01)
                            write(0x00); write(0x00); write(0x00); write(0x3C)
                            write(0x00); write(0x04)
                            write(gstaticIp)
                        }.toByteArray()
                        incoming.trySend(
                            MasqueDataPlaneProbe.buildIpv4UdpPacket(
                                srcIp = serverDnsIp,
                                dstIp = localIp,
                                srcPort = 53,
                                dstPort = sport,
                                payload = dnsResp
                            )
                        )
                    }
                } else if (proto == 6) {
                    val sport = ((pkt[20].toInt() and 0xFF) shl 8) or (pkt[21].toInt() and 0xFF)
                    val clientSeq = ((pkt[24].toLong() and 0xFFL) shl 24) or
                        ((pkt[25].toLong() and 0xFFL) shl 16) or
                        ((pkt[26].toLong() and 0xFFL) shl 8) or
                        (pkt[27].toLong() and 0xFFL)
                    val flags = pkt[33].toInt() and 0x3F
                    val dataOffset = ((pkt[32].toInt() ushr 4) and 0x0F) * 4
                    val payloadLen = pkt.size - 20 - dataOffset

                    if ((flags and 0x02) != 0) {
                        incoming.trySend(
                            MasqueDataPlaneProbe.buildIpv4TcpPacket(
                                srcIp = gstaticIp,
                                dstIp = localIp,
                                srcPort = 80,
                                dstPort = sport,
                                seqNum = serverSeq,
                                ackNum = clientSeq + 1L,
                                flags = 0x12
                            )
                        )
                        serverSeq += 1L
                    } else if (payloadLen > 0) {
                        val httpResp = "HTTP/1.1 204 No Content\r\nContent-Length: 0\r\n\r\n".toByteArray(StandardCharsets.US_ASCII)
                        incoming.trySend(
                            MasqueDataPlaneProbe.buildIpv4TcpPacket(
                                srcIp = gstaticIp,
                                dstIp = localIp,
                                srcPort = 80,
                                dstPort = sport,
                                seqNum = serverSeq,
                                ackNum = clientSeq + payloadLen,
                                flags = 0x18,
                                payload = httpResp
                            )
                        )
                    }
                }
            }

            MasqueDataPlaneProbe.runIroncladHttp204Probe(
                localIpv4 = localIp,
                sendPacket = sendPacket,
                incomingPackets = incoming,
                timeoutMs = 3_500L
            )
            assertTrue("Expected DNS retry attempt after initial drop", dnsAttempts >= 2)
            incoming.close()
        }
    }

    @Test
    fun `hpack decoder safely rejects truncated and overflowing integers`() {
        // Truncated indexed header integer (0xFF requires continuation bytes)
        assertEquals(0, HpackSupport.extractH2StatusCode(byteArrayOf(0xFF.toByte())))
        // Truncated multi-byte continuation
        assertEquals(0, HpackSupport.extractH2StatusCode(byteArrayOf(0xFF.toByte(), 0x80.toByte())))
        // Overflowing 32-bit HPACK integer (> Int.MAX_VALUE)
        assertEquals(
            0,
            HpackSupport.extractH2StatusCode(
                byteArrayOf(
                    0xFF.toByte(),
                    0xFF.toByte(),
                    0xFF.toByte(),
                    0xFF.toByte(),
                    0xFF.toByte(),
                    0x7F
                )
            )
        )
    }
}
