package com.intercom.phone.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AudioEffect
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Process
import android.util.Log

/**
 * Reads 20 ms mic frames and hands each one to [onFrame] with the voice-gate decision.
 * When the gate opens, the frames just before it are passed as pre-roll, so the start of the
 * first word isn't lost.
 */
class Capture(
    private val profile: AudioProfile,
    private val onFrame: (samples: ShortArray, voice: Boolean, level: Float, preRoll: List<ShortArray>) -> Unit,
) {
    @Volatile private var running = false
    private var thread: Thread? = null
    private val effects = mutableListOf<AudioEffect>()
    private val gate = VoiceGate()
    private val agc = SoftAgc()

    /** 0..1, higher means the gate opens on quieter speech. */
    @Volatile var sensitivity: Float = 0.5f

    @SuppressLint("MissingPermission") // Checked by the activity before the service starts.
    fun start() {
        val minBuf = AudioRecord.getMinBufferSize(
            AudioConfig.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
        )
        val source = if (profile == AudioProfile.CALL) {
            MediaRecorder.AudioSource.VOICE_COMMUNICATION
        } else {
            // Outside call mode: plain mic, so music playback isn't switched to call audio.
            MediaRecorder.AudioSource.MIC
        }
        val rec = AudioRecord(
            source,
            AudioConfig.SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBuf, AudioConfig.FRAME_SAMPLES * 2 * 4),
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            throw IllegalStateException("Microphone could not be opened")
        }
        attachEffects(rec.audioSessionId)
        running = true
        thread = Thread({ loop(rec) }, "intercom-capture").apply { start() }
    }

    private fun attachEffects(session: Int) {
        if (profile == AudioProfile.CALL && AcousticEchoCanceler.isAvailable()) {
            AcousticEchoCanceler.create(session)?.let { it.enabled = true; effects.add(it) }
        }
        if (NoiseSuppressor.isAvailable()) {
            NoiseSuppressor.create(session)?.let { it.enabled = true; effects.add(it) }
        }
        if (profile == AudioProfile.CALL && AutomaticGainControl.isAvailable()) {
            AutomaticGainControl.create(session)?.let { it.enabled = true; effects.add(it) }
        }
    }

    private fun loop(rec: AudioRecord) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val history = ArrayDeque<ShortArray>()
        var wasOpen = false
        var logCounter = 0
        val logRms = DoubleArray(50)
        var logOpen = 0
        try {
            rec.startRecording()
            while (running) {
                val frame = ShortArray(AudioConfig.FRAME_SAMPLES)
                var read = 0
                while (read < frame.size && running) {
                    val n = rec.read(frame, read, frame.size - read)
                    if (n <= 0) {
                        Log.w(TAG, "AudioRecord.read returned $n")
                        Thread.sleep(5)
                        continue
                    }
                    read += n
                }
                if (!running) break

                val rms = Mixer.rms(frame)
                gate.sensitivity = sensitivity
                val open = gate.process(rms)
                if (profile == AudioProfile.MEDIA) agc.apply(frame, rms, open)

                val preRoll = if (open && !wasOpen) history.toList() else emptyList()
                wasOpen = open
                history.addLast(frame)
                if (history.size > PRE_ROLL_FRAMES) history.removeFirst()

                logRms[logCounter % 50] = rms
                if (open) logOpen++
                if (++logCounter % 50 == 0) {
                    val s = logRms.sorted()
                    Log.d(TAG, "1s: min=%.0f p10=%.0f p25=%.0f p50=%.0f p90=%.0f max=%.0f floor=%.0f thr=%.0f open=%d%% gain=%.1f".format(
                        s[0], s[5], s[12], s[25], s[45], s[49], gate.noiseFloor, gate.threshold(), logOpen * 2, agc.gain,
                    ))
                    logOpen = 0
                }
                val level = (rms * agc.gain / 8000.0).coerceIn(0.0, 1.0).toFloat()
                onFrame(frame, open, level, preRoll)
            }
        } catch (e: Exception) {
            Log.e(TAG, "capture loop failed", e)
        } finally {
            runCatching { rec.stop() }
            rec.release()
        }
    }

    fun stop() {
        running = false
        thread?.join(1000)
        thread = null
        effects.forEach { runCatching { it.release() } }
        effects.clear()
    }

    companion object {
        private const val TAG = "Capture"
        private const val PRE_ROLL_FRAMES = 3
    }
}
