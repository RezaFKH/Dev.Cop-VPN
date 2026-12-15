package com.devcop.app.masque

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

/**
 * Minimal pure-Kotlin RFC 9204 QPACK encoder/decoder for MASQUE HTTP/3 CONNECT-IP.
 * Avoids `tech.kwik.qpack` runtime dependencies on Java 9+/11+ APIs (`Stream.dropWhile`
 * and `InputStream.readNBytes`) that throw `NoSuchMethodError` on Android 9 (API 28) and older.
 */
object QpackSupport {

    fun encodeRequestHeaders(headers: List<Pair<String, String>>): ByteArray {
        val out = ByteArrayOutputStream(128)
        // RFC 9204 §4.5.1: Required Insert Count = 0, Sign=0 + Delta Base = 0
        out.write(0x00)
        out.write(0x00)

        for ((rawName, value) in headers) {
            val name = rawName.lowercase()
            val staticIdx = EXACT_STATIC_TABLE[name to value]
            if (staticIdx != null) {
                // Indexed Field Line (1 | T=1 | Index(6))
                writePrefixedInt(out, 0xC0, 6, staticIdx)
                continue
            }

            val nameStaticIdx = STATIC_NAME_INDEX[name]
            if (nameStaticIdx != null) {
                // Literal Field Line With Name Reference (01 | N=0 | T=1 | NameIndex(4))
                writePrefixedInt(out, 0x50, 4, nameStaticIdx)
                writeQpackString(out, value)
                continue
            }

            // Literal Field Line With Literal Name (001 | N=0 | H=0 | NameLen(3))
            val nameBytes = name.toByteArray(StandardCharsets.US_ASCII)
            writePrefixedInt(out, 0x20, 3, nameBytes.size)
            out.write(nameBytes)
            writeQpackString(out, value)
        }

        return out.toByteArray()
    }

    fun decodeStatusCode(block: ByteArray): Int {
        if (block.size < 2) return 0
        val (_, baseOffset) = readPrefixedInt(block, 0, 8) ?: return 0
        val (_, startIdx) = readPrefixedInt(block, baseOffset, 7) ?: return 0

        var i = startIdx
        while (i < block.size) {
            val b = block[i].toInt() and 0xFF
            when {
                // 1 | T | Index(6) — Indexed Field Line
                (b and 0x80) != 0 -> {
                    val isStatic = (b and 0x40) != 0
                    val (idx, next) = readPrefixedInt(block, i, 6) ?: return 0
                    i = next
                    if (isStatic) {
                        STATIC_STATUS_BY_INDEX[idx]?.let { return it }
                    }
                }
                // 01 | N | T | NameIndex(4) — Literal Field Line With Name Reference
                (b and 0xC0) == 0x40 -> {
                    val isStatic = (b and 0x10) != 0
                    val (nameIdx, afterName) = readPrefixedInt(block, i, 4) ?: return 0
                    val (valStr, next) = readQpackString(block, afterName) ?: return 0
                    i = next
                    if (isStatic && isStaticStatusNameIndex(nameIdx)) {
                        val parsed = valStr.toIntOrNull()
                        if (parsed != null && parsed > 0) return parsed
                    }
                }
                // 001 | N | H | NameLen(3) — Literal Field Line With Literal Name
                (b and 0xE0) == 0x20 -> {
                    val huffmanName = (b and 0x08) != 0
                    val (nameLen, nameStart) = readPrefixedInt(block, i, 3) ?: return 0
                    if (nameLen < 0 || nameStart + nameLen > block.size) return 0
                    val rawName = block.copyOfRange(nameStart, nameStart + nameLen)
                    val name = if (huffmanName) {
                        HpackHuffman.decode(rawName) ?: return 0
                    } else {
                        String(rawName, StandardCharsets.US_ASCII)
                    }
                    val (valStr, next) = readQpackString(block, nameStart + nameLen) ?: return 0
                    i = next
                    if (name == ":status") {
                        val parsed = valStr.toIntOrNull()
                        if (parsed != null && parsed > 0) return parsed
                    }
                }
                // 0001 | Index(4) — Indexed Field Line With Post-Base Index
                (b and 0xF0) == 0x10 -> {
                    val (_, next) = readPrefixedInt(block, i, 4) ?: return 0
                    i = next
                }
                // 0000 | N | NameIndex(3) — Literal Field Line With Post-Base Name Reference
                (b and 0xF0) == 0x00 -> {
                    val (_, afterName) = readPrefixedInt(block, i, 3) ?: return 0
                    val (_, next) = readQpackString(block, afterName) ?: return 0
                    i = next
                }
                else -> return 0
            }
        }
        return 0
    }

