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
 * The gate (simple energy VAD with an adaptive noise floor and a hang time) is only used
 * in open-mic mode; the caller decides what to send.
 */
class Capture(
    private val onFrame: (samples: ShortArray, voice: Boolean, level: Float) -> Unit,
) {
    @Volatile private var running = false
    private var thread: Thread? = null
    private val effects = mutableListOf<AudioEffect>()

    /** 0..1, higher means the gate opens on quieter speech. */
    @Volatile var sensitivity: Float = 0.5f

    @SuppressLint("MissingPermission") // Checked by the activity before the service starts.
    fun start() {
        val minBuf = AudioRecord.getMinBufferSize(
            AudioConfig.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
        )
        val bufSize = maxOf(minBuf, AudioConfig.FRAME_SAMPLES * 2 * 4)
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            AudioConfig.SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufSize,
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
        if (AcousticEchoCanceler.isAvailable()) {
            AcousticEchoCanceler.create(session)?.let { it.enabled = true; effects.add(it) }
        }
        if (NoiseSuppressor.isAvailable()) {
            NoiseSuppressor.create(session)?.let { it.enabled = true; effects.add(it) }
        }
        if (AutomaticGainControl.isAvailable()) {
            AutomaticGainControl.create(session)?.let { it.enabled = true; effects.add(it) }
        }
    }

    private fun loop(rec: AudioRecord) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        var noiseFloor = 150.0
        var hang = 0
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
                // Noise floor follows quiet frames quickly and loud ones slowly.
                noiseFloor = if (rms < noiseFloor) {
                    noiseFloor * 0.9 + rms * 0.1
                } else {
                    noiseFloor * 0.999 + rms * 0.001
                }
                noiseFloor = noiseFloor.coerceIn(30.0, 3000.0)

                val factor = 4.0 - 2.5 * sensitivity // 1.5x .. 4x above the floor
                val threshold = maxOf(noiseFloor * factor, 250.0 - 150.0 * sensitivity)
                if (rms > threshold) hang = HANG_FRAMES else if (hang > 0) hang--

                val level = (rms / 8000.0).coerceIn(0.0, 1.0).toFloat()
                onFrame(frame, hang > 0, level)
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
        private const val HANG_FRAMES = 25 // 500 ms
    }
}
