package com.intercom.phone.audio

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

object AudioConfig {
    const val SAMPLE_RATE = 16_000
    const val FRAME_MS = 20
    const val FRAME_SAMPLES = SAMPLE_RATE * FRAME_MS / 1000 // 320
}

object Mixer {
    private const val KNEE = 24_000
    private const val MAX = 32_767

    /**
     * Sums [inputs] (each at least out.size long) into [out], applies [gain],
     * and soft-clips above the knee so several loud talkers don't crackle.
     */
    fun mix(inputs: List<ShortArray>, out: ShortArray, gain: Float = 1f) {
        for (i in out.indices) {
            var sum = 0
            for (input in inputs) sum += input[i]
            out[i] = softClip((sum * gain).toInt()).toShort()
        }
    }

    fun softClip(x: Int): Int {
        val a = abs(x)
        if (a <= KNEE) return x
        val range = (MAX - KNEE).toDouble()
        val y = KNEE + range * (1.0 - exp(-(a - KNEE) / range))
        val c = y.toInt().coerceAtMost(MAX)
        return if (x < 0) -c else c
    }

    /** RMS of a frame, 0..32767. */
    fun rms(samples: ShortArray, count: Int = samples.size): Double {
        if (count == 0) return 0.0
        var acc = 0.0
        for (i in 0 until count) {
            val s = samples[i].toDouble()
            acc += s * s
        }
        return sqrt(acc / count)
    }
}
