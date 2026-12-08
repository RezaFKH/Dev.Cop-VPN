package com.devcop.app.masque

interface MasqueTunnel {
    val protocolName: String

    @Throws(Exception::class)
    suspend fun connect(
        onPacketReceived: (packet: ByteArray, offset: Int, length: Int) -> Unit,
        onDisconnected: (Throwable?) -> Unit
    )

    fun sendPacket(packet: ByteArray, length: Int)

    suspend fun measurePingMs(): Int?

    suspend fun migrateNetwork(): Boolean = false

    fun close()
}
