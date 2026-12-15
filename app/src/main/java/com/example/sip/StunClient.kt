package com.example.sip

import android.net.Network
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.nio.ByteBuffer
import java.security.SecureRandom

/**
 * RFC 5389 STUN Binding Request client for discovering the device's reflexive
 * public IPv4 address and mapped UDP port behind NAT.
 */
object StunClient {

    data class StunEndpoint(
        val ip: String,
        val port: Int,
        val isReflexive: Boolean
    )

    private const val STUN_BINDING_REQUEST: Short = 0x0001
    private const val STUN_BINDING_RESPONSE: Short = 0x0101
    private const val MAGIC_COOKIE: Int = 0x2112A442
    private const val ATTR_MAPPED_ADDRESS = 0x0001
    private const val ATTR_XOR_MAPPED_ADDRESS = 0x0020

    suspend fun discoverMappedAddress(
        stunServerSpec: String,
        localPort: Int = 0,
        timeoutMs: Int = 2200
    ): StunEndpoint = withContext(Dispatchers.IO) {
        val localIp = resolveLocalIpv4Address() ?: "127.0.0.1"
        if (stunServerSpec.isBlank()) {
            return@withContext StunEndpoint(localIp, if (localPort > 0) localPort else 5060, false)
        }
        runCatching {
            val socket = if (localPort > 0) DatagramSocket(localPort) else DatagramSocket()
            socket.use { sock ->
                discoverMappedAddressOnSocket(sock, stunServerSpec, timeoutMs, localIp)
            }
        }.getOrElse {
            StunEndpoint(localIp, if (localPort > 0) localPort else 5060, false)
        }
    }

    suspend fun discoverMappedAddressOnSocket(
        sock: DatagramSocket,
        stunServerSpec: String,
        timeoutMs: Int = 2000,
        fallbackLocalIp: String? = null
    ): StunEndpoint = withContext(Dispatchers.IO) {
        val localIp = fallbackLocalIp?.takeIf { it.isNotBlank() }
            ?: resolveLocalIpv4Address()
            ?: "127.0.0.1"
        val trimmed = stunServerSpec.trim()
        if (trimmed.isBlank()) {
            return@withContext StunEndpoint(localIp, sock.localPort, false)
        }
        val host = trimmed.substringBefore(":")
        val port = trimmed.substringAfter(":", "3478").toIntOrNull() ?: 3478
        val previousTimeout = runCatching { sock.soTimeout }.getOrDefault(0)

        try {
            sock.soTimeout = timeoutMs
            val txId = ByteArray(12).also { SecureRandom().nextBytes(it) }
            val req = ByteBuffer.allocate(20).apply {
                putShort(STUN_BINDING_REQUEST)
                putShort(0) // length
                putInt(MAGIC_COOKIE)
                put(txId)
            }.array()

            val serverAddr = resolveIpv4HostAddress(host)
            sock.send(DatagramPacket(req, req.size, serverAddr, port))

            val buf = ByteArray(1024)
            val respPacket = DatagramPacket(buf, buf.size)
            sock.receive(respPacket)

            parseStunResponse(buf, respPacket.length, txId)
                ?: StunEndpoint(localIp, sock.localPort, false)
        } catch (_: Exception) {
            StunEndpoint(localIp, sock.localPort, false)
        } finally {
            runCatching { sock.soTimeout = previousTimeout }
        }
    }

