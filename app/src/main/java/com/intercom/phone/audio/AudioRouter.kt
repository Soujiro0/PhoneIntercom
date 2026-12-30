package com.intercom.phone.audio

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.RequiresApi

enum class AudioRoute(val label: String) {
    AUTO("Auto"),
    BLUETOOTH("Bluetooth"),
    WIRED("Wired"),
    EARPIECE("Earpiece"),
    SPEAKER("Speaker"),
}

/** The user's choice. */
enum class AudioMode { MUSIC, CALL }

/** What is actually applied right now. */
enum class AudioProfile {
    /** Normal media audio: music keeps playing in stereo, intercom voices are mixed over it. */
    MEDIA,
    /** Phone-call audio: headset mic over Bluetooth, echo cancelling; music becomes call quality. */
    CALL,
}

data class RouteState(
    val profile: AudioProfile,
    val available: List<AudioRoute>,
    val output: String,
    val mic: String,
    /** MEDIA profile only: the device playback should prefer (null = let Android choose). */
    val preferredOutput: AudioDeviceInfo?,
)

/**
 * Chooses the audio profile and output.
 *
 * In [AudioMode.MUSIC] with a headset connected, it stays out of call mode so music keeps its
 * quality. With no headset (loudspeaker) it falls back to call mode, because only call mode
 * cancels the echo between speaker and microphone. Re-evaluates whenever a device connects or
 * disconnects.
 */
