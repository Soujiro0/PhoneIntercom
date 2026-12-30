package com.intercom.phone.audio

/**
 * Energy voice gate for open-mic mode.
 *
 * - Noise floor: the quietest frame of the last [floorWindow] frames (about 1.5 s), smoothed.
 *   Speech always has short pauses, so the floor follows steady background noise (fans, road,
 *   the phone's own gain) within a couple of seconds and is not dragged up by talking.
 * - Opens when [openFrames] frames in a row are clearly above the floor, so a single click doesn't open it.
 * - Stays open for [hangFrames] after the last loud frame, so words aren't cut between syllables.
 *
 * Pure Kotlin so it can be unit-tested.
 */
class VoiceGate(
    private val floorWindow: Int = 75,
    private val openFrames: Int = 3,
    private val hangFrames: Int = 15,
) {
    /** 0..1, higher opens on quieter speech. */
    var sensitivity: Float = 0.5f

    private val recent = DoubleArray(floorWindow) { Double.MAX_VALUE }
    private var pos = 0
    private var filled = 0
    private var floor = 0.0
    private var loudRun = 0
    private var hang = 0

    var isOpen: Boolean = false
        private set

    val noiseFloor: Double get() = floor

    fun threshold(): Double {
        val s = sensitivity.coerceIn(0f, 1f)
        val factor = 3.5 - 2.0 * s // 3.5x .. 1.5x above the floor
        // Absolute minimum above the floor. Close speech is ~2000+ RMS; voices across the room are ~100-600.
        val margin = 450.0 - 350.0 * s
        return floor * factor + margin
    }

    /** Feeds one frame's RMS; returns whether the gate is open for this frame. */
    fun process(rms: Double): Boolean {
        recent[pos] = rms
        pos = (pos + 1) % floorWindow
        if (filled < floorWindow) filled++

        var min = Double.MAX_VALUE
        for (i in 0 until filled) if (recent[i] < min) min = recent[i]
        // Follow the window minimum: quickly down, a bit slower up.
        floor = when {
            filled == 1 -> min
            min < floor -> floor + (min - floor) * 0.3
            else -> floor + (min - floor) * 0.05
        }

        if (rms > threshold()) loudRun++ else loudRun = 0
        if (loudRun >= openFrames) {
            hang = hangFrames
        } else if (hang > 0) {
            hang--
        }
        isOpen = hang > 0
        return isOpen
    }
}

/**
 * Slow software gain for speech: brings quiet voices up towards [target] RMS, between 1x and [maxGain].
 * Only adapts on frames that hold speech, so it never pumps up background noise between words.
 */
class SoftAgc(
    private val target: Double = 3000.0,
    private val maxGain: Double = 6.0,
) {
    var gain: Double = 1.0
        private set

    fun apply(frame: ShortArray, rms: Double, voice: Boolean) {
        if (voice && rms > 1.0) {
            val wanted = (target / rms).coerceIn(1.0, maxGain)
            // Faster when it must come down (loud speech), slower going up.
            gain += (wanted - gain) * (if (wanted < gain) 0.3 else 0.05)
        }
        if (gain <= 1.001) return
        for (i in frame.indices) {
            frame[i] = Mixer.softClip((frame[i] * gain).toInt()).toShort()
        }
    }
}
