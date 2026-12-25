package com.intercom.phone.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import android.util.Log

/**
 * Plays the mix of all peers. The loop is paced by AudioTrack's blocking write:
 * every 20 ms it pulls one frame from each jitter buffer, mixes and writes.
 */
class Playback(
    private val sources: () -> Collection<JitterBuffer>,
) {
    @Volatile private var running = false
    @Volatile var gain: Float = 1f
    private var thread: Thread? = null

    fun start() {
        val minBuf = AudioTrack.getMinBufferSize(
            AudioConfig.SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
        )
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(AudioConfig.SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build(),
            )
            .setBufferSizeInBytes(maxOf(minBuf, AudioConfig.FRAME_SAMPLES * 2 * 3))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .build()
        running = true
        thread = Thread({ loop(track) }, "intercom-playback").apply { start() }
    }

    private fun loop(track: AudioTrack) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val out = ShortArray(AudioConfig.FRAME_SAMPLES)
        val scratch = ArrayList<ShortArray>()
        val pool = ArrayList<ShortArray>()
        try {
            track.play()
            while (running) {
                scratch.clear()
                var i = 0
                for (jb in sources()) {
                    if (pool.size <= i) pool.add(ShortArray(AudioConfig.FRAME_SAMPLES))
                    val buf = pool[i]
                    if (jb.poll(buf)) {
                        scratch.add(buf)
                        i++
                    }
                }
                if (scratch.isEmpty()) out.fill(0) else Mixer.mix(scratch, out, gain)
                val n = track.write(out, 0, out.size)
                if (n < 0) {
                    Log.w(TAG, "AudioTrack.write returned $n")
                    Thread.sleep(AudioConfig.FRAME_MS.toLong())
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "playback loop failed", e)
        } finally {
            runCatching { track.stop() }
            track.release()
        }
    }

    fun stop() {
        running = false
        thread?.join(1000)
        thread = null
    }

    companion object {
        private const val TAG = "Playback"
    }
}
