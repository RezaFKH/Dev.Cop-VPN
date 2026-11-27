package app.devcop.app.ui

import java.net.Inet6Address
import java.net.InetAddress

/** Parsing/guardrails for endpoint scanner input. This never resolves hostnames. */
object EndpointInput {
    const val MAX_CANDIDATES = 24

    fun parse(raw: String): List<String> {
        val candidates = raw
            .split(',', '\n', '\r', ' ', '\t')
            .map(String::trim)
            .filter(String::isNotEmpty)
            .map { it.removePrefix("[").removeSuffix("]") }
            .distinct()

        require(candidates.isNotEmpty()) { "scan_no_candidates" }
        require(candidates.size <= MAX_CANDIDATES) { "scan_too_many_candidates" }
        require(candidates.all(::isIpLiteral)) { "scan_invalid_candidate" }
        return candidates
    }

    private fun isIpLiteral(value: String): Boolean {
        val literal = value.removePrefix("[").removeSuffix("]")
        if (literal.contains(':')) {
            // InetAddress parses a colon-containing literal locally; no DNS lookup occurs.
            if (!literal.matches(Regex("[0-9A-Fa-f:.]+"))) return false
            return runCatching { InetAddress.getByName(literal) is Inet6Address }.getOrDefault(false)
        }
        val octets = literal.split('.')
        return octets.size == 4 && octets.all { octet ->
            octet.isNotEmpty() && octet.length <= 3 && octet.all(Char::isDigit) &&
                octet.toIntOrNull()?.let { it in 0..255 } == true
        }
    }
}
