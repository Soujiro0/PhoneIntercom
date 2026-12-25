package com.intercom.phone

import com.intercom.phone.audio.Mixer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MixerTest {
    @Test
    fun sumsQuietInputsExactly() {
        val out = ShortArray(3)
        Mixer.mix(listOf(shortArrayOf(100, -200, 0), shortArrayOf(50, 50, -7)), out)
        assertEquals(listOf(150, -150, -7), out.map { it.toInt() })
    }

    @Test
    fun softClipsLoudSumsWithoutWrapping() {
        val out = ShortArray(2)
        Mixer.mix(listOf(shortArrayOf(30000, -30000), shortArrayOf(30000, -30000)), out)
        assertTrue(out[0] in 24001..32767)
        assertTrue(out[1] in -32767..-24001)
    }

    @Test
    fun softClipIsMonotonic() {
        var prev = Int.MIN_VALUE
        for (x in 0..200_000 step 997) {
            val y = Mixer.softClip(x)
            assertTrue(y >= prev)
            assertTrue(y <= 32767)
            prev = y
        }
    }

    @Test
    fun gainApplies() {
        val out = ShortArray(1)
        Mixer.mix(listOf(shortArrayOf(1000)), out, gain = 0.5f)
        assertEquals(500, out[0].toInt())
    }

    @Test
    fun rmsOfConstant() {
        assertEquals(1000.0, Mixer.rms(ShortArray(10) { 1000 }), 1e-6)
    }
}