class AudioRouter(
    context: Context,
    private val onChanged: (RouteState) -> Unit,
) {
    private val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val handler = Handler(Looper.getMainLooper())
    private var previousMode = AudioManager.MODE_NORMAL
    @Volatile private var wantedRoute = AudioRoute.AUTO
    @Volatile private var wantedMode = AudioMode.MUSIC
    private var started = false
    private var inCallMode = false

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = apply()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = apply()
    }

    fun start(mode: AudioMode, route: AudioRoute) {
        wantedMode = mode
        wantedRoute = route
        previousMode = am.mode
        am.registerAudioDeviceCallback(deviceCallback, handler)
        started = true
        apply()
    }

    fun setRoute(route: AudioRoute) {
        wantedRoute = route
        if (started) handler.post { apply() }
    }

    fun setMode(mode: AudioMode) {
        wantedMode = mode
        if (started) handler.post { apply() }
    }

    fun stop() {
        if (!started) return
        started = false
        am.unregisterAudioDeviceCallback(deviceCallback)
        leaveCallMode()
    }

    private fun apply() {
        if (!started) return
        try {
            val outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            val headset = outputs.any { isBluetoothMedia(it.type) || isWired(it.type) }
            val state = if (wantedMode == AudioMode.MUSIC && headset) applyMedia(outputs) else applyCall()
            onChanged(state)
        } catch (e: Exception) {
            Log.w(TAG, "routing failed", e)
        }
    }

    // ---- MEDIA profile --------------------------------------------------------------

    private fun applyMedia(outputs: Array<AudioDeviceInfo>): RouteState {
        leaveCallMode()
        val bt = outputs.firstOrNull { isBluetoothMedia(it.type) }
        val wired = outputs.firstOrNull { isWired(it.type) }
        val speaker = outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
        val preferred = when (wantedRoute) {
            AudioRoute.BLUETOOTH -> bt
            AudioRoute.WIRED -> wired
            AudioRoute.SPEAKER -> speaker
            else -> null
        }
        val shown = preferred ?: bt ?: wired ?: speaker
        val available = buildList {
            add(AudioRoute.AUTO)
            if (bt != null) add(AudioRoute.BLUETOOTH)
            if (wired != null) add(AudioRoute.WIRED)
            if (speaker != null) add(AudioRoute.SPEAKER)
        }
        val inputs = am.getDevices(AudioManager.GET_DEVICES_INPUTS)
        val wiredMic = inputs.any {
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET || it.type == AudioDeviceInfo.TYPE_USB_HEADSET
        }
        val usingWired = shown != null && isWired(shown.type)
        val mic = if (usingWired && wiredMic) "Headset mic" else "Phone mic"
        return RouteState(AudioProfile.MEDIA, available, shown?.let { describe(it) } ?: "Default", mic, preferred)
    }

    // ---- CALL profile ---------------------------------------------------------------

    private fun enterCallMode() {
        if (!inCallMode) {
            previousMode = am.mode
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            inCallMode = true
        }
    }

    private fun leaveCallMode() {
        if (!inCallMode) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            am.clearCommunicationDevice()
        } else {
            legacySco(false)
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = false
        }
        am.mode = previousMode
        inCallMode = false
    }

    private fun applyCall(): RouteState {
        enterCallMode()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) applyCallModern() else applyCallLegacy()
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun applyCallModern(): RouteState {
        val byRoute = LinkedHashMap<AudioRoute, AudioDeviceInfo>()
        for (d in am.availableCommunicationDevices) {
            val r = callRouteOf(d.type) ?: continue
            byRoute.putIfAbsent(r, d)
        }
        val target = when (wantedRoute) {
            AudioRoute.AUTO -> byRoute[AudioRoute.BLUETOOTH] ?: byRoute[AudioRoute.WIRED]
                ?: byRoute[AudioRoute.SPEAKER] ?: byRoute[AudioRoute.EARPIECE]
            else -> byRoute[wantedRoute] ?: byRoute[AudioRoute.BLUETOOTH] ?: byRoute[AudioRoute.WIRED]
                ?: byRoute[AudioRoute.SPEAKER]
        }
        if (target != null && am.communicationDevice?.id != target.id) {
            if (!am.setCommunicationDevice(target)) Log.w(TAG, "setCommunicationDevice refused")
        }
        val active = am.communicationDevice ?: target
        val activeRoute = active?.let { callRouteOf(it.type) }
        val mic = if (activeRoute == AudioRoute.BLUETOOTH || activeRoute == AudioRoute.WIRED) "Headset mic" else "Phone mic"
        val available = listOf(AudioRoute.AUTO) + AudioRoute.entries.filter { it in byRoute }
        return RouteState(AudioProfile.CALL, available, active?.let { describe(it) } ?: "Default", mic, null)
    }

    @Suppress("DEPRECATION")
    private fun applyCallLegacy(): RouteState {
        val outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val hasBt = outputs.any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
        val hasWired = outputs.any { isWired(it.type) }
        val hasEarpiece = outputs.any { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
        val choice = when (wantedRoute) {
            AudioRoute.AUTO, AudioRoute.BLUETOOTH -> when {
                hasBt -> AudioRoute.BLUETOOTH
                hasWired -> AudioRoute.WIRED
                else -> AudioRoute.SPEAKER
            }
            AudioRoute.WIRED -> if (hasWired) AudioRoute.WIRED else AudioRoute.SPEAKER
            else -> wantedRoute
        }
        when (choice) {
            AudioRoute.BLUETOOTH -> { am.isSpeakerphoneOn = false; legacySco(true) }
            AudioRoute.SPEAKER -> { legacySco(false); am.isSpeakerphoneOn = true }
            else -> { legacySco(false); am.isSpeakerphoneOn = false }
        }
        val available = buildList {
            add(AudioRoute.AUTO)
            if (hasBt) add(AudioRoute.BLUETOOTH)
            if (hasWired) add(AudioRoute.WIRED)
            if (hasEarpiece) add(AudioRoute.EARPIECE)
            add(AudioRoute.SPEAKER)
        }
        val mic = if (choice == AudioRoute.BLUETOOTH || choice == AudioRoute.WIRED) "Headset mic" else "Phone mic"
        return RouteState(AudioProfile.CALL, available, choice.label, mic, null)
    }

    @Suppress("DEPRECATION")
    private fun legacySco(on: Boolean) {
        if (on && !am.isBluetoothScoOn) {
            am.startBluetoothSco()
            am.isBluetoothScoOn = true
        } else if (!on && am.isBluetoothScoOn) {
            am.isBluetoothScoOn = false
            am.stopBluetoothSco()
        }
    }

    // ---- helpers --------------------------------------------------------------------

    private fun isBluetoothMedia(type: Int) =
        type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || type == TYPE_BLE_HEADSET || type == TYPE_BLE_SPEAKER

    private fun isWired(type: Int) = type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
        type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || type == AudioDeviceInfo.TYPE_USB_HEADSET

    private fun callRouteOf(type: Int): AudioRoute? = when (type) {
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO, TYPE_BLE_HEADSET -> AudioRoute.BLUETOOTH
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_USB_HEADSET -> AudioRoute.WIRED
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> AudioRoute.EARPIECE
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> AudioRoute.SPEAKER
        else -> null
    }

    private fun describe(d: AudioDeviceInfo): String {
        val kind = when {
            isBluetoothMedia(d.type) || d.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth"
            isWired(d.type) -> "Wired headset"
            d.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "Earpiece"
            d.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Speaker"
            else -> "Device"
        }
        val name = d.productName?.toString().orEmpty()
        return if (name.isNotBlank() && name != Build.MODEL && kind == "Bluetooth") "$kind ($name)" else kind
    }

    companion object {
        private const val TAG = "AudioRouter"
        // AudioDeviceInfo.TYPE_BLE_HEADSET / TYPE_BLE_SPEAKER (Android 12+); plain ints so older phones just never match.
        private const val TYPE_BLE_HEADSET = 26
        private const val TYPE_BLE_SPEAKER = 27
    }
}
