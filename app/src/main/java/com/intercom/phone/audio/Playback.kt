package com.intercom.phone.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Process
import android.util.Log
import java.util.concurrent.Executors

/**
 * Plays the mix of all peers plus [cues].
 *
 * CALL profile: a voice-call stream that plays continuously, paced by AudioTrack's blocking write.
 * MEDIA profile: a "spoken guidance" stream (like navigation prompts) that mixes over music.
 * While someone talks it holds transient "may duck" audio focus, so Android lowers other apps'
 * music, and releases it shortly after. When nothing plays it pauses the track, so it doesn't keep
 * the audio output busy.
 */
class Playback(
    context: Context,
    private val profile: AudioProfile,
    private val cues: Cues,
    private val sources: () -> Collection<JitterBuffer>,
) {
    private val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    @Volatile private var running = false
    @Volatile var gain: Float = 1f
    @Volatile var duckMusic: Boolean = true
    @Volatile var preferredDevice: AudioDeviceInfo? = null
        set(value) {
            field = value
            track?.preferredDevice = value
        }
    private var thread: Thread? = null
    @Volatile private var track: AudioTrack? = null

    private val attributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(
            if (profile == AudioProfile.CALL) AudioAttributes.USAGE_VOICE_COMMUNICATION
            else AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE,
        )
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attributes)
        .setWillPauseWhenDucked(false)
        .setOnAudioFocusChangeListener { }
        .build()
    private val focusExecutor = Executors.newSingleThreadExecutor()
    private var hasFocus = false

    fun start() {
        val minBuf = AudioTrack.getMinBufferSize(
            AudioConfig.SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
        )
        val t = AudioTrack.Builder()
            .setAudioAttributes(attributes)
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
        t.preferredDevice = preferredDevice
        track = t
        running = true
        thread = Thread({ loop(t) }, "intercom-playback").apply { start() }
    }

    private fun loop(t: AudioTrack) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val out = ShortArray(AudioConfig.FRAME_SAMPLES)
        val cueBuf = ShortArray(AudioConfig.FRAME_SAMPLES)
        val scratch = ArrayList<ShortArray>()
        val pool = ArrayList<ShortArray>()
        val pauseWhenIdle = profile == AudioProfile.MEDIA
        var playing = false
        var silentFrames = 0
        var voiceFrames = 0
        try {
            if (!pauseWhenIdle) { t.play(); playing = true }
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
                val voice = scratch.isNotEmpty()
                if (cues.next(cueBuf)) scratch.add(cueBuf)
                val audible = scratch.isNotEmpty()

                // Duck other apps' music while voices play (MEDIA profile; call mode ducks by itself).
                if (voice) { voiceFrames++; silentFrames = 0 } else { silentFrames++; voiceFrames = 0 }
                if (profile == AudioProfile.MEDIA) {
                    if (voice && voiceFrames == 1 && duckMusic) requestFocus()
                    if (!voice && silentFrames == DUCK_RELEASE_FRAMES) abandonFocus()
                }

                if (audible) {
                    Mixer.mix(scratch, out, gain)
                    if (!playing) { t.play(); playing = true }
                } else {
                    out.fill(0)
                }

                if (playing) {
                    val n = t.write(out, 0, out.size)
                    if (n < 0) {
                        Log.w(TAG, "AudioTrack.write returned $n")
                        Thread.sleep(AudioConfig.FRAME_MS.toLong())
                    }
                    if (pauseWhenIdle && !audible && silentFrames > IDLE_PAUSE_FRAMES) {
                        t.pause(); t.flush(); playing = false
                    }
                } else {
                    Thread.sleep(AudioConfig.FRAME_MS.toLong())
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "playback loop failed", e)
        } finally {
            abandonFocus()
            runCatching { t.stop() }
            t.release()
        }
    }

    private fun requestFocus() {
        if (hasFocus) return
        hasFocus = true
        focusExecutor.execute { runCatching { am.requestAudioFocus(focusRequest) } }
    }

    private fun abandonFocus() {
        if (!hasFocus) return
        hasFocus = false
        focusExecutor.execute { runCatching { am.abandonAudioFocusRequest(focusRequest) } }
    }

    fun stop() {
        running = false
        thread?.join(1000)
        thread = null
        track = null
        focusExecutor.shutdown()
    }

    companion object {
        private const val TAG = "Playback"
        private const val DUCK_RELEASE_FRAMES = 40 // 800 ms after the last voice frame
        private const val IDLE_PAUSE_FRAMES = 100 // 2 s of silence
    }
}
