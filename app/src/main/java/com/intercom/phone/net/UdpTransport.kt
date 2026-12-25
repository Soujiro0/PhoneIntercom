package com.intercom.phone.net

import android.util.Log
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.SocketException

/**
 * One UDP socket on [listenPort] carries everything: broadcast HELLOs, unicast HELLOs and audio.
 */
class UdpTransport(
    private val listenPort: Int,
    private val onPacket: (data: ByteArray, length: Int, from: InetAddress) -> Unit,
) {
    @Volatile private var socket: DatagramSocket? = null
    private var thread: Thread? = null

    fun start() {
        val s = DatagramSocket(null).apply {
            reuseAddress = true
            broadcast = true
            receiveBufferSize = 256 * 1024
            sendBufferSize = 256 * 1024
            bind(InetSocketAddress(listenPort))
        }
        socket = s
        thread = Thread({ receiveLoop(s) }, "intercom-udp-rx").apply {
            priority = Thread.MAX_PRIORITY
            start()
        }
    }

    private fun receiveLoop(s: DatagramSocket) {
        val buf = ByteArray(2048)
        val pkt = DatagramPacket(buf, buf.size)
        while (!s.isClosed) {
            try {
                pkt.setLength(buf.size)
                s.receive(pkt)
                onPacket(buf, pkt.length, pkt.address)
            } catch (e: SocketException) {
                if (!s.isClosed) Log.w(TAG, "receive failed", e)
            } catch (e: Exception) {
                Log.w(TAG, "packet handling failed", e)
            }
        }
    }

    fun send(data: ByteArray, to: InetAddress) {
        val s = socket ?: return
        try {
            s.send(DatagramPacket(data, data.size, to, listenPort))
        } catch (e: Exception) {
            // Peers come and go; a failed send to one of them is not fatal.
            Log.v(TAG, "send to $to failed: ${e.message}")
        }
    }

    fun stop() {
        socket?.close()
        socket = null
        thread?.join(500)
        thread = null
    }

    companion object {
        private const val TAG = "UdpTransport"

        /** IPv4 addresses of this phone (Wi-Fi client and hotspot interfaces included). */
        fun localIpv4(): List<Inet4Address> = interfaces().flatMap { ni ->
            ni.interfaceAddresses.mapNotNull { it.address as? Inet4Address }
        }

        /** Directed broadcast addresses of every up IPv4 interface, plus 255.255.255.255. */
        fun broadcastAddresses(): List<InetAddress> {
            val list = interfaces().flatMap { ni ->
                ni.interfaceAddresses.mapNotNull { ia ->
                    if (ia.address is Inet4Address) ia.broadcast else null
                }
            }.toMutableList()
            list.add(InetAddress.getByName("255.255.255.255"))
            return list.distinct()
        }

        private fun interfaces(): List<NetworkInterface> = try {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().filter {
                it.isUp && !it.isLoopback && !it.name.startsWith("rmnet") && !it.name.startsWith("ccmni") && !it.name.startsWith("dummy")
            }
        } catch (e: Exception) {
            emptyList()
        }
    }
}
