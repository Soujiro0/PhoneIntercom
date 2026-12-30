package com.intercom.phone.audio

import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

enum class Cue { JOIN, LEAVE, CONNECTED }

/**
 * Short tones mixed into the intercom output, so the listener hears when someone joins or leaves
 * without looking at the phone. Played through the same path as voices (same headset, same volume).
 */
class Cues {
    private val queue = ConcurrentLinkedQueue<ShortArray>()
    private var current: ShortArray? = null
    private var pos = 0

    fun play(cue: Cue) {
        val tone = when (cue) {
            Cue.JOIN -> tones(660.0 to 90, 990.0 to 120)
            Cue.LEAVE -> tones(990.0 to 90, 660.0 to 120)
            Cue.CONNECTED -> tones(660.0 to 70, 880.0 to 70, 1100.0 to 110)
        }
        if (queue.size < 4) queue.add(tone)
    }

    val pending: Boolean get() = current != null || queue.isNotEmpty()

    /** Fills [out] with the next frame of tone; returns false when nothing is playing. */
    fun next(out: ShortArray): Boolean {
        if (current == null) {
            current = queue.poll() ?: return false
            pos = 0
        }
        val t = current!!
        val n = min(out.size, t.size - pos)
        t.copyInto(out, 0, pos, pos + n)
        if (n < out.size) out.fill(0, n)
        pos += n
        if (pos >= t.size) current = null
        return true
    }

    companion object {
        private const val AMPLITUDE = 7000.0

        /** (frequency Hz, duration ms) pairs, each with a 5 ms fade in/out and a 30 ms gap between. */
        fun tones(vararg parts: Pair<Double, Int>): ShortArray {
            val rate = AudioConfig.SAMPLE_RATE
            val gap = rate * 30 / 1000
            val fade = rate * 5 / 1000
            val total = parts.sumOf { rate * it.second / 1000 + gap }
            val out = ShortArray(total)
            var p = 0
            for ((freq, ms) in parts) {
                val len = rate * ms / 1000
                for (i in 0 until len) {
                    val env = min(1.0, min(i, len - 1 - i).toDouble() / fade)
                    out[p + i] = (AMPLITUDE * env * sin(2 * PI * freq * i / rate)).toInt().toShort()
                }
                p += len + gap
            }
            return out
        }
    }
}
