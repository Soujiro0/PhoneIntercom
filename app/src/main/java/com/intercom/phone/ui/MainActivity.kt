package com.intercom.phone.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.core.content.ContextCompat
import com.intercom.phone.IntercomController
import com.intercom.phone.IntercomService
import com.intercom.phone.TalkMode

class MainActivity : ComponentActivity() {
    private val c = IntercomController

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            if (hasMic()) {
                IntercomService.start(this)
            } else {
                c.status.value = "The intercom needs microphone permission."
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        c.init(this)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                IntercomScreen(
                    onJoin = ::join,
                    onLeave = { IntercomService.stop(this) },
                )
            }
        }
    }

    private fun hasMic() = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED

    private fun join() {
        c.status.value = null
        val wanted = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(Manifest.permission.BLUETOOTH_CONNECT)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = wanted.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) IntercomService.start(this) else permissionLauncher.launch(missing.toTypedArray())
    }

    /** Optional: hold a volume key to talk while the app is on screen. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val isVolumeKey = event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || event.keyCode == KeyEvent.KEYCODE_VOLUME_UP
        if (isVolumeKey && c.running.value && c.mode.value == TalkMode.PTT && c.volumeKeyPtt.value) {
            when (event.action) {
                KeyEvent.ACTION_DOWN -> if (event.repeatCount == 0) c.pttPressed.value = true
                KeyEvent.ACTION_UP -> c.pttPressed.value = false
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}