    private fun isStaticStatusNameIndex(index: Int): Boolean =
        index in 24..28 || index in 63..71

    private fun writeQpackString(out: ByteArrayOutputStream, value: String) {
        val bytes = value.toByteArray(StandardCharsets.ISO_8859_1)
        writePrefixedInt(out, 0x00, 7, bytes.size)
        out.write(bytes)
    }

    private fun writePrefixedInt(
        out: ByteArrayOutputStream,
        prefixByte: Int,
        prefixBits: Int,
        value: Int
    ) {
        val mask = (1 shl prefixBits) - 1
        if (value < mask) {
            out.write(prefixByte or value)
        } else {
            out.write(prefixByte or mask)
            var rem = value - mask
            while (rem >= 128) {
                out.write((rem and 0x7F) or 0x80)
                rem = rem ushr 7
            }
            out.write(rem)
        }
    }

    private fun readPrefixedInt(buf: ByteArray, start: Int, prefixBits: Int): Pair<Int, Int>? {
        if (start >= buf.size) return null
        val mask = (1 shl prefixBits) - 1
        var value = buf[start].toInt() and mask
        var idx = start + 1
        if (value == mask) {
            var shift = 0
            var terminated = false
            while (idx < buf.size) {
                if (shift > 28) return null
                val b = buf[idx++].toInt() and 0xFF
                val next = value.toLong() + ((b.toLong() and 0x7FL) shl shift)
                if (next > Int.MAX_VALUE) return null
                value = next.toInt()
                if ((b and 0x80) == 0) {
                    terminated = true
                    break
                }
                shift += 7
            }
            if (!terminated) return null
        }
        return value to idx
    }

    private fun readQpackString(buf: ByteArray, start: Int): Pair<String, Int>? {
        if (start >= buf.size) return null
        val huffman = (buf[start].toInt() and 0x80) != 0
        val (len, dataStart) = readPrefixedInt(buf, start, 7) ?: return null
        if (len < 0 || dataStart + len > buf.size) return null
        val raw = buf.copyOfRange(dataStart, dataStart + len)
        val str = if (huffman) {
            HpackHuffman.decode(raw) ?: return null
        } else {
            String(raw, StandardCharsets.ISO_8859_1)
        }
        return str to (dataStart + len)
    }

    // RFC 9204 Appendix A static table entries used by MASQUE requests/responses
    private val EXACT_STATIC_TABLE: Map<Pair<String, String>, Int> = mapOf(
        (":path" to "/") to 1,
        (":method" to "CONNECT") to 15,
        (":method" to "GET") to 17,
        (":method" to "POST") to 20,
        (":scheme" to "http") to 22,
        (":scheme" to "https") to 23
    )

    private val STATIC_NAME_INDEX: Map<String, Int> = mapOf(
        ":authority" to 0,
        ":path" to 1,
        ":method" to 15,
        ":scheme" to 22,
        ":status" to 25,
        "user-agent" to 95
    )

    private val STATIC_STATUS_BY_INDEX: Map<Int, Int> = mapOf(
        24 to 103,
        25 to 200,
        26 to 304,
        27 to 404,
        28 to 503,
        63 to 100,
        64 to 204,
        65 to 206,
        66 to 302,
        67 to 400,
        68 to 403,
        69 to 421,
        70 to 425,
        71 to 500
    )
}
