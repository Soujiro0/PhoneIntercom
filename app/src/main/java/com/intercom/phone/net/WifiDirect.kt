package com.intercom.phone.net

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.wifi.WpsInfo
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.net.wifi.p2p.nsd.WifiP2pDnsSdServiceInfo
import android.net.wifi.p2p.nsd.WifiP2pDnsSdServiceRequest
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import com.intercom.phone.IntercomController

enum class NearbyRole { NONE, HOST, CLIENT }

/** An intercom host found nearby through Wi-Fi Direct service discovery. */
data class NearbyHost(
    val deviceAddress: String,
    val channel: String,
    val hostName: String,
    /** Host runs Android 9 or older: its group name is random, so join by device address. */
    val legacy: Boolean,
    val seenAt: Long,
)

/**
 * Wi-Fi Direct ("Nearby") connection. The host creates a group whose name and password come from
 * the channel ([P2pNames]). Clients join it, and the regular UDP intercom then runs over the group.
 * The group is never the phone's default network, so each phone keeps using its own mobile data
 * for the internet (maps, etc.).
 *
 * All calls run on the main thread.
 */
@SuppressLint("MissingPermission", "StaticFieldLeak") // Holds only the application context. The activity requests the nearby-devices / location permission first.
object WifiDirect {
    private const val TAG = "WifiDirect"
    private const val SERVICE_TYPE = "_phintercom._udp"
    private const val INSTANCE = "PhoneIntercom"
    private const val CONNECT_TIMEOUT_MS = 25_000L
    private const val SCAN_INTERVAL_MS = 20_000L
    private const val HOST_EXPIRY_MS = 90_000L

    private val c = IntercomController
    private val handler = Handler(Looper.getMainLooper())
    private var app: Context? = null
    private var manager: WifiP2pManager? = null
    private var channel: WifiP2pManager.Channel? = null

    private var role = NearbyRole.NONE
    private var target: NearbyHost? = null
    private var scanning = false
    private var connected = false

    fun init(context: Context) {
        if (app != null) return
        val ctx = context.applicationContext
        app = ctx
        if (!isSupported(ctx)) return
        manager = ctx.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
        val filter = IntentFilter().apply {
            addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
        }
        ContextCompat.registerReceiver(ctx, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    fun isSupported(context: Context): Boolean =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT)

    private fun ensureChannel(): WifiP2pManager.Channel? {
        channel?.let { return it }
        val m = manager ?: return null
        val ctx = app ?: return null
        val ch = m.initialize(ctx, Looper.getMainLooper()) {
            Log.w(TAG, "Wi-Fi Direct channel lost")
            channel = null
        } ?: return null
        m.setDnsSdResponseListeners(
            ch,
            { _, _, _ -> },
            { domain, txt, device -> onTxtRecord(domain, txt, device) },
        )
        channel = ch
        return ch
    }

    // ---- public API -----------------------------------------------------------------

    /** Look for nearby hosts (while the setup screen is visible). */
    fun startScan() {
        if (scanning || manager == null) return
        scanning = true
        scanTick()
    }

    fun stopScan() {
        if (!scanning) return
        scanning = false
        if (role == NearbyRole.NONE) {
            handler.removeCallbacks(scanRunnable)
            val m = manager ?: return
            val ch = ensureChannel() ?: return
            m.clearServiceRequests(ch, null)
            m.stopPeerDiscovery(ch, null)
        }
    }

    /** Called by the service when the intercom starts in Nearby mode. */
    fun start(newRole: NearbyRole, joinTarget: NearbyHost?) {
        if (manager == null) {
            c.nearbyStatus.value = "This phone doesn't support Wi-Fi Direct."
            return
        }
        stopScan()
        role = newRole
        target = joinTarget
        connected = false
        when (newRole) {
            NearbyRole.HOST -> startHost()
            NearbyRole.CLIENT -> startClient()
            NearbyRole.NONE -> Unit
        }
    }

    fun stop() {
        val was = role
        role = NearbyRole.NONE
        target = null
        connected = false
        handler.removeCallbacks(scanRunnable)
        handler.removeCallbacks(connectTimeout)
        handler.removeCallbacks(clientRetry)
        handler.removeCallbacks(hostRetry)
        c.groupOwnerAddress.value = null
        c.nearbyStatus.value = null
        if (was == NearbyRole.NONE) return
        val m = manager ?: return
        val ch = ensureChannel() ?: return
        m.clearLocalServices(ch, null)
        m.stopPeerDiscovery(ch, null)
        if (was == NearbyRole.CLIENT) m.cancelConnect(ch, null)
        m.removeGroup(ch, null)
    }

    // ---- host -----------------------------------------------------------------------

    private val hostRetry = Runnable {
        if (role == NearbyRole.HOST && !connected) checkThen { formed -> if (!formed) startHost() }
    }

    /** Asks for the real group state (in case a broadcast was missed), then calls [next]. */
    private fun checkThen(next: (formed: Boolean) -> Unit) {
        val m = manager ?: return
        val ch = ensureChannel() ?: return
        m.requestConnectionInfo(ch) { info ->
            onConnectionInfo(info)
            next(connected)
        }
    }

    private fun startHost() {
        val m = manager ?: return
        val ch = ensureChannel() ?: return
        c.nearbyStatus.value = "Starting Wi-Fi Direct group…"
        // Clear any group left over from before, then create ours.
        m.removeGroup(ch, done { createGroup() })
    }

    private fun createGroup() {
        if (role != NearbyRole.HOST) return
        val m = manager ?: return
        val ch = ensureChannel() ?: return
        val chan = c.channel.value
        val listener = object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                // "connected" is set once the group has actually formed (onConnectionInfo).
                c.nearbyStatus.value = "Hosting \"$chan\" over Wi-Fi Direct. On the other phones choose " +
                    "Nearby, enter the same channel and tap Join."
                advertise()
                scanTick() // keeps this phone discoverable
                handler.removeCallbacks(hostRetry)
                handler.postDelayed(hostRetry, 20_000) // no-op if the group formed by then
            }

            override fun onFailure(reason: Int) {
                c.nearbyStatus.value = "Could not start Wi-Fi Direct (${reasonText(reason)}). Retrying…"
                handler.postDelayed(hostRetry, 5_000)
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val config = WifiP2pConfig.Builder()
                .setNetworkName(P2pNames.networkName(chan))
                .setPassphrase(P2pNames.passphrase(chan))
                .build()
            m.createGroup(ch, config, listener)
        } else {
            m.createGroup(ch, listener)
        }
    }

