package com.intercom.phone

import android.content.Context
import android.util.Log
import com.intercom.phone.audio.AudioRouter
import com.intercom.phone.audio.Capture
import com.intercom.phone.audio.JitterBuffer
import com.intercom.phone.audio.Playback
import com.intercom.phone.net.Discovery
import com.intercom.phone.net.Packet
import com.intercom.phone.net.UdpTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

/**
 * Wires mic -> UDP -> every peer, and UDP -> per-peer jitter buffer -> mixer -> headset.
 */
class IntercomEngine(context: Context) {
    private val app = context.applicationContext
    private val c = IntercomController

    private val myId = Random.nextInt() or 1
    private val channelHash = Packet.channelHash(c.channel.value)
    private val myName = Packet.encodeName(c.name.value)
    private val seq = AtomicInteger(Random.nextInt(0, 0xFFFF))

    private class Peer(val id: Int) {
        @Volatile var address: InetAddress? = null
        @Volatile var name: String = "Phone"
        @Volatile var lastSeen: Long = 0
        @Volatile var lastAudio: Long = 0
        @Volatile var pttMode: Boolean = false
        val jitter = JitterBuffer()
    }

    private val peers = ConcurrentHashMap<Int, Peer>()
    /** Addresses learned from other peers' PEERS packets, with the time we heard of them. */
    private val gossip = ConcurrentHashMap<InetAddress, Long>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val transport = UdpTransport(PORT, ::onPacket)
    private val discovery = Discovery(app, PORT, myId)
    private val capture = Capture(::onMicFrame)
    private val playback = Playback { peers.values.map { it.jitter } }
    private val router = AudioRouter(app) { available, active ->
        c.availableRoutes.value = available
        c.activeOutput.value = active
    }

    fun start() {
        try {
            router.start(c.route.value)
            transport.start()
            discovery.start()
            playback.start()
            capture.start()
        } catch (e: Exception) {
            stop()
            throw e
        }

        c.route.onEach { router.setRoute(it) }.launchIn(scope)
        c.volume.onEach { playback.gain = it }.launchIn(scope)
        c.sensitivity.onEach { capture.sensitivity = it }.launchIn(scope)

        // HELLO every 2 s, plus peer timeouts.
        scope.launch(Dispatchers.IO) {
            while (isActive) {
                sendHelloToAll()
                sendPeerList()
                c.localIps.value = UdpTransport.localIpv4().map { it.hostAddress ?: "" }
                val now = System.currentTimeMillis()
                peers.values.removeAll { now - it.lastSeen > PEER_TIMEOUT_MS }
                gossip.entries.removeAll { now - it.value > GOSSIP_TIMEOUT_MS }
                delay(HELLO_INTERVAL_MS)
            }
        }
        // Publish the peer list for the UI.
        scope.launch {
            while (isActive) {
                val now = System.currentTimeMillis()
                c.peers.value = peers.values
                    .sortedBy { it.name.lowercase() }
                    .map {
                        PeerInfo(
                            id = it.id,
                            name = it.name,
                            address = it.address?.hostAddress ?: "?",
                            talking = now - it.lastAudio < 300,
                            pttMode = it.pttMode,
                        )
                    }
                delay(200)
            }
        }
    }

    fun stop() {
        runCatching {
            val bye = Packet.encode(Packet.TYPE_BYE, channelHash, myId, 0, 0)
            peers.values.forEach { p -> p.address?.let { transport.send(bye, it) } }
        }
        scope.cancel()
        capture.stop()
        playback.stop()
        discovery.stop()
        transport.stop()
        router.stop()
        peers.clear()
        c.peers.value = emptyList()
        c.transmitting.value = false
        c.micLevel.value = 0f
    }

    // ---- sending --------------------------------------------------------------------

    private fun helloFlags(): Int = if (c.mode.value == TalkMode.PTT) Packet.FLAG_PTT_MODE else 0

    private fun helloPacket(): ByteArray =
        Packet.encode(Packet.TYPE_HELLO, channelHash, myId, 0, helloFlags(), myName)

