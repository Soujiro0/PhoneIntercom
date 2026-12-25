package com.intercom.phone.audio

import com.intercom.phone.net.Packet

/**
 * Per-peer jitter buffer for fixed-size frames.
 *
 * - Waits for [targetFrames] frames before it starts playing (and again after every underrun,
 *   so each talk spurt gets the same small cushion).
 * - Reorders by 16-bit sequence number and drops frames that arrive too late.
 * - Hides a lost frame by repeating the last one at reduced gain, at most [maxConceal] times.
 * - Drops a frame when it holds more than [targetFrames] + [maxExtraFrames], so delay can't creep up.
 */
class JitterBuffer(
    private val frameSamples: Int = AudioConfig.FRAME_SAMPLES,
    private val targetFrames: Int = 3,
    private val maxExtraFrames: Int = 4,
    private val maxConceal: Int = 2,
    private val resetDistance: Int = 50,
) {
    private val frames = HashMap<Int, ShortArray>()
    private var nextSeq = -1
    private var playing = false
    private var lastFrame: ShortArray? = null
    private var concealCount = 0

    @get:Synchronized
    val size: Int get() = frames.size

    @Synchronized
    fun put(seq: Int, samples: ShortArray) {
        if (samples.size != frameSamples) return
        if (nextSeq >= 0) {
            val d = Packet.seqDiff(seq, nextSeq)
            if (d < 0) {
                // Late frame, unless the sender restarted with a fresh counter.
                if (d > -resetDistance) return
                reset()
            } else if (d >= resetDistance) {
                reset()
            }
        }
        frames[seq] = samples
        // Hard cap: forget the oldest frame.
        while (frames.size > targetFrames + maxExtraFrames + resetDistance / 2) {
            val oldest = frames.keys.minWithOrNull { a, b -> Packet.seqDiff(a, b) } ?: break
            frames.remove(oldest)
        }
    }

    /**
     * Fills [out] with the next frame. Returns false (and fills silence) when there is nothing to play.
     */
    @Synchronized
    fun poll(out: ShortArray): Boolean {
        if (!playing) {
            if (frames.size < targetFrames) {
                out.fill(0)
                return false
            }
            nextSeq = oldestSeq()
            playing = true
        }

        // Too much buffered: skip ahead one frame to keep delay low.
        if (frames.size > targetFrames + maxExtraFrames) {
            frames.remove(nextSeq)
            nextSeq = (nextSeq + 1) and 0xFFFF
            if (!frames.containsKey(nextSeq)) nextSeq = oldestSeq()
        }

        val frame = frames.remove(nextSeq)
        if (frame != null) {
            frame.copyInto(out)
            lastFrame = frame
            concealCount = 0
            nextSeq = (nextSeq + 1) and 0xFFFF
            return true
        }

        // Missing frame.
        concealCount++
        val produced = conceal(out)
        if (frames.isEmpty()) {
            // Underrun: talk spurt over or network stalled. Re-buffer before playing again.
            if (concealCount > maxConceal) {
                playing = false
                lastFrame = null
            }
        } else {
            nextSeq = (nextSeq + 1) and 0xFFFF
            // A long gap with newer frames waiting: jump to them.
            if (concealCount > maxConceal) nextSeq = oldestSeq()
        }
        return produced
    }

    private fun conceal(out: ShortArray): Boolean {
        val last = lastFrame
        if (last == null || concealCount > maxConceal) {
            out.fill(0)
            return false
        }
        var gain = 1.0f
        repeat(concealCount) { gain *= 0.5f }
        for (i in out.indices) out[i] = (last[i] * gain).toInt().toShort()
        return true
    }

    private fun oldestSeq(): Int =
        frames.keys.minWithOrNull { a, b -> Packet.seqDiff(a, b) } ?: nextSeq

    @Synchronized
    fun reset() {
        frames.clear()
        nextSeq = -1
        playing = false
        lastFrame = null
        concealCount = 0
    }
}