    private fun advertise() {
        val m = manager ?: return
        val ch = ensureChannel() ?: return
        val record = mapOf(
            "ch" to c.channel.value.trim().take(24),
            "n" to c.name.value.trim().take(20),
            "l" to if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) "1" else "0",
        )
        val info = WifiP2pDnsSdServiceInfo.newInstance(INSTANCE, SERVICE_TYPE, record)
        m.clearLocalServices(ch, done { m.addLocalService(ch, info, log("addLocalService")) })
    }

    // ---- client ---------------------------------------------------------------------

    private val clientRetry = Runnable {
        if (role == NearbyRole.CLIENT && !connected) checkThen { formed -> if (!formed) startClient() }
    }

    private val connectTimeout = Runnable {
        if (role == NearbyRole.CLIENT && !connected) checkThen { formed -> if (!formed) giveUpAndRetry() }
    }

    private fun giveUpAndRetry() {
        c.nearbyStatus.value = "No host found for \"${c.channel.value}\" yet. Check that one phone " +
            "tapped Host with the same channel and is close by. Retrying…"
        manager?.let { m -> ensureChannel()?.let { m.cancelConnect(it, null) } }
        handler.postDelayed(clientRetry, 5_000)
    }

    @Suppress("DEPRECATION") // WpsInfo is the only way to join an Android 9 host.
    private fun startClient() {
        val m = manager ?: return
        val ch = ensureChannel() ?: return
        val chan = c.channel.value
        val t = target
        val config: WifiP2pConfig = if (t != null && (t.legacy || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q)) {
            WifiP2pConfig().apply {
                deviceAddress = t.deviceAddress
                wps.setup = WpsInfo.PBC
                groupOwnerIntent = 0
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            WifiP2pConfig.Builder()
                .setNetworkName(P2pNames.networkName(chan))
                .setPassphrase(P2pNames.passphrase(chan))
                .build()
        } else {
            c.nearbyStatus.value = "On this Android version, pick the host from the Nearby list to join."
            return
        }
        c.nearbyStatus.value = if (t != null && t.legacy) {
            "Asking ${t.hostName}'s phone to let you in. Accept the prompt on that phone."
        } else {
            "Looking for the host of \"$chan\"…"
        }
        m.removeGroup(ch, done {
            if (role != NearbyRole.CLIENT) return@done
            m.connect(ch, config, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    handler.removeCallbacks(connectTimeout)
                    handler.postDelayed(connectTimeout, CONNECT_TIMEOUT_MS)
                }

                override fun onFailure(reason: Int) {
                    c.nearbyStatus.value = "Could not connect (${reasonText(reason)}). Retrying…"
                    handler.postDelayed(clientRetry, 5_000)
                }
            })
        })
    }

    // ---- connection state -----------------------------------------------------------

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> {
                    val state = intent.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE, -1)
                    if (state == WifiP2pManager.WIFI_P2P_STATE_DISABLED && role != NearbyRole.NONE) {
                        c.nearbyStatus.value = "Wi-Fi is off. Turn Wi-Fi on; you don't need to join a network."
                    }
                }
                WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                    if (role == NearbyRole.NONE) return
                    val m = manager ?: return
                    val ch = ensureChannel() ?: return
                    m.requestConnectionInfo(ch) { info -> onConnectionInfo(info) }
                }
            }
        }
    }

    private fun onConnectionInfo(info: WifiP2pInfo?) {
        if (role == NearbyRole.NONE) return
        if (info != null && info.groupFormed) {
            c.groupOwnerAddress.value = info.groupOwnerAddress
            if (role == NearbyRole.CLIENT && !info.isGroupOwner && !connected) {
                connected = true
                handler.removeCallbacks(connectTimeout)
                handler.removeCallbacks(clientRetry)
                c.nearbyStatus.value = "Connected to the host over Wi-Fi Direct. Mobile data stays on for maps."
            }
            if (role == NearbyRole.HOST && info.isGroupOwner) {
                connected = true
                handler.removeCallbacks(hostRetry)
            }
        } else {
            c.groupOwnerAddress.value = null
            if (!connected) return
            connected = false
            if (role == NearbyRole.CLIENT) {
                c.nearbyStatus.value = "Lost the host. Reconnecting…"
                handler.postDelayed(clientRetry, 3_000)
            } else {
                c.nearbyStatus.value = "The Wi-Fi Direct group stopped. Restarting…"
                handler.postDelayed(hostRetry, 3_000)
            }
        }
    }

    // ---- discovery ------------------------------------------------------------------

    private val scanRunnable = Runnable { scanTick() }

    private fun scanTick() {
        handler.removeCallbacks(scanRunnable)
        if (!scanning && role != NearbyRole.HOST) return
        val m = manager ?: return
        val ch = ensureChannel() ?: return
        m.discoverPeers(ch, log("discoverPeers"))
        if (scanning) {
            m.clearServiceRequests(ch, done {
                m.addServiceRequest(ch, WifiP2pDnsSdServiceRequest.newInstance(), done {
                    m.discoverServices(ch, log("discoverServices"))
                })
            })
            val now = System.currentTimeMillis()
            c.nearbyHosts.value = c.nearbyHosts.value.filter { now - it.seenAt < HOST_EXPIRY_MS }
        }
        handler.postDelayed(scanRunnable, SCAN_INTERVAL_MS)
    }

    private fun onTxtRecord(domain: String, txt: Map<String, String>, device: WifiP2pDevice) {
        if (!domain.lowercase().contains(SERVICE_TYPE)) return
        val chan = txt["ch"]?.takeIf { it.isNotBlank() } ?: return
        val host = NearbyHost(
            deviceAddress = device.deviceAddress,
            channel = chan,
            hostName = txt["n"]?.takeIf { it.isNotBlank() } ?: device.deviceName ?: "Phone",
            legacy = txt["l"] == "1",
            seenAt = System.currentTimeMillis(),
        )
        c.nearbyHosts.value = (c.nearbyHosts.value.filter { it.deviceAddress != host.deviceAddress } + host)
            .sortedBy { it.channel.lowercase() }
    }

    // ---- helpers --------------------------------------------------------------------

    /** Listener that runs [next] whether the call worked or not. */
    private fun done(next: () -> Unit) = object : WifiP2pManager.ActionListener {
        override fun onSuccess() = next()
        override fun onFailure(reason: Int) = next()
    }

    private fun log(what: String) = object : WifiP2pManager.ActionListener {
        override fun onSuccess() {}
        override fun onFailure(reason: Int) {
            Log.d(TAG, "$what failed: ${reasonText(reason)}")
        }
    }

    private fun reasonText(reason: Int) = when (reason) {
        WifiP2pManager.P2P_UNSUPPORTED -> "not supported"
        WifiP2pManager.BUSY -> "Wi-Fi is busy"
        WifiP2pManager.NO_SERVICE_REQUESTS -> "no requests"
        else -> "error $reason"
    }
}
