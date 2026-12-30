package com.devcop.app.masque

import java.util.Locale

/**
 * RFC 6052 NAT64 /96 prefix validation and IPv4-to-IPv6 address synthesis for MASQUE connections.
 * Allows IPv6-only networks (or NAT64 gateways) to reach IPv4 MASQUE endpoints directly.
 */
object Nat64Config {

    const val WELL_KNOWN_PREFIX = "64:ff9b::/96"

    val PRESET_PREFIXES: List<String> = listOf(
        WELL_KNOWN_PREFIX,
        "2001:67c:2b0::/96",
        "2001:67c:2960:6464::/96"
    )

    const val PREVIEW_IPV4 = "162.159.198.2"

    /**
     * Normalizes a NAT64 /96 IPv6 prefix string into canonical compressed form ending with `/96`.
     * Accepts optional surrounding brackets and an optional `/96` suffix.
     * Returns null if invalid, not `/96`, or if any of the lower 32 host bits are non-zero.
     */
    fun normalizePrefix(raw: String?): String? {
        val groups = parsePrefixGroups(raw) ?: return null
        return "${formatIpv6(groups)}/96"
    }

    fun isValidPrefix(raw: String?): Boolean = parsePrefixGroups(raw) != null

    /**
     * Returns the synthesized IPv6 address when [nat64Enabled] is true, [host] is an IPv4 literal,
     * and [nat64Prefix] is a valid /96 prefix; otherwise returns [host] unchanged.
     */
    fun synthesizeAddress(
        host: String,
        nat64Enabled: Boolean,
        nat64Prefix: String
    ): String {
        if (!nat64Enabled) return host
        val trimmedHost = host.trim().removeSurrounding("[", "]")
        if (':' in trimmedHost) return host // Already IPv6
        val octets = parseIpv4Octets(trimmedHost) ?: return host
        val prefixGroups = parsePrefixGroups(nat64Prefix) ?: return host

        val synthesized = IntArray(8)
        for (i in 0 until 6) {
            synthesized[i] = prefixGroups[i]
        }
        synthesized[6] = (octets[0] shl 8) or octets[1]
        synthesized[7] = (octets[2] shl 8) or octets[3]
        return formatIpv6(synthesized.toList())
    }

    fun previewSynthesis(nat64Prefix: String): String? {
        val normalized = normalizePrefix(nat64Prefix) ?: return null
        return synthesizeAddress(PREVIEW_IPV4, nat64Enabled = true, nat64Prefix = normalized)
    }

    private fun parsePrefixGroups(raw: String?): List<Int>? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null

        val slashIdx = trimmed.indexOf('/')
        val addrPart: String
        if (slashIdx >= 0) {
            if (trimmed.indexOf('/', slashIdx + 1) >= 0) return null
            val prefixLenStr = trimmed.substring(slashIdx + 1).trim()
            if (prefixLenStr != "96") return null
            addrPart = trimmed.substring(0, slashIdx).trim()
        } else {
            addrPart = trimmed
        }

        val unbracketed = addrPart.removeSurrounding("[", "]")
        if (':' !in unbracketed) return null
        val groups = parseIpv6Groups(unbracketed) ?: return null
        // Lower 32 bits must be zero for a valid /96 NAT64 prefix.
        if (groups[6] != 0 || groups[7] != 0) return null
        return groups
    }

    private fun parseIpv4Octets(address: String): IntArray? {
        val parts = address.split('.')
        if (parts.size != 4) return null
        val out = IntArray(4)
        for (i in 0 until 4) {
            val part = parts[i]
            if (part.length !in 1..3 || (part.length > 1 && part[0] == '0')) return null
            val value = part.toIntOrNull() ?: return null
            if (value !in 0..255) return null
            out[i] = value
        }
        return out
    }

    private fun parseIpv6Groups(address: String): List<Int>? {
        val halves = address.split("::")
        if (halves.size > 2) return null
        val compressed = halves.size == 2
        val head = parseHexGroups(halves[0]) ?: return null
        val tail = if (compressed) parseHexGroups(halves[1]) ?: return null else emptyList()
        val missing = 8 - head.size - tail.size
        if (if (compressed) missing < 1 else missing != 0) return null
        return head + List(missing) { 0 } + tail
    }

    private fun parseHexGroups(section: String): List<Int>? {
        if (section.isEmpty()) return emptyList()
        val pieces = section.split(':')
        val result = ArrayList<Int>(pieces.size)
        for (piece in pieces) {
            if (piece.length !in 1..4) return null
            val value = piece.lowercase(Locale.ROOT).toIntOrNull(16) ?: return null
            result.add(value)
        }
        return result
    }

    private fun formatIpv6(groups: List<Int>): String {
        var runStart = -1
        var runLength = 1
        var index = 0
        while (index < groups.size) {
            val start = index
            while (index < groups.size && groups[index] == 0) index++
            if (index - start > runLength) {
                runStart = start
                runLength = index - start
            }
            index++
        }
        val text = groups.map { it.toString(16) }
        if (runStart < 0) return text.joinToString(":")
        val head = text.subList(0, runStart).joinToString(":")
        val tail = text.subList(runStart + runLength, text.size).joinToString(":")
        return "$head::$tail"
    }
}
