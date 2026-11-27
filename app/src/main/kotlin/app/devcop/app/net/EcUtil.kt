package app.devcop.app.net

import java.math.BigInteger

/**
 * Minimal DER/ASN.1 writer helpers used to marshal an ECDSA P-256 key pair into
 * the exact binary format the WARP registration API expects (SEC1 / PKIX).
 *
 * Go's `x509.ParseECPrivateKey` consumes **SEC1** (`EC PRIVATE KEY`), which is what
 * `usque` produces with `x509.MarshalECPrivateKey`. Java's `PrivateKey.getEncoded()`
 * on the other hand returns PKCS#8, so we build the SEC1 structure by hand from the
 * raw scalar and public point instead of reparsing PKCS#8.
 */
object EcUtil {

    fun fixed32(value: BigInteger): ByteArray {
        val raw = value.toByteArray()
        // Strip leading sign byte, then left-pad to 32 bytes.
        val trimmed = if (raw.size > 32) raw.copyOfRange(raw.size - 32, raw.size) else raw
        return if (trimmed.size < 32) ByteArray(32 - trimmed.size) + trimmed else trimmed
    }

    /**
     * Returns the SEC1 DER encoding (`EC PRIVATE KEY`) of a P-256 key pair,
     * matching Go's `x509.MarshalECPrivateKey`, base64-encoded per registration needs.
     */
    fun marshalSec1PrivateKey(privS: BigInteger, pub: java.security.PublicKey): ByteArray {
        val privBytes = fixed32(privS)
        val ecPub = pub as java.security.interfaces.ECPublicKey
        val x = fixed32(ecPub.w.affineX)
        val y = fixed32(ecPub.w.affineY)
        val point = byteArrayOf(0x04) + x + y

        val oidPrime256v1 = byteArrayOf(
            0x06, 0x08,
            0x2A, 0x86.toByte(), 0x48, 0xCE.toByte(), 0x3D, 0x03, 0x01, 0x07,
        )

        val content =
            derInteger(BigInteger.ONE) +
                derOctetString(privBytes) +
                derExplicit(0xA0, oidPrime256v1) +
                derExplicit(0xA1, derBitString(point))
        return derSequence(content)
    }

    private fun derLength(len: Int): ByteArray = when {
        len < 0x80 -> byteArrayOf(len.toByte())
        len < 0x100 -> byteArrayOf(0x81.toByte(), len.toByte())
        else -> byteArrayOf(0x82.toByte(), (len ushr 8).toByte(), len.toByte())
    }

    private fun tlv(tag: Int, value: ByteArray): ByteArray =
        byteArrayOf(tag.toByte()) + derLength(value.size) + value

    private fun derInteger(value: BigInteger): ByteArray = tlv(0x02, value.toByteArray())

    private fun derOctetString(bytes: ByteArray): ByteArray = tlv(0x04, bytes)

    private fun derBitString(bytes: ByteArray): ByteArray = tlv(0x03, byteArrayOf(0x00) + bytes)

    private fun derExplicit(tag: Int, inner: ByteArray): ByteArray = tlv(tag, inner)

    private fun derSequence(content: ByteArray): ByteArray = tlv(0x30, content)
}
