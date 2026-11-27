package app.devcop.app.tunnel

/**
 * Immutable snapshot of tunnel status for UI rendering. Kept as a sealed type
 * so the UI can exhaustively render every state.
 */
sealed interface TunnelState {
    data object Idle : TunnelState

    /** Registration against Cloudflare is in progress (no tunnel yet). */
    data object Registering : TunnelState

    /** VPN consent granted; TUN established; QUIC handshake running. */
    data class Connecting(val endpoint: String) : TunnelState

    /** Tunnel is up. [endpoint] is e.g. "162.159.198.1:443". */
    data class Connected(val endpoint: String, val sinceMillis: Long) : TunnelState

    /** TUN remains blackholed; engine is retrying. [reason] is a short localized-friendly code. */
    data class Reconnecting(val reason: String?) : TunnelState

    data object Disconnecting : TunnelState

    /** Unrecoverable until the user acts. If [canDisconnect] is true, a fail-closed TUN is still active. */
    data class Error(val message: String, val canDisconnect: Boolean = false) : TunnelState
}

data class TunnelStats(val bytesUp: Long = 0L, val bytesDown: Long = 0L) {
    operator fun plus(other: TunnelStats) = TunnelStats(bytesUp + other.bytesUp, bytesDown + other.bytesDown)
}
