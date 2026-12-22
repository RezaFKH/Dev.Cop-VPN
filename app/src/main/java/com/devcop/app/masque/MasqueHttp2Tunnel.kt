package com.devcop.app.masque

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.charset.StandardCharsets
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread

/**
 * Pure Kotlin RFC 9484 CONNECT-IP client over HTTP/2 (ALPN "h2").
 * Matches Cloudflare MASQUE HTTP/2 transport headers and capsule framing.
 */
class MasqueHttp2Tunnel(
    private val endpointIp: String,
    private val endpointPort: Int,
    private val clientCertificate: X509Certificate,
    private val clientPrivateKey: PrivateKey,
    private val peerPublicKey: PublicKey?,
    private val sni: String = MasqueTlsConfig.DEFAULT_MASQUE_SNI,
    private val connectTimeoutMs: Long = 8_000L,
    private val useSessionTickets: Boolean = true,
    private val preferChaCha20: Boolean = false,
    private val protectSocket: (Socket) -> Boolean
) : MasqueTunnel {

    override val protocolName: String = "HTTP/2 MASQUE"

    private class TxSlot(
        var data: ByteArray = ByteArray(2048),
        var length: Int = 0
    )

    @Volatile
    private var rawSocket: Socket? = null

    @Volatile
    private var sslSocket: SSLSocket? = null

    @Volatile
    private var output: OutputStream? = null

    private val writeLock = Any()
    private val closed = AtomicBoolean(false)
    private val handshakeComplete = AtomicBoolean(false)
    private val txQueue = ArrayBlockingQueue<TxSlot>(TX_QUEUE_CAPACITY)
    private val freeSlots = ArrayBlockingQueue<TxSlot>(TX_QUEUE_CAPACITY)

    @Volatile
    private var pendingPingSentNanos: Long = 0L

    @Volatile
    private var pendingPingDeferred: CompletableDeferred<Int>? = null

    @Volatile
    private var readerThread: Thread? = null

    @Volatile
    private var writerThread: Thread? = null

    override suspend fun connect(
        onPacketReceived: (packet: ByteArray, offset: Int, length: Int) -> Unit,
        onDisconnected: (Throwable?) -> Unit
    ) {
        val serverSettingsReady = CompletableDeferred<Unit>()
        val connectReady = CompletableDeferred<Unit>()
        val resolvedSni = MasqueTlsConfig.masqueSniOrDefault(sni)

        try {
            withContext(Dispatchers.IO) {
                val baseSocket = Socket()
                protectSocket(baseSocket)
                baseSocket.tcpNoDelay = true
                baseSocket.keepAlive = true
                baseSocket.soTimeout = connectTimeoutMs.toInt().coerceAtLeast(3_000)
                baseSocket.connect(InetSocketAddress(endpointIp, endpointPort), connectTimeoutMs.toInt().coerceAtLeast(2_000))
                rawSocket = baseSocket

                val sslCtx = SSLContext.getInstance("TLS")
                sslCtx.init(
                    arrayOf(DerCertGenerator.createClientKeyManager(clientCertificate, clientPrivateKey)),
                    arrayOf(DerCertGenerator.createPinningTrustManager(peerPublicKey, resolvedSni)),
                    SecureRandom()
                )

                val tls = sslCtx.socketFactory.createSocket(
                    baseSocket,
                    resolvedSni,
                    endpointPort,
                    true
                ) as SSLSocket

                tls.soTimeout = connectTimeoutMs.toInt().coerceAtLeast(3_000)
                MasqueTlsConfig.applyChromeH2TlsProfile(
                    sslSocket = tls,
                    sni = resolvedSni,
                    alpn = arrayOf("h2", "http/1.1"),
                    useSessionTickets = useSessionTickets,
                    preferChaCha20 = preferChaCha20
                )
                tls.startHandshake()
                val negotiated = MasqueTlsConfig.getNegotiatedApplicationProtocol(tls)
                if (negotiated != null && negotiated.isNotEmpty() && negotiated != "h2") {
                    tls.close()
                    throw IOException("Expected ALPN h2, negotiated '$negotiated'")
                }

                // Clear read timeout before readerThread enters blocking readFully() so idle tunnels never time out;
                // CONNECT response timeout is enforced below via withTimeout(connectTimeoutMs) -> close().
                tls.soTimeout = 0
                sslSocket = tls
                val out = BufferedOutputStream(tls.outputStream, IO_BUFFER_SIZE)
                output = out
                val input = DataInputStream(BufferedInputStream(tls.inputStream, IO_BUFFER_SIZE))

                // Send HTTP/2 client connection preface + Aether flow control settings first,
                // then wait briefly for the server's initial SETTINGS frame before opening stream 1.
                synchronized(writeLock) {
                    out.write(H2_PREFACE)
                    val settingsPayload = byteArrayOf(
                        0x00, 0x02, 0x00, 0x00, 0x00, 0x00, // SETTINGS_ENABLE_PUSH = 0
                        0x00, 0x04, 0x00, 0x80.toByte(), 0x00, 0x00, // SETTINGS_INITIAL_WINDOW_SIZE = 8MB
                        0x00, 0x05, 0x00, 0x01, 0x00, 0x00  // SETTINGS_MAX_FRAME_SIZE = 65536
                    )
                    writeFrameLocked(out, FRAME_SETTINGS, 0, 0, settingsPayload)
                    // Connection-level WINDOW_UPDATE -> 16MB total window
                    writeWindowUpdateLocked(out, 0, (16 * 1024 * 1024) - 65_535)
                    out.flush()
                }

                writerThread = thread(start = true, isDaemon = true, name = "masque-h2-writer") {
                    writeLoop(out, onDisconnected)
                }
                readerThread = thread(start = true, isDaemon = true, name = "masque-h2-reader") {
                    readLoop(input, out, serverSettingsReady, connectReady, onPacketReceived, onDisconnected)
                }
            }

            // Wait for the server's initial SETTINGS frame (and ACK) before sending CONNECT HEADERS
            // to avoid racing stricter HTTP/2 edge backends that reject early pipelined streams.
            val settingsWaitMs = minOf(connectTimeoutMs.coerceAtLeast(3_000L), SERVER_SETTINGS_WAIT_MS)
            withTimeoutOrNull(settingsWaitMs) {
                serverSettingsReady.await()
            }

            if (!connectReady.isCompleted) {
                withContext(Dispatchers.IO) {
                    val out = output ?: throw IOException("MASQUE HTTP/2 output stream closed")
                    synchronized(writeLock) {
                        if (closed.get()) throw IOException("MASQUE HTTP/2 connection closed")
                        // Stream 1: CONNECT cloudflareaccess.com:443 with cf-connect-ip headers
                        val headerBlock = encodeConnectHeaders()
                        writeFrameLocked(out, FRAME_HEADERS, FLAG_END_HEADERS, 1, headerBlock)
                        out.flush()
                    }
                }
            }

            withTimeout(connectTimeoutMs.coerceAtLeast(3_000L)) {
                connectReady.await()
            }
            handshakeComplete.set(true)
        } catch (t: Throwable) {
            close()
            throw t
        }
    }

    private fun readLoop(
        input: DataInputStream,
        out: OutputStream,
        serverSettingsReady: CompletableDeferred<Unit>,
        connectReady: CompletableDeferred<Unit>,
        onPacketReceived: (ByteArray, Int, Int) -> Unit,
        onDisconnected: (Throwable?) -> Unit
    ) {
        val headerBuf = ByteArray(9)
        var framePayloadScratch = ByteArray(65536)
        var capsuleBuf = ByteArray(65536)
        var capsuleLen = 0
        var unackedConnBytes = 0
        var unackedStreamBytes = 0
        var exitError: Throwable? = null

        try {
            while (!closed.get()) {
                input.readFully(headerBuf)
                val payloadLen = ((headerBuf[0].toInt() and 0xFF) shl 16) or
                    ((headerBuf[1].toInt() and 0xFF) shl 8) or
                    (headerBuf[2].toInt() and 0xFF)
                val frameType = headerBuf[3].toInt() and 0xFF
                val flags = headerBuf[4].toInt() and 0xFF
                val streamId = ((headerBuf[5].toInt() and 0x7F) shl 24) or
                    ((headerBuf[6].toInt() and 0xFF) shl 16) or
                    ((headerBuf[7].toInt() and 0xFF) shl 8) or
                    (headerBuf[8].toInt() and 0xFF)

                if (payloadLen > MAX_H2_FRAME_BYTES) {
                    throw IOException("MASQUE HTTP/2 frame too large: $payloadLen")
                }

                if (frameType == FRAME_DATA && streamId == 1) {
                    if (payloadLen > 0) {
                        val targetBuf = if (payloadLen <= framePayloadScratch.size) {
                            framePayloadScratch
                        } else {
                            ByteArray(payloadLen).also { framePayloadScratch = it }
                        }
                        input.readFully(targetBuf, 0, payloadLen)

                        var dataStart = 0
                        var dataLen = payloadLen
                        if ((flags and FLAG_PADDED) != 0) {
                            val padLen = targetBuf[0].toInt() and 0xFF
                            if (1 + padLen > payloadLen) {
                                throw IOException("Invalid padded HTTP/2 DATA frame")
                            }
                            dataStart = 1
                            dataLen = payloadLen - 1 - padLen
                        }

                        if (dataLen > 0) {
                            if (capsuleLen + dataLen > capsuleBuf.size) {
                                val newCap = maxOf(capsuleBuf.size * 2, capsuleLen + dataLen)
                                capsuleBuf = capsuleBuf.copyOf(newCap)
                            }
                            System.arraycopy(targetBuf, dataStart, capsuleBuf, capsuleLen, dataLen)
                            capsuleLen += dataLen

                            var offset = 0
                            while (offset < capsuleLen) {
                                val cType = QuicVarint.parse(capsuleBuf, offset, capsuleLen) ?: break
                                val cLen = QuicVarint.parse(capsuleBuf, offset + cType.bytesRead, capsuleLen) ?: break
                                val hdrSize = cType.bytesRead + cLen.bytesRead
                                if (cLen.value < 0L || cLen.value > MAX_CAPSULE_PAYLOAD_BYTES) {
                                    throw IOException("MASQUE HTTP/2 capsule length out of bounds: ${cLen.value}")
                                }
                                val totalCapsuleSize = hdrSize + cLen.value.toInt()
                                if (offset + totalCapsuleSize > capsuleLen) break

                                if (cType.value == 0L && cLen.value > 0L) {
                                    val pktLen = cLen.value.toInt()
                                    HpackSupport.dispatchDatagramContextSlice(
                                        capsuleBuf,
                                        offset + hdrSize,
                                        pktLen,
                                        onPacketReceived
                                    )
                                }
                                offset += totalCapsuleSize
                            }

                            if (offset > 0) {
                                val remaining = capsuleLen - offset
                                if (remaining > 0) {
                                    System.arraycopy(capsuleBuf, offset, capsuleBuf, 0, remaining)
                                }
                                capsuleLen = remaining
                            }
                        }

                        unackedConnBytes += payloadLen
                        unackedStreamBytes += payloadLen
                        if (unackedConnBytes >= 512 * 1024 || unackedStreamBytes >= 512 * 1024) {
                            synchronized(writeLock) {
                                if (!closed.get()) {
                                    if (unackedConnBytes >= 512 * 1024) {
                                        writeWindowUpdateLocked(out, 0, unackedConnBytes)
                                        unackedConnBytes = 0
                                    }
                                    if (unackedStreamBytes >= 512 * 1024) {
                                        writeWindowUpdateLocked(out, 1, unackedStreamBytes)
                                        unackedStreamBytes = 0
                                    }
                                    out.flush()
                                }
                            }
                        }
                    }
                    if ((flags and FLAG_END_STREAM) != 0) {
                        throw EOFException("Server closed MASQUE HTTP/2 stream")
                    }
                    continue
                }

                val payload = if (payloadLen > 0) {
                    ByteArray(payloadLen).also { input.readFully(it) }
                } else {
                    ByteArray(0)
                }

                when (frameType) {
                    FRAME_SETTINGS -> {
                        if ((flags and FLAG_ACK) == 0) {
                            synchronized(writeLock) {
                                if (!closed.get()) {
                                    writeFrameLocked(out, FRAME_SETTINGS, FLAG_ACK, 0, ByteArray(0))
                                    out.flush()
                                }
                            }
                            serverSettingsReady.complete(Unit)
                        }
                    }

                    FRAME_PING -> {
                        if ((flags and FLAG_ACK) == 0) {
                            if (payload.size == 8) {
                                synchronized(writeLock) {
                                    if (!closed.get()) {
                                        writeFrameLocked(out, FRAME_PING, FLAG_ACK, 0, payload)
                                        out.flush()
                                    }
                                }
                            }
                        } else {
                            val sent = pendingPingSentNanos
                            if (sent > 0L) {
                                val rttMs = ((System.nanoTime() - sent) / 1_000_000L).toInt().coerceAtLeast(1)
                                pendingPingDeferred?.complete(rttMs)
                            }
                        }
                    }

                    FRAME_HEADERS -> {
                        if (streamId == 1) {
                            var hdrStart = 0
                            var hdrEnd = payload.size
                            if ((flags and FLAG_PADDED) != 0) {
                                if (hdrEnd < 1) throw IOException("Invalid padded HTTP/2 HEADERS frame")
                                val padLen = payload[0].toInt() and 0xFF
                                hdrStart = 1
                                hdrEnd -= padLen
                            }
                            if ((flags and FLAG_PRIORITY) != 0) {
                                hdrStart += 5
                            }
                            if (hdrStart > hdrEnd) {
                                throw IOException("Malformed HTTP/2 HEADERS frame offsets")
                            }
                            val headerBlock = if (hdrStart == 0 && hdrEnd == payload.size) {
                                payload
                            } else {
                                payload.copyOfRange(hdrStart, hdrEnd)
                            }
                            val status = HpackSupport.extractH2StatusCode(headerBlock)
                            if (status in 200..299) {
                                if ((flags and FLAG_END_STREAM) != 0) {
                                    val err = EOFException("Server closed MASQUE HTTP/2 stream immediately")
                                    connectReady.completeExceptionally(err)
                                    throw err
                                }
                                connectReady.complete(Unit)
                            } else {
                                val err = IOException("MASQUE HTTP/2 CONNECT rejected with status $status")
                                connectReady.completeExceptionally(err)
                                throw err
                            }
                        }
                    }

                    FRAME_DATA -> {
                        // Non-stream-1 DATA frames are ignored
                    }

                    // Non-stream-1 DATA handling completed above

                    FRAME_RST_STREAM -> {
                        if (streamId == 1) {
                            throw IOException("MASQUE HTTP/2 stream reset by peer")
                        }
                    }

                    FRAME_GOAWAY -> {
                        throw IOException("MASQUE HTTP/2 GOAWAY received")
                    }
                }
            }
        } catch (t: Throwable) {
            exitError = t
            if (!serverSettingsReady.isCompleted) {
                serverSettingsReady.complete(Unit)
            }
            if (!connectReady.isCompleted) {
                connectReady.completeExceptionally(t)
            }
        } finally {
            if (!closed.getAndSet(true)) {
                closeSockets()
                if (handshakeComplete.get()) {
                    onDisconnected(exitError)
                }
            }
        }
    }

    private fun writeLoop(out: OutputStream, onDisconnected: (Throwable?) -> Unit) {
        var exitError: Throwable? = null
        try {
            while (!closed.get()) {
                val first = try {
                    txQueue.take()
                } catch (_: InterruptedException) {
                    break
                }
                if (closed.get()) break
                var batchCount = 0
                var batchBytes = 0
                synchronized(writeLock) {
                    var current: TxSlot? = first
                    while (current != null && !closed.get()) {
                        out.write(current.data, 0, current.length)
                        batchBytes += current.length
                        batchCount++
                        current.length = 0
                        freeSlots.offer(current)
                        current = if (batchCount < MAX_FLUSH_BATCH_PACKETS && batchBytes < MAX_FLUSH_BATCH_BYTES) {
                            txQueue.poll()
                        } else {
                            null
                        }
                    }
                    if (!closed.get()) {
                        out.flush()
                    }
                }
            }
        } catch (t: Throwable) {
            exitError = t
        } finally {
            txQueue.clear()
            if (exitError != null && !closed.getAndSet(true)) {
                closeSockets()
                if (handshakeComplete.get()) {
                    onDisconnected(exitError)
                }
            }
        }
    }

    override fun sendPacket(packet: ByteArray, length: Int) {
        if (closed.get() || length <= 0 || length > packet.size || output == null) return

        val lenVarintSize = QuicVarint.bytesNeeded(length.toLong())
        val frameHdrLen = 10 + lenVarintSize
        val totalNeeded = frameHdrLen + length

        val slot = freeSlots.poll() ?: TxSlot(ByteArray(maxOf(2048, totalNeeded)))
        if (slot.data.size < totalNeeded) {
            slot.data = ByteArray(totalNeeded)
        }
        val buf = slot.data
        System.arraycopy(packet, 0, buf, frameHdrLen, length)
        if (!IpPacketValidator.prepareOutgoingPacket(buf, frameHdrLen, length)) {
            freeSlots.offer(slot)
            return
        }

        val framePayloadLen = 1 + lenVarintSize + length
        buf[0] = ((framePayloadLen ushr 16) and 0xFF).toByte()
        buf[1] = ((framePayloadLen ushr 8) and 0xFF).toByte()
        buf[2] = (framePayloadLen and 0xFF).toByte()
        buf[3] = FRAME_DATA.toByte()
        buf[4] = 0
        buf[5] = 0
        buf[6] = 0
        buf[7] = 0
        buf[8] = 1
        buf[9] = 0 // Capsule type 0x00 (DATAGRAM)
        QuicVarint.encodeInto(length.toLong(), buf, 10)
        slot.length = totalNeeded

        if (!txQueue.offer(slot)) {
            freeSlots.offer(slot)
        }
    }

    override suspend fun measurePingMs(): Int? {
        if (closed.get()) return null
        val out = output ?: return null
        val deferred = CompletableDeferred<Int>()
        pendingPingDeferred = deferred
        pendingPingSentNanos = System.nanoTime()
        val pingData = ByteArray(8) { (it + 1).toByte() }
        return try {
            synchronized(writeLock) {
                if (closed.get()) return null
                writeFrameLocked(out, FRAME_PING, 0, 0, pingData)
                out.flush()
            }
            withTimeout(3_000L) {
                deferred.await()
            }
        } catch (_: Throwable) {
            null
        } finally {
            if (pendingPingDeferred === deferred) {
                pendingPingDeferred = null
            }
        }
    }

    override fun close() {
        if (closed.getAndSet(true)) return
        closeSockets()
    }

    private fun closeSockets() {
        runCatching { writerThread?.interrupt() }
        txQueue.clear()
        runCatching { sslSocket?.close() }
        runCatching { rawSocket?.close() }
    }

    private fun writeFrameLocked(
        out: OutputStream,
        type: Int,
        flags: Int,
        streamId: Int,
        payload: ByteArray
    ) {
        val len = payload.size
        val hdr = byteArrayOf(
            ((len ushr 16) and 0xFF).toByte(),
            ((len ushr 8) and 0xFF).toByte(),
            (len and 0xFF).toByte(),
            (type and 0xFF).toByte(),
            (flags and 0xFF).toByte(),
            ((streamId ushr 24) and 0x7F).toByte(),
            ((streamId ushr 16) and 0xFF).toByte(),
            ((streamId ushr 8) and 0xFF).toByte(),
            (streamId and 0xFF).toByte()
        )
        out.write(hdr)
        if (len > 0) {
            out.write(payload)
        }
    }

    private fun writeWindowUpdateLocked(out: OutputStream, streamId: Int, increment: Int) {
        val inc = increment and 0x7FFFFFFF
        val payload = byteArrayOf(
            ((inc ushr 24) and 0xFF).toByte(),
            ((inc ushr 16) and 0xFF).toByte(),
            ((inc ushr 8) and 0xFF).toByte(),
            (inc and 0xFF).toByte()
        )
        writeFrameLocked(out, FRAME_WINDOW_UPDATE, 0, streamId, payload)
    }

    private fun encodeConnectHeaders(): ByteArray {
        val out = ByteArrayOutputStream()
        writeLiteralHeader(out, ":method", "CONNECT")
        writeLiteralHeader(out, ":authority", "cloudflareaccess.com:443")
        writeLiteralHeader(out, "cf-connect-proto", "cf-connect-ip")
        writeLiteralHeader(out, "pq-enabled", "false")
        writeLiteralHeader(out, "user-agent", "")
        return out.toByteArray()
    }

    private fun writeLiteralHeader(out: ByteArrayOutputStream, name: String, value: String) {
        // HPACK Literal Header Field without Indexing - New Name (0x00)
        out.write(0x00)
        writeHpackString(out, name.toByteArray(StandardCharsets.US_ASCII))
        writeHpackString(out, value.toByteArray(StandardCharsets.US_ASCII))
    }

    private fun writeHpackString(out: ByteArrayOutputStream, bytes: ByteArray) {
        // Plain (non-Huffman) integer encoding with 7-bit prefix
        val len = bytes.size
        if (len < 127) {
            out.write(len)
        } else {
            out.write(127)
            var rem = len - 127
            while (rem >= 128) {
                out.write((rem and 0x7F) or 0x80)
                rem = rem ushr 7
            }
            out.write(rem)
        }
        out.write(bytes)
    }

    companion object {
        const val MASQUE_SNI = MasqueTlsConfig.DEFAULT_MASQUE_SNI
        private val H2_PREFACE = "PRI * HTTP/2.0\r\n\r\nSM\r\n\r\n".toByteArray(StandardCharsets.US_ASCII)

        private const val IO_BUFFER_SIZE = 32 * 1024
        private const val SERVER_SETTINGS_WAIT_MS = 2_500L
        private const val MAX_H2_FRAME_BYTES = 1024 * 1024
        private const val MAX_CAPSULE_PAYLOAD_BYTES = 256 * 1024L
        private const val TX_QUEUE_CAPACITY = 256
        private const val MAX_FLUSH_BATCH_PACKETS = 16
        private const val MAX_FLUSH_BATCH_BYTES = 24 * 1024
        private const val FRAME_DATA = 0x0
        private const val FRAME_HEADERS = 0x1
        private const val FRAME_RST_STREAM = 0x3
        private const val FRAME_SETTINGS = 0x4
        private const val FRAME_PING = 0x6
        private const val FRAME_GOAWAY = 0x7
        private const val FRAME_WINDOW_UPDATE = 0x8

        private const val FLAG_ACK = 0x1
        private const val FLAG_END_STREAM = 0x1
        private const val FLAG_END_HEADERS = 0x4
        private const val FLAG_PADDED = 0x8
        private const val FLAG_PRIORITY = 0x20

        private val CONNECT_STATUS_REGEX = Regex("""CONNECT rejected with status (\d{3})""")
        private val TRANSIENT_CONNECT_STATUSES = setOf(400, 408, 425, 429, 500, 502, 503, 504)

        fun extractConnectRejectionStatus(error: Throwable?): Int? {
            var cur = error
            var depth = 0
            while (cur != null && depth < 6) {
                val msg = cur.message.orEmpty()
                val match = CONNECT_STATUS_REGEX.find(msg)
                val code = match?.groupValues?.getOrNull(1)?.toIntOrNull()
                if (code != null) return code
                cur = cur.cause
                depth++
            }
            return null
        }

        fun isTransientConnectError(error: Throwable?): Boolean {
            if (error == null) return false
            if (isTlsRecordMacError(error)) return true
            val status = extractConnectRejectionStatus(error)
            if (status != null) return status in TRANSIENT_CONNECT_STATUSES

            var cur: Throwable? = error
            var depth = 0
            while (cur != null && depth < 6) {
                if (cur is EOFException ||
                    cur is TimeoutCancellationException ||
                    cur is SocketTimeoutException
                ) {
                    return true
                }
                val msg = cur.message.orEmpty()
                if (msg.contains("GOAWAY", ignoreCase = true) ||
                    msg.contains("stream reset by peer", ignoreCase = true) ||
                    msg.contains("Server closed MASQUE HTTP/2 stream", ignoreCase = true) ||
                    msg.contains("Connection reset", ignoreCase = true) ||
                    msg.contains("Broken pipe", ignoreCase = true) ||
                    msg.contains("Unexpected EOF", ignoreCase = true)
                ) {
                    return true
                }
                cur = cur.cause
                depth++
            }
            return false
        }

        fun isTlsRecordMacError(error: Throwable?): Boolean {
            var cur = error
            var depth = 0
            while (cur != null && depth < 6) {
                val msg = cur.message.orEmpty()
                if (msg.contains("BAD_RECORD_MAC", ignoreCase = true) ||
                    msg.contains("100003fc", ignoreCase = true) ||
                    msg.contains("DECRYPTION_FAILED_OR_BAD_RECORD_MAC", ignoreCase = true)
                ) {
                    return true
                }
                cur = cur.cause
                depth++
            }
            return false
        }

        fun formatUserFacingError(error: Throwable?): String {
            val raw = error?.message?.trim().orEmpty()
            if (isTlsRecordMacError(error)) {
                return "TLS record integrity error (BAD_RECORD_MAC). Reconnect, switch tunnel protocol (HTTP/3 vs HTTP/2), or try another endpoint/network."
            }
            val rejectedStatus = extractConnectRejectionStatus(error)
            if (rejectedStatus == 400) {
                val proto = when {
                    raw.contains("HTTP/3", ignoreCase = true) -> "HTTP/3"
                    raw.contains("HTTP/2", ignoreCase = true) -> "HTTP/2"
                    else -> "MASQUE"
                }
                return "$proto CONNECT rejected (status 400). Try again, switch protocol, or pick another endpoint."
            }
            if (rejectedStatus != null && rejectedStatus in 500..599) {
                return "MASQUE gateway returned a temporary error (status $rejectedStatus). Try again or pick another endpoint."
            }
            if (raw.contains("external/boringssl", ignoreCase = true) ||
                raw.contains("OPENSSL_internal", ignoreCase = true) ||
                raw.contains("Failure in SSL library", ignoreCase = true)
            ) {
                val alertMatch = Regex("""SSL(?:V3)?_ALERT_[A-Z0-9_]+|OPENSSL_internal:([A-Z0-9_]+)""").find(raw)
                val code = alertMatch?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
                    ?: alertMatch?.value
                return if (code != null) {
                    "Secure TLS connection failed ($code). Try reconnecting or switching protocol/endpoint."
                } else {
                    "Secure TLS connection was interrupted. Try reconnecting or switching protocol/endpoint."
                }
            }
            return raw.ifBlank { "MASQUE connection failed" }
        }
    }
}
