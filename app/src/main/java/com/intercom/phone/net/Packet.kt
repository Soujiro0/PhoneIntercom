package com.intercom.phone.net

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Wire format (big endian), one UDP datagram per packet:
 *
 *  magic(2) | ver(1) | type(1) | channelHash(4) | senderId(4) | seq(2) | flags(1) | payload
 *
 * HELLO payload: UTF-8 display name.
 * AUDIO payload: 16 kHz mono PCM16 little-endian samples (one 20 ms frame = 640 bytes).
 * BYE   payload: empty.
 * PEERS payload: count(1) + IPv4 addresses (4 bytes each) of the peers the sender knows.
 */
object Packet {
    const val MAGIC: Int = 0x4943 // "IC"
    const val VERSION: Int = 1
    const val HEADER_SIZE = 15

    const val TYPE_HELLO = 1
    const val TYPE_AUDIO = 2
    const val TYPE_BYE = 3
    const val TYPE_PEERS = 4
    const val MAX_PEERS = 16

    const val FLAG_TALKING = 0x01
    const val FLAG_PTT_MODE = 0x02

    const val MAX_NAME_BYTES = 32

    data class Decoded(
        val type: Int,
        val channelHash: Int,
        val senderId: Int,
        val seq: Int,
        val flags: Int,
        val payloadOffset: Int,
        val payloadLength: Int,
    )

    fun encode(
        type: Int,
        channelHash: Int,
        senderId: Int,
        seq: Int,
        flags: Int,
        payload: ByteArray = ByteArray(0),
        payloadLength: Int = payload.size,
    ): ByteArray {
        val out = ByteArray(HEADER_SIZE + payloadLength)
        val bb = ByteBuffer.wrap(out).order(ByteOrder.BIG_ENDIAN)
        bb.putShort(MAGIC.toShort())
        bb.put(VERSION.toByte())
        bb.put(type.toByte())
        bb.putInt(channelHash)
        bb.putInt(senderId)
        bb.putShort(seq.toShort())
        bb.put(flags.toByte())
        System.arraycopy(payload, 0, out, HEADER_SIZE, payloadLength)
        return out
    }

    fun decode(buf: ByteArray, length: Int): Decoded? {
        if (length < HEADER_SIZE) return null
        val bb = ByteBuffer.wrap(buf, 0, length).order(ByteOrder.BIG_ENDIAN)
        val magic = bb.short.toInt() and 0xFFFF
        if (magic != MAGIC) return null
        val ver = bb.get().toInt() and 0xFF
        if (ver != VERSION) return null
        val type = bb.get().toInt() and 0xFF
        val channel = bb.int
        val sender = bb.int
        val seq = bb.short.toInt() and 0xFFFF
        val flags = bb.get().toInt() and 0xFF
        return Decoded(type, channel, sender, seq, flags, HEADER_SIZE, length - HEADER_SIZE)
    }

    fun encodeName(name: String): ByteArray {
        val bytes = name.trim().ifEmpty { "Phone" }.toByteArray(Charsets.UTF_8)
        if (bytes.size <= MAX_NAME_BYTES) return bytes
        // Trim without cutting a multi-byte character in half.
        var end = MAX_NAME_BYTES
        while (end > 0 && (bytes[end].toInt() and 0xC0) == 0x80) end--
        return bytes.copyOf(end)
    }

    /** IPv4 addresses (4 bytes each) -> PEERS payload. */
    fun encodePeers(addresses: List<ByteArray>): ByteArray {
        val list = addresses.filter { it.size == 4 }.take(MAX_PEERS)
        val out = ByteArray(1 + 4 * list.size)
        out[0] = list.size.toByte()
        list.forEachIndexed { i, a -> System.arraycopy(a, 0, out, 1 + 4 * i, 4) }
        return out
    }

    fun decodePeers(buf: ByteArray, offset: Int, length: Int): List<ByteArray> {
        if (length < 1) return emptyList()
        val n = (buf[offset].toInt() and 0xFF).coerceAtMost((length - 1) / 4).coerceAtMost(MAX_PEERS)
        return List(n) { i -> buf.copyOfRange(offset + 1 + 4 * i, offset + 5 + 4 * i) }
    }

    /** PCM16 samples -> little-endian bytes. */
    fun samplesToBytes(samples: ShortArray, count: Int = samples.size): ByteArray {
        val out = ByteArray(count * 2)
        for (i in 0 until count) {
            val s = samples[i].toInt()
            out[2 * i] = (s and 0xFF).toByte()
            out[2 * i + 1] = ((s shr 8) and 0xFF).toByte()
        }
        return out
    }

    /** Little-endian bytes -> PCM16 samples. */
    fun bytesToSamples(buf: ByteArray, offset: Int, length: Int): ShortArray {
        val n = length / 2
        val out = ShortArray(n)
        for (i in 0 until n) {
            val lo = buf[offset + 2 * i].toInt() and 0xFF
            val hi = buf[offset + 2 * i + 1].toInt()
            out[i] = ((hi shl 8) or lo).toShort()
        }
        return out
    }

    /** FNV-1a over the normalised channel name, so "Crew" and " crew " are the same channel. */
    fun channelHash(name: String): Int {
        var h = 0x811C9DC5.toInt()
        for (b in name.trim().lowercase().toByteArray(Charsets.UTF_8)) {
            h = h xor (b.toInt() and 0xFF)
            h *= 0x01000193
        }
        return h
    }

    /** Signed distance a - b on a 16-bit wrapping sequence counter. */
    fun seqDiff(a: Int, b: Int): Int = ((a - b + 0x8000) and 0xFFFF) - 0x8000
}
