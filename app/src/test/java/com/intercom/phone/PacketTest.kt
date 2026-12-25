package com.intercom.phone

import com.intercom.phone.net.Packet
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PacketTest {
    @Test
    fun audioRoundTrip() {
        val samples = ShortArray(320) { (it * 97 - 16000).toShort() }
        samples[0] = Short.MIN_VALUE
        samples[1] = Short.MAX_VALUE
        val bytes = Packet.encode(
            Packet.TYPE_AUDIO, 0x12345678, -42, 0xFFFF, Packet.FLAG_TALKING or Packet.FLAG_PTT_MODE,
            Packet.samplesToBytes(samples),
        )
        assertEquals(Packet.HEADER_SIZE + 640, bytes.size)
        val d = Packet.decode(bytes, bytes.size)!!
        assertEquals(Packet.TYPE_AUDIO, d.type)
        assertEquals(0x12345678, d.channelHash)
        assertEquals(-42, d.senderId)
        assertEquals(0xFFFF, d.seq)
        assertEquals(Packet.FLAG_TALKING or Packet.FLAG_PTT_MODE, d.flags)
        assertArrayEquals(samples, Packet.bytesToSamples(bytes, d.payloadOffset, d.payloadLength))
    }

    @Test
    fun helloCarriesName() {
        val bytes = Packet.encode(Packet.TYPE_HELLO, 1, 2, 0, 0, Packet.encodeName("Ana's phone"))
        val d = Packet.decode(bytes, bytes.size)!!
        assertEquals("Ana's phone", String(bytes, d.payloadOffset, d.payloadLength, Charsets.UTF_8))
    }

    @Test
    fun longNameIsTrimmedOnCharacterBoundary() {
        val name = "é".repeat(40) // 2 bytes each
        val enc = Packet.encodeName(name)
        assertEquals(32, enc.size)
        assertEquals("é".repeat(16), String(enc, Charsets.UTF_8))
    }

    @Test
    fun rejectsGarbage() {
        assertNull(Packet.decode(ByteArray(10), 10))
        val bad = Packet.encode(Packet.TYPE_HELLO, 1, 2, 0, 0)
        bad[0] = 0
        assertNull(Packet.decode(bad, bad.size))
    }

    @Test
    fun channelHashIgnoresCaseAndSpaces() {
        assertEquals(Packet.channelHash("Crew"), Packet.channelHash("  crew "))
        assertNotEquals(Packet.channelHash("crew"), Packet.channelHash("crew2"))
    }

    @Test
    fun peersRoundTripAndCap() {
        val ips = (1..20).map { byteArrayOf(192.toByte(), 168.toByte(), 49, it.toByte()) }
        val payload = Packet.encodePeers(ips)
        val pkt = Packet.encode(Packet.TYPE_PEERS, 1, 2, 0, 0, payload)
        val d = Packet.decode(pkt, pkt.size)!!
        val back = Packet.decodePeers(pkt, d.payloadOffset, d.payloadLength)
        assertEquals(Packet.MAX_PEERS, back.size)
        assertArrayEquals(ips[0], back[0])
        assertArrayEquals(ips[15], back[15])
    }

    @Test
    fun peersDecodeIgnoresTruncatedPayload() {
        val payload = byteArrayOf(5, 10, 0, 0, 1, 10, 0) // claims 5, holds 1.5
        assertEquals(1, Packet.decodePeers(payload, 0, payload.size).size)
        assertEquals(0, Packet.decodePeers(payload, 0, 0).size)
    }

    @Test
    fun seqDiffWraps() {
        assertEquals(1, Packet.seqDiff(0, 0xFFFF))
        assertEquals(-1, Packet.seqDiff(0xFFFF, 0))
        assertEquals(5, Packet.seqDiff(10, 5))
    }
}
