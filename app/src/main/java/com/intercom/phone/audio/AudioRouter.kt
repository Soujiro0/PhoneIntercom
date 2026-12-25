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

/**
 * Puts the phone in communication mode and sends voice to the chosen device.
 * AUTO prefers a Bluetooth headset, then a wired/USB headset, then the loudspeaker.
 * Re-applies the choice whenever a headset is connected or removed.
 */
class AudioRouter(
    context: Context,
    private val onChanged: (available: List<AudioRoute>, active: String) -> Unit,
) {
    private val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val handler = Handler(Looper.getMainLooper())
    private var previousMode = AudioManager.MODE_NORMAL
    @Volatile private var wanted = AudioRoute.AUTO
    private var started = false

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = apply()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = apply()
    }

    fun start(route: AudioRoute) {
        wanted = route
        previousMode = am.mode
        am.mode = AudioManager.MODE_IN_COMMUNICATION
        am.registerAudioDeviceCallback(deviceCallback, handler)
        started = true
        apply()
    }

    fun setRoute(route: AudioRoute) {
        wanted = route
        if (started) apply()
    }

    fun stop() {
        if (!started) return
        started = false
        am.unregisterAudioDeviceCallback(deviceCallback)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            am.clearCommunicationDevice()
        } else {
            legacySco(false)
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = false
        }
        am.mode = previousMode
    }

    private fun apply() {
        if (!started) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) applyModern() else applyLegacy()
        } catch (e: Exception) {
            Log.w(TAG, "routing failed", e)
        }
    }

    // ---- Android 12+ ----------------------------------------------------------------

    @RequiresApi(Build.VERSION_CODES.S)
    private fun applyModern() {
        val devices = am.availableCommunicationDevices
        val byRoute = LinkedHashMap<AudioRoute, AudioDeviceInfo>()
        for (d in devices) {
            val r = routeOf(d.type) ?: continue
            byRoute.putIfAbsent(r, d)
        }
        val target = when (wanted) {
            AudioRoute.AUTO -> byRoute[AudioRoute.BLUETOOTH] ?: byRoute[AudioRoute.WIRED]
                ?: byRoute[AudioRoute.SPEAKER] ?: byRoute[AudioRoute.EARPIECE]
            else -> byRoute[wanted] ?: byRoute[AudioRoute.BLUETOOTH] ?: byRoute[AudioRoute.WIRED]
                ?: byRoute[AudioRoute.SPEAKER]
        }
        if (target != null && am.communicationDevice?.id != target.id) {
            if (!am.setCommunicationDevice(target)) Log.w(TAG, "setCommunicationDevice refused")
        }
        val active = am.communicationDevice ?: target
        val available = listOf(AudioRoute.AUTO) + AudioRoute.entries.filter { it in byRoute }
        onChanged(available, active?.let { describe(it) } ?: "Default")
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun routeOf(type: Int): AudioRoute? = when (type) {
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        AudioDeviceInfo.TYPE_BLE_HEADSET -> AudioRoute.BLUETOOTH
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_USB_HEADSET -> AudioRoute.WIRED
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> AudioRoute.EARPIECE
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> AudioRoute.SPEAKER
        else -> null
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun describe(d: AudioDeviceInfo): String {
        val name = d.productName?.toString().orEmpty()
        val kind = routeOf(d.type)?.label ?: "Device"
        return if (name.isNotBlank() && name != Build.MODEL) "$kind ($name)" else kind
    }

    // ---- Android 8–11 ---------------------------------------------------------------

    @Suppress("DEPRECATION")
    private fun applyLegacy() {
        val outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val hasBt = outputs.any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
        val hasWired = outputs.any {
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                it.type == AudioDeviceInfo.TYPE_USB_HEADSET
        }
        val hasEarpiece = outputs.any { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }

        val choice = when (wanted) {
            AudioRoute.AUTO -> when {
                hasBt -> AudioRoute.BLUETOOTH
                hasWired -> AudioRoute.WIRED
                else -> AudioRoute.SPEAKER
            }
            AudioRoute.BLUETOOTH -> if (hasBt) AudioRoute.BLUETOOTH else if (hasWired) AudioRoute.WIRED else AudioRoute.SPEAKER
            AudioRoute.WIRED -> if (hasWired) AudioRoute.WIRED else AudioRoute.SPEAKER
            else -> wanted
        }
        when (choice) {
            AudioRoute.BLUETOOTH -> { am.isSpeakerphoneOn = false; legacySco(true) }
            AudioRoute.SPEAKER -> { legacySco(false); am.isSpeakerphoneOn = true }
            else -> { legacySco(false); am.isSpeakerphoneOn = false } // wired or earpiece
        }
        val available = buildList {
            add(AudioRoute.AUTO)
            if (hasBt) add(AudioRoute.BLUETOOTH)
            if (hasWired) add(AudioRoute.WIRED)
            if (hasEarpiece) add(AudioRoute.EARPIECE)
            add(AudioRoute.SPEAKER)
        }
        onChanged(available, choice.label)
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

    companion object {
        private const val TAG = "AudioRouter"
    }
}
