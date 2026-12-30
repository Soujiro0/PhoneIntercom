package com.intercom.phone

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.util.Log
import android.view.KeyEvent
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.intercom.phone.audio.AudioProfile
import com.intercom.phone.net.NearbyRole
import com.intercom.phone.net.WifiDirect
import com.intercom.phone.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach

/**
 * Keeps the intercom alive with the screen off: foreground service (microphone + connected device),
 * partial wake lock, low-latency Wi-Fi lock and a multicast lock for broadcast/mDNS discovery.
 * Also owns the MediaSession that turns headset button presses into talk/mute toggles.
 */
class IntercomService : Service() {
    private val c = IntercomController
    private var engine: IntercomEngine? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private var session: MediaSessionCompat? = null
    private var scope: CoroutineScope? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        c.init(this)
        when (intent?.action) {
            ACTION_STOP -> { stopSelf(); return START_NOT_STICKY }
            ACTION_TOGGLE_MUTE -> { c.muted.value = !c.muted.value; return START_NOT_STICKY }
            ACTION_TOGGLE_TALK -> { c.headsetButton(); return START_NOT_STICKY }
        }
        if (engine != null) return START_NOT_STICKY

        createChannel()
        val types = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        } else 0
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(), types)
        } catch (e: Exception) {
            Log.e(TAG, "startForeground failed", e)
            c.status.value = "Could not start in the background: ${e.message}"
            stopSelf()
            return START_NOT_STICKY
        }

        acquireLocks()
        startMediaSession()
        try {
            engine = IntercomEngine(this).also { it.start() }
            c.running.value = true
            c.status.value = null
            if (c.connectionMode.value == ConnectionMode.NEARBY) {
                WifiDirect.init(this)
                WifiDirect.start(c.nearbyRole.value, c.nearbyTarget.value)
            }
        } catch (e: Exception) {
            Log.e(TAG, "engine start failed", e)
            c.status.value = "Could not start: ${e.message}"
            stopSelf()
            return START_NOT_STICKY
        }

        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        scope = s
        combine(c.mode, c.muted, c.pttPressed, c.peers.map { it.size }) { m, mu, p, n -> listOf(m, mu, p, n) }
            .distinctUntilChanged()
            .onEach { updateNotification() }
            .launchIn(s)
        combine(c.mode, c.audioProfile) { _, _ -> }.onEach { updateSessionActive() }.launchIn(s)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope?.cancel()
        WifiDirect.stop()
        c.nearbyRole.value = NearbyRole.NONE
        engine?.stop()
        engine = null
        session?.release()
        session = null
        releaseLocks()
        c.running.value = false
        c.pttPressed.value = false
        super.onDestroy()
    }

    // ---- locks ----------------------------------------------------------------------

    @SuppressLint("WakelockTimeout") // Held for as long as the user keeps the intercom on.
    private fun acquireLocks() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PhoneIntercom:audio").apply {
            setReferenceCounted(false); acquire()
        }
        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        @Suppress("DEPRECATION")
        val wifiMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            WifiManager.WIFI_MODE_FULL_LOW_LATENCY
        } else {
            WifiManager.WIFI_MODE_FULL_HIGH_PERF
        }
        wifiLock = wm.createWifiLock(wifiMode, "PhoneIntercom:wifi").apply {
            setReferenceCounted(false); acquire()
        }
        multicastLock = wm.createMulticastLock("PhoneIntercom:discovery").apply {
            setReferenceCounted(false); acquire()
        }
    }

    private fun releaseLocks() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wifiLock?.let { if (it.isHeld) it.release() }
        multicastLock?.let { if (it.isHeld) it.release() }
        wakeLock = null; wifiLock = null; multicastLock = null
    }

    // ---- headset buttons ------------------------------------------------------------

    private fun startMediaSession() {
        val ms = MediaSessionCompat(this, "PhoneIntercom")
        ms.setCallback(object : MediaSessionCompat.Callback() {
            override fun onMediaButtonEvent(mediaButtonEvent: Intent): Boolean {
                val ev = IntentCompat.getParcelableExtra(
                    mediaButtonEvent, Intent.EXTRA_KEY_EVENT, KeyEvent::class.java,
                ) ?: return false
                if (ev.keyCode !in HEADSET_KEYS) return false
                if (ev.action == KeyEvent.ACTION_DOWN && ev.repeatCount == 0) c.headsetButton()
                return true
            }
        })
        ms.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_PLAY or
                        PlaybackStateCompat.ACTION_PAUSE,
                )
                .setState(PlaybackStateCompat.STATE_PLAYING, 0, 1f)
                .build(),
        )
        session = ms
        updateSessionActive()
    }

    /**
     * Headset buttons go to the intercom only in push-to-talk, or in call mode (where music is paused anyway).
     * In open mic with music playing, they keep controlling the music.
     */
    private fun updateSessionActive() {
        session?.isActive = c.mode.value == TalkMode.PTT || c.audioProfile.value == AudioProfile.CALL
    }

    // ---- notification ---------------------------------------------------------------

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL_ID, "Intercom", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while the intercom is on"
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    private fun servicePending(action: String, code: Int): PendingIntent = PendingIntent.getService(
        this, code, Intent(this, IntercomService::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun buildNotification(): android.app.Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val ptt = c.mode.value == TalkMode.PTT
        val peerCount = c.peers.value.size
        val text = buildString {
            append("Channel \"${c.channel.value}\" · ")
            when (c.nearbyRole.value) {
                NearbyRole.HOST -> append("hosting nearby · ")
                NearbyRole.CLIENT, NearbyRole.AUTO -> append("nearby · ")
                NearbyRole.NONE -> Unit
            }
            append(if (peerCount == 1) "1 other phone" else "$peerCount other phones")
            if (c.muted.value) append(" · muted")
            else if (ptt) append(if (c.pttPressed.value) " · TALKING" else " · push-to-talk")
            else append(" · open mic")
        }
        val b = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("Intercom on")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setContentIntent(open)
            .addAction(0, if (c.muted.value) "Unmute" else "Mute", servicePending(ACTION_TOGGLE_MUTE, 1))
        if (ptt) b.addAction(0, if (c.pttPressed.value) "Stop talking" else "Talk", servicePending(ACTION_TOGGLE_TALK, 2))
        b.addAction(0, "Leave", servicePending(ACTION_STOP, 3))
        return b.build()
    }

    private fun updateNotification() {
        if (engine == null) return
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification())
    }

    companion object {
        private const val TAG = "IntercomService"
        private const val CHANNEL_ID = "intercom"
        private const val NOTIFICATION_ID = 1
        const val ACTION_START = "com.intercom.phone.START"
        const val ACTION_STOP = "com.intercom.phone.STOP"
        const val ACTION_TOGGLE_MUTE = "com.intercom.phone.TOGGLE_MUTE"
        const val ACTION_TOGGLE_TALK = "com.intercom.phone.TOGGLE_TALK"

        private val HEADSET_KEYS = setOf(
            KeyEvent.KEYCODE_HEADSETHOOK,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE,
        )

        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context, Intent(context, IntercomService::class.java).setAction(ACTION_START),
            )
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, IntercomService::class.java))
        }
    }
}
