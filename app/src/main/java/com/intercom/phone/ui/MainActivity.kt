package com.intercom.phone.ui

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import com.intercom.phone.ConnectionMode
import com.intercom.phone.IntercomController
import com.intercom.phone.IntercomService
import com.intercom.phone.Permissions
import com.intercom.phone.TalkMode
import com.intercom.phone.net.NearbyHost
import com.intercom.phone.net.NearbyRole
import com.intercom.phone.net.WifiDirect

class MainActivity : ComponentActivity() {
    private val c = IntercomController
    private var afterPermissions: (() -> Unit)? = null

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            c.nearbyPermission.value = Permissions.hasNearby(this)
            afterPermissions?.invoke()
            afterPermissions = null
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        c.init(this)
        WifiDirect.init(this)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                IntercomScreen(
                    actions = IntercomActions(
                        start = ::start,
                        joinNearby = { joinNearby(it) },
                        allowNearby = { withPermissions(Permissions.nearby()) {} },
                        leave = { IntercomService.stop(this) },
                        nearbySupported = WifiDirect.isSupported(this),
                    ),
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        c.nearbyPermission.value = Permissions.hasNearby(this)
        c.uiVisible.value = true
    }

    override fun onPause() {
        c.uiVisible.value = false
        super.onPause()
    }

    private fun withPermissions(perms: List<String>, then: () -> Unit) {
        val missing = perms.filterNot { Permissions.granted(this, it) }
        if (missing.isEmpty()) {
            then()
        } else {
            afterPermissions = then
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    private fun joinWifi() {
        c.status.value = null
        withPermissions(Permissions.audio()) {
            if (!Permissions.hasMic(this)) {
                c.status.value = "The intercom needs microphone permission."
                return@withPermissions
            }
            c.connectionMode.value = ConnectionMode.WIFI
            c.nearbyRole.value = NearbyRole.NONE
            c.nearbyTarget.value = null
            IntercomService.start(this)
        }
    }

    private fun start() {
        if (c.connectionMode.value == ConnectionMode.NEARBY) startNearby(NearbyRole.AUTO, null) else joinWifi()
    }

    /** Join a specific host from the Nearby list (adopts its channel). */
    private fun joinNearby(target: NearbyHost) {
        c.channel.value = target.channel
        startNearby(NearbyRole.CLIENT, target)
    }

    private fun startNearby(role: NearbyRole, target: NearbyHost?) {
        c.status.value = null
        withPermissions(Permissions.audio() + Permissions.nearby()) {
            when {
                !Permissions.hasMic(this) ->
                    c.status.value = "The intercom needs microphone permission."
                !Permissions.hasNearby(this) ->
                    c.status.value = "Nearby mode needs the \"Nearby devices\" (or Location) permission."
                Permissions.locationNeededButOff(this) ->
                    c.status.value = "Turn on Location: Android 12 and older need it to find nearby phones."
                else -> {
                    WifiDirect.stopScan()
                    c.connectionMode.value = ConnectionMode.NEARBY
                    c.nearbyRole.value = role
                    c.nearbyTarget.value = target
                    IntercomService.start(this)
                }
            }
        }
    }

    /** Optional: hold a volume key to talk while the app is on screen. */
    private fun isPttKey(keyCode: Int) =
        (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP) &&
            c.running.value && c.mode.value == TalkMode.PTT && c.volumeKeyPtt.value

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (!isPttKey(keyCode)) return super.onKeyDown(keyCode, event)
        if (event.repeatCount == 0) c.pttPressed.value = true
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (!isPttKey(keyCode)) return super.onKeyUp(keyCode, event)
        c.pttPressed.value = false
        return true
    }
}
