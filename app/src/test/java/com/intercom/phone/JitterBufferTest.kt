package com.intercom.phone

import com.intercom.phone.audio.JitterBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JitterBufferTest {
    private val n = 4
    private fun frame(v: Int) = ShortArray(n) { v.toShort() }
    private fun jb() = JitterBuffer(frameSamples = n, targetFrames = 3, maxExtraFrames = 4, maxConceal = 2)

    @Test
    fun waitsForTargetThenPlaysInOrder() {
        val b = jb()
        val out = ShortArray(n)
        b.put(10, frame(10))
        b.put(11, frame(11))
        assertFalse(b.poll(out))
        b.put(12, frame(12))
        assertTrue(b.poll(out)); assertEquals(10, out[0].toInt())
        assertTrue(b.poll(out)); assertEquals(11, out[0].toInt())
        assertTrue(b.poll(out)); assertEquals(12, out[0].toInt())
    }

    @Test
    fun reordersOutOfOrderFrames() {
        val b = jb()
        val out = ShortArray(n)
        b.put(2, frame(2)); b.put(0, frame(0)); b.put(1, frame(1))
        b.poll(out); assertEquals(0, out[0].toInt())
        b.poll(out); assertEquals(1, out[0].toInt())
        b.poll(out); assertEquals(2, out[0].toInt())
    }

    @Test
    fun concealsSingleLossAtLowerGain() {
        val b = jb()
        val out = ShortArray(n)
        b.put(0, frame(1000)); b.put(1, frame(1000)); b.put(3, frame(3000))
        b.poll(out); b.poll(out)
        assertTrue(b.poll(out)) // seq 2 lost
        assertEquals(500, out[0].toInt())
        assertTrue(b.poll(out))
        assertEquals(3000, out[0].toInt())
    }

    @Test
    fun dropsLateFrames() {
        val b = jb()
        val out = ShortArray(n)
        b.put(5, frame(5)); b.put(6, frame(6)); b.put(7, frame(7))
        b.poll(out); b.poll(out)
        b.put(5, frame(99)) // already played
        assertTrue(b.poll(out)); assertEquals(7, out[0].toInt())
    }

    @Test
    fun underrunFadesThenStopsAndRebuffers() {
        val b = jb()
        val out = ShortArray(n)
        b.put(0, frame(800)); b.put(1, frame(800)); b.put(2, frame(800))
        repeat(3) { b.poll(out) }
        assertTrue(b.poll(out)); assertEquals(400, out[0].toInt())
        assertTrue(b.poll(out)); assertEquals(200, out[0].toInt())
        assertFalse(b.poll(out)); assertEquals(0, out[0].toInt())
        b.put(3, frame(3)) // next spurt: waits for 3 frames again
        assertFalse(b.poll(out))
        b.put(4, frame(4)); b.put(5, frame(5))
        assertTrue(b.poll(out)); assertEquals(3, out[0].toInt())
    }

    @Test
    fun wrapsSequenceNumbers() {
        val b = jb()
        val out = ShortArray(n)
        b.put(0xFFFE, frame(1)); b.put(0xFFFF, frame(2)); b.put(0, frame(3)); b.put(1, frame(4))
        val got = (1..4).map { b.poll(out); out[0].toInt() }
        assertEquals(listOf(1, 2, 3, 4), got)
    }

    @Test
    fun keepsDelayBounded() {
        val b = jb()
        val out = ShortArray(n)
        for (s in 0 until 20) b.put(s, frame(s))
        // Each poll plays one frame and drops one extra until the excess is gone.
        repeat(7) { b.poll(out) }
        assertTrue("buffer should shrink, size=${b.size}", b.size <= 3 + 4)
    }

    @Test
    fun senderRestartResets() {
        val b = jb()
        val out = ShortArray(n)
        b.put(100, frame(1)); b.put(101, frame(1)); b.put(102, frame(1))
        repeat(3) { b.poll(out) }
        // Sender restarted with a far-away counter.
        b.put(30000, frame(7)); b.put(30001, frame(8)); b.put(30002, frame(9))
        assertTrue(b.poll(out))
        assertEquals(7, out[0].toInt())
        assertTrue(b.poll(out))
        assertEquals(8, out[0].toInt())
    }
}