    private fun parseStunResponse(
        data: ByteArray,
        length: Int,
        expectedTxId: ByteArray
    ): StunEndpoint? {
        if (length < 20) return null
        val bb = ByteBuffer.wrap(data, 0, length)
        val msgType = bb.short
        val msgLen = bb.short.toInt() and 0xFFFF
        val cookie = bb.int
        val txId = ByteArray(12)
        bb.get(txId)
        if (msgType != STUN_BINDING_RESPONSE || cookie != MAGIC_COOKIE || !txId.contentEquals(expectedTxId)) {
            return null
        }

        var fallback: StunEndpoint? = null
        val endOffset = minOf(length, 20 + msgLen)
        while (bb.position() + 4 <= endOffset) {
            val attrType = bb.short.toInt() and 0xFFFF
            val attrLen = bb.short.toInt() and 0xFFFF
            if (bb.position() + attrLen > endOffset) break
            val attrBytes = ByteArray(attrLen)
            bb.get(attrBytes)
            // Attributes are padded to 4-byte boundary
            val padding = (4 - (attrLen % 4)) % 4
            if (bb.position() + padding <= endOffset) {
                bb.position(bb.position() + padding)
            }

            if (attrType == ATTR_XOR_MAPPED_ADDRESS && attrLen >= 8) {
                val family = attrBytes[1].toInt() and 0xFF
                if (family == 0x01) { // IPv4
                    val xPort = ((attrBytes[2].toInt() and 0xFF) shl 8) or (attrBytes[3].toInt() and 0xFF)
                    val mappedPort = xPort xor (MAGIC_COOKIE ushr 16)
                    val cookieBytes = byteArrayOf(
                        ((MAGIC_COOKIE ushr 24) and 0xFF).toByte(),
                        ((MAGIC_COOKIE ushr 16) and 0xFF).toByte(),
                        ((MAGIC_COOKIE ushr 8) and 0xFF).toByte(),
                        (MAGIC_COOKIE and 0xFF).toByte()
                    )
                    val ipBytes = ByteArray(4) { i ->
                        (attrBytes[4 + i].toInt() xor cookieBytes[i].toInt()).toByte()
                    }
                    val ip = InetAddress.getByAddress(ipBytes).hostAddress ?: continue
                    return StunEndpoint(ip, mappedPort, true)
                }
            } else if (attrType == ATTR_MAPPED_ADDRESS && attrLen >= 8) {
                val family = attrBytes[1].toInt() and 0xFF
                if (family == 0x01) {
                    val mappedPort = ((attrBytes[2].toInt() and 0xFF) shl 8) or (attrBytes[3].toInt() and 0xFF)
                    val ip = InetAddress.getByAddress(attrBytes.copyOfRange(4, 8)).hostAddress
                    if (ip != null) {
                        fallback = StunEndpoint(ip, mappedPort, true)
                    }
                }
            }
        }
        return fallback
    }

    /**
     * Queries the kernel routing table (via a temporary connected UDP socket, sending no packets)
     * so we pick the actual outgoing interface IPv4 (e.g. Wi-Fi wlan0 vs cellular rmnet) for remoteHost.
     */
    fun resolveLocalIpv4ForTarget(
        remoteHost: String,
        remotePort: Int,
        network: Network? = null
    ): String? {
        val probed = runCatching {
            val probe = DatagramSocket()
            probe.use { sock ->
                if (network != null) {
                    runCatching { network.bindSocket(sock) }
                }
                val addr = resolveIpv4HostAddress(remoteHost)
                sock.connect(addr, remotePort.coerceIn(1, 65535))
                val local = sock.localAddress
                if (local is Inet4Address && !local.isLoopbackAddress && !local.isAnyLocalAddress) {
                    local.hostAddress
                } else {
                    null
                }
            }
        }.getOrNull()
        return probed ?: resolveLocalIpv4Address()
    }

    fun resolveIpv4HostAddress(host: String): InetAddress {
        return runCatching {
            val all = InetAddress.getAllByName(host)
            all.firstOrNull { it is Inet4Address } ?: all.first()
        }.getOrElse {
            InetAddress.getByName(host)
        }
    }

    fun resolveLocalIpv4Address(): String? {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            interfaces
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is Inet4Address && !it.isLoopbackAddress && !it.isAnyLocalAddress }
                ?.hostAddress
        }.getOrNull()
    }
}
