package com.intercom.phone

import com.intercom.phone.audio.Cue
import com.intercom.phone.audio.Cues
import com.intercom.phone.audio.SoftAgc
import com.intercom.phone.audio.VoiceGate
import com.intercom.phone.net.P2pNames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class VoiceGateTest {
    private val rnd = Random(1)
    private fun noise(level: Double) = level * (0.8 + 0.4 * rnd.nextDouble())

    /** The v0.3 bug: steady background noise kept the gate open. It must close within ~2 s. */
    @Test
    fun closesOnSteadyNoise() {
        val g = VoiceGate()
        repeat(100) { g.process(noise(400.0)) } // 2 s of noise
        var openFrames = 0
        repeat(250) { if (g.process(noise(400.0))) openFrames++ } // next 5 s
        assertEquals(0, openFrames)
    }

    @Test
    fun adaptsWhenNoiseGetsLouder() {
        val g = VoiceGate()
        repeat(100) { g.process(noise(100.0)) }
        repeat(150) { g.process(noise(1200.0)) } // e.g. riding off: road noise rises
        var open = 0
        repeat(100) { if (g.process(noise(1200.0))) open++ }
        assertEquals(0, open)
    }

    @Test
    fun opensOnSpeechAndHangsBetweenWords() {
        val g = VoiceGate()
        repeat(100) { g.process(noise(300.0)) }
        g.process(4000.0)
        g.process(4000.0)
        assertTrue(g.process(4000.0)) // three loud frames open it
        assertTrue(g.process(300.0)) // short pause: still open (hang)
        repeat(20) { g.process(300.0) }
        assertFalse(g.isOpen) // long silence: closed
    }

    @Test
    fun singleClickDoesNotOpen() {
        val g = VoiceGate()
        repeat(100) { g.process(noise(300.0)) }
        assertFalse(g.process(8000.0))
        assertFalse(g.process(300.0))
    }

    @Test
    fun speechWithPausesDoesNotRaiseFloor() {
        val g = VoiceGate()
        repeat(100) { g.process(noise(200.0)) }
        // 3 s of speech: 300 ms words, 100 ms gaps.
        repeat(8) {
            repeat(15) { g.process(5000.0) }
            repeat(5) { g.process(noise(200.0)) }
        }
        assertTrue("floor ${g.noiseFloor}", g.noiseFloor < 400)
    }

    @Test
    fun agcBoostsQuietSpeechButNotSilence() {
        val agc = SoftAgc()
        val frame = ShortArray(320) { 500 }
        repeat(200) { agc.apply(ShortArray(320) { 500 }, 500.0, voice = true) }
        assertTrue(agc.gain > 4.0)
        val g = agc.gain
        repeat(200) { agc.apply(frame.copyOf(), 50.0, voice = false) }
        assertEquals(g, agc.gain, 1e-9) // no adaptation on non-speech
    }

    @Test
    fun cuesPlayThenStop() {
        val cues = Cues()
        val out = ShortArray(320)
        assertFalse(cues.next(out))
        cues.play(Cue.JOIN)
        var frames = 0
        while (cues.next(out)) frames++
        assertTrue(frames in 10..20) // ~270 ms
        assertFalse(cues.pending)
    }

    @Test
    fun laterHostYields() {
        assertTrue(P2pNames.shouldYield(myToken = 900, otherToken = 100))
        assertFalse(P2pNames.shouldYield(myToken = 100, otherToken = 900))
        assertTrue(P2pNames.shouldYield(myToken = 5, otherToken = 0)) // old-version host wins
    }
}

class VoiceGateRoomTest {
    /** Measured on a Redmi 10C: voices across the room swing between ~30 and ~600 RMS. */
    @Test
    fun distantVoicesMostlyStayOut() {
        val rnd = Random(7)
        val g = VoiceGate()
        var open = 0
        repeat(1500) {
            val rms = if (rnd.nextDouble() < 0.35) 30.0 + rnd.nextDouble() * 40 else 60.0 + rnd.nextDouble() * 340
            if (g.process(rms)) open++
        }
        assertTrue("open $open of 1500", open < 150)
    }

    @Test
    fun closeSpeechOverRoomSoundOpens() {
        val rnd = Random(8)
        val g = VoiceGate()
        repeat(200) { g.process(30.0 + rnd.nextDouble() * 300) }
        var open = 0
        repeat(20) { if (g.process(1500.0 + rnd.nextDouble() * 1500)) open++ }
        assertTrue("open $open of 20", open >= 17)
    }
}