    private fun sendHelloToAll() {
        val hello = helloPacket()
        val targets = LinkedHashSet<InetAddress>()
        targets += UdpTransport.broadcastAddresses()
        targets += discovery.candidates
        targets += gossip.keys
        c.groupOwnerAddress.value?.let { targets += it } // Wi-Fi Direct host
        for (ip in c.manualPeers.value) {
            runCatching { InetAddress.getByName(ip.trim()) }.getOrNull()?.let { targets += it }
        }
        peers.values.mapNotNullTo(targets) { it.address }
        for (t in targets) transport.send(hello, t)
    }

    /** Tell every peer about the others, so phones that can't hear each other's broadcasts still meet. */
    private fun sendPeerList() {
        val addresses = peers.values.mapNotNull { it.address as? Inet4Address }
        if (addresses.size < 2) return
        val pkt = Packet.encode(
            Packet.TYPE_PEERS, channelHash, myId, 0, 0, Packet.encodePeers(addresses.map { it.address }),
        )
        for (a in addresses) transport.send(pkt, a)
    }

    private fun onMicFrame(samples: ShortArray, voice: Boolean, level: Float) {
        c.micLevel.value = level
        val ptt = c.mode.value == TalkMode.PTT
        val send = !c.muted.value && (if (ptt) c.pttPressed.value else voice)
        if (c.transmitting.value != send) c.transmitting.value = send
        if (!send || peers.isEmpty()) return

        val flags = Packet.FLAG_TALKING or (if (ptt) Packet.FLAG_PTT_MODE else 0)
        val pkt = Packet.encode(
            Packet.TYPE_AUDIO, channelHash, myId,
            seq.getAndIncrement() and 0xFFFF, flags, Packet.samplesToBytes(samples),
        )
        for (p in peers.values) p.address?.let { transport.send(pkt, it) }
    }

    // ---- receiving ------------------------------------------------------------------

    private fun onPacket(buf: ByteArray, length: Int, from: InetAddress) {
        val d = Packet.decode(buf, length) ?: return
        if (d.channelHash != channelHash || d.senderId == myId) return
        val now = System.currentTimeMillis()
        when (d.type) {
            Packet.TYPE_HELLO -> {
                var isNew = false
                val peer = peers.getOrPut(d.senderId) { isNew = true; Peer(d.senderId) }
                peer.address = from
                peer.name = String(buf, d.payloadOffset, d.payloadLength, Charsets.UTF_8).ifBlank { "Phone" }
                peer.pttMode = d.flags and Packet.FLAG_PTT_MODE != 0
                peer.lastSeen = now
                if (isNew) {
                    Log.i(TAG, "peer joined: ${peer.name} @ $from")
                    transport.send(helloPacket(), from) // answer at once so both sides list each other fast
                }
            }
            Packet.TYPE_AUDIO -> {
                val peer = peers.getOrPut(d.senderId) { Peer(d.senderId) }
                peer.address = from
                peer.lastSeen = now
                peer.lastAudio = now
                peer.pttMode = d.flags and Packet.FLAG_PTT_MODE != 0
                peer.jitter.put(d.seq, Packet.bytesToSamples(buf, d.payloadOffset, d.payloadLength))
            }
            Packet.TYPE_PEERS -> {
                for (ip in Packet.decodePeers(buf, d.payloadOffset, d.payloadLength)) {
                    runCatching { InetAddress.getByAddress(ip) }.getOrNull()?.let { gossip[it] = now }
                }
            }
            Packet.TYPE_BYE -> {
                peers.remove(d.senderId)?.let { Log.i(TAG, "peer left: ${it.name}") }
            }
        }
    }

    companion object {
        private const val TAG = "IntercomEngine"
        const val PORT = 47800
        private const val HELLO_INTERVAL_MS = 2000L
        private const val PEER_TIMEOUT_MS = 6000L
        private const val GOSSIP_TIMEOUT_MS = 10_000L
    }
}
