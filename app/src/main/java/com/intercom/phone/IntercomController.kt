package com.intercom.phone

import android.content.Context
import android.os.Build
import android.provider.Settings
import com.intercom.phone.audio.AudioMode
import com.intercom.phone.audio.AudioProfile
import com.intercom.phone.audio.AudioRoute
import com.intercom.phone.net.NearbyHost
import com.intercom.phone.net.NearbyPhase
import com.intercom.phone.net.NearbyRole
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import java.net.InetAddress

enum class TalkMode { OPEN, PTT }

/** How the phones reach each other. */
enum class ConnectionMode { WIFI, NEARBY }

data class PeerInfo(
    val id: Int,
    val name: String,
    val address: String,
    val talking: Boolean,
    val pttMode: Boolean,
)

/**
 * State shared by the UI and [IntercomService]. Settings the user changes are saved to
 * SharedPreferences as they change.
 */
object IntercomController {
    // Settings (persisted)
    val name = MutableStateFlow("Phone")
    val channel = MutableStateFlow("crew")
    val mode = MutableStateFlow(TalkMode.OPEN)
    val route = MutableStateFlow(AudioRoute.AUTO)
    val volumeKeyPtt = MutableStateFlow(true)
    val volume = MutableStateFlow(1f)
    val sensitivity = MutableStateFlow(0.5f)
    val manualPeers = MutableStateFlow<Set<String>>(emptySet())
    val connectionMode = MutableStateFlow(ConnectionMode.NEARBY)
    val audioMode = MutableStateFlow(AudioMode.MUSIC)
    val duckMusic = MutableStateFlow(true)

    // Live state
    val running = MutableStateFlow(false)
    val muted = MutableStateFlow(false)
    val pttPressed = MutableStateFlow(false)
    val transmitting = MutableStateFlow(false)
    val micLevel = MutableStateFlow(0f)
    val peers = MutableStateFlow<List<PeerInfo>>(emptyList())
    val availableRoutes = MutableStateFlow(listOf(AudioRoute.AUTO))
    val activeOutput = MutableStateFlow("")
    val micSource = MutableStateFlow("")
    val audioProfile = MutableStateFlow<AudioProfile?>(null)
    val localIps = MutableStateFlow<List<String>>(emptyList())
    val status = MutableStateFlow<String?>(null)

    // Nearby (Wi-Fi Direct)
    val nearbyRole = MutableStateFlow(NearbyRole.NONE)
    val nearbyTarget = MutableStateFlow<NearbyHost?>(null)
    val nearbyStatus = MutableStateFlow<String?>(null)
    val nearbyPhase = MutableStateFlow(NearbyPhase.IDLE)
    val nearbyHosts = MutableStateFlow<List<NearbyHost>>(emptyList())
    val nearbyPermission = MutableStateFlow(false)
    val groupOwnerAddress = MutableStateFlow<InetAddress?>(null)
    val uiVisible = MutableStateFlow(false)

    private var initialised = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Synchronized
    fun init(context: Context) {
        if (initialised) return
        initialised = true
        val p = context.applicationContext.getSharedPreferences("intercom", Context.MODE_PRIVATE)
        name.value = p.getString("name", null) ?: deviceName(context)
        channel.value = p.getString("channel", null) ?: channel.value
        mode.value = runCatching { TalkMode.valueOf(p.getString("mode", "")!!) }.getOrDefault(mode.value)
        route.value = runCatching { AudioRoute.valueOf(p.getString("route", "")!!) }.getOrDefault(route.value)
        volumeKeyPtt.value = p.getBoolean("volumeKeyPtt", volumeKeyPtt.value)
        volume.value = p.getFloat("volume", volume.value)
        sensitivity.value = p.getFloat("sensitivity", sensitivity.value)
        manualPeers.value = p.getStringSet("manualPeers", emptySet())!!.toSet()
        connectionMode.value = runCatching { ConnectionMode.valueOf(p.getString("connectionMode", "")!!) }
            .getOrDefault(connectionMode.value)
        audioMode.value = runCatching { AudioMode.valueOf(p.getString("audioMode", "")!!) }.getOrDefault(audioMode.value)
        duckMusic.value = p.getBoolean("duckMusic", duckMusic.value)

        fun <T> StateFlow<T>.persist(save: (T) -> Unit) = drop(1).onEach(save).launchIn(scope)
        name.persist { p.edit().putString("name", it).apply() }
        channel.persist { p.edit().putString("channel", it).apply() }
        mode.persist { p.edit().putString("mode", it.name).apply() }
        route.persist { p.edit().putString("route", it.name).apply() }
        volumeKeyPtt.persist { p.edit().putBoolean("volumeKeyPtt", it).apply() }
        volume.persist { p.edit().putFloat("volume", it).apply() }
        sensitivity.persist { p.edit().putFloat("sensitivity", it).apply() }
        manualPeers.persist { p.edit().putStringSet("manualPeers", it).apply() }
        connectionMode.persist { p.edit().putString("connectionMode", it.name).apply() }
        audioMode.persist { p.edit().putString("audioMode", it.name).apply() }
        duckMusic.persist { p.edit().putBoolean("duckMusic", it).apply() }
    }

    /** The name the user gave the phone (e.g. "Redmi 10C"), else the model. */
    private fun deviceName(context: Context): String =
        runCatching { Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME) }.getOrNull()
            ?.takeIf { it.isNotBlank() }?.take(24)
            ?: Build.MODEL ?: "Phone"

    /** Headset or notification button: talk toggle in push-to-talk mode, mute toggle in open mode. */
    fun headsetButton() {
        if (mode.value == TalkMode.PTT) pttPressed.value = !pttPressed.value
        else muted.value = !muted.value
    }

    fun setMode(m: TalkMode) {
        mode.value = m
        pttPressed.value = false
    }
}
