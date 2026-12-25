package com.intercom.phone.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.intercom.phone.ConnectionMode
import com.intercom.phone.IntercomController
import com.intercom.phone.PeerInfo
import com.intercom.phone.TalkMode
import com.intercom.phone.net.NearbyHost
import com.intercom.phone.net.NearbyRole
import com.intercom.phone.net.WifiDirect

private val Green = Color(0xFF43A047)
private val Red = Color(0xFFE53935)

/** What the screen can ask the activity to do. */
class IntercomActions(
    val joinWifi: () -> Unit,
    val host: () -> Unit,
    val joinNearby: (NearbyHost?) -> Unit,
    val allowNearby: () -> Unit,
    val leave: () -> Unit,
    val nearbySupported: Boolean,
)

@Composable
fun IntercomScreen(actions: IntercomActions) {
    val c = IntercomController
    val running by c.running.collectAsStateWithLifecycle()
    val status by c.status.collectAsStateWithLifecycle()
    val mode by c.mode.collectAsStateWithLifecycle()
    val muted by c.muted.collectAsStateWithLifecycle()

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Phone Intercom", fontSize = 26.sp, fontWeight = FontWeight.Bold)
            status?.let { Text(it, color = Red) }

            if (!running) JoinSection(actions) else RunningHeader(actions.leave)

            HorizontalDivider()
            Text("Talk mode", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = mode == TalkMode.OPEN,
                    onClick = { c.setMode(TalkMode.OPEN) },
                    label = { Text("Open mic") },
                )
                FilterChip(
                    selected = mode == TalkMode.PTT,
                    onClick = { c.setMode(TalkMode.PTT) },
                    label = { Text("Push-to-talk") },
                )
                Spacer(Modifier.weight(1f))
                FilledTonalButton(onClick = { c.muted.value = !muted }) {
                    Text(if (muted) "Muted" else "Mute", color = if (muted) Red else Color.Unspecified)
                }
            }

            if (running) {
                if (mode == TalkMode.PTT) PttButton(muted) else OpenMicMeter(muted)
                PeersSection()
            }

            HorizontalDivider()
            OutputSection()
            HorizontalDivider()
            ManualPeersSection()
            HorizontalDivider()
            OptionsSection()
        }
    }
}

@Composable
private fun JoinSection(actions: IntercomActions) {
    val c = IntercomController
    val name by c.name.collectAsStateWithLifecycle()
    val channel by c.channel.collectAsStateWithLifecycle()
    val connection by c.connectionMode.collectAsStateWithLifecycle()
    OutlinedTextField(
        value = name, onValueChange = { c.name.value = it.take(24) },
        label = { Text("Your name") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = channel, onValueChange = { c.channel.value = it.take(24) },
        label = { Text("Channel") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
    )

    Text("Connect over", style = MaterialTheme.typography.titleMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = connection == ConnectionMode.WIFI,
            onClick = { c.connectionMode.value = ConnectionMode.WIFI },
            label = { Text("Same Wi-Fi / hotspot") },
        )
        FilterChip(
            selected = connection == ConnectionMode.NEARBY,
            onClick = { c.connectionMode.value = ConnectionMode.NEARBY },
            label = { Text("Nearby (Wi-Fi Direct)") },
        )
    }

    if (connection == ConnectionMode.WIFI) {
        Text(
            "Phones on the same Wi-Fi or hotspot that use the same channel name hear each other. " +
                "Connect your headset before or after joining.",
            style = MaterialTheme.typography.bodySmall,
        )
        Button(
            onClick = actions.joinWifi,
            enabled = channel.isNotBlank(),
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Text("Join channel", fontSize = 18.sp) }
    } else {
        NearbySetup(actions, channel)
    }
}

@Composable
private fun NearbySetup(actions: IntercomActions, channel: String) {
    val c = IntercomController
    if (!actions.nearbySupported) {
        Text("This phone doesn't support Wi-Fi Direct. Use Same Wi-Fi / hotspot instead.", color = Red)
        return
    }
    val permission by c.nearbyPermission.collectAsStateWithLifecycle()
    val visible by c.uiVisible.collectAsStateWithLifecycle()
    val hosts by c.nearbyHosts.collectAsStateWithLifecycle()

    // Look for nearby hosts while this screen is showing.
    DisposableEffect(permission, visible) {
        if (permission && visible) WifiDirect.startScan()
        onDispose { WifiDirect.stopScan() }
    }

    Text(
        "Phones connect straight to each other, no router needed, and each keeps its own mobile data " +
            "for maps. Wi-Fi must be on, but you don't need to join a network. One phone taps Host; " +
            "the others enter the same channel and tap Join, or pick it from the list below.",
        style = MaterialTheme.typography.bodySmall,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
        Button(
            onClick = actions.host,
            enabled = channel.isNotBlank(),
            modifier = Modifier.weight(1f).height(52.dp),
        ) { Text("Host", fontSize = 18.sp) }
        Button(
            onClick = { actions.joinNearby(null) },
            enabled = channel.isNotBlank(),
            modifier = Modifier.weight(1f).height(52.dp),
        ) { Text("Join", fontSize = 18.sp) }
    }

    Text("Nearby intercoms", style = MaterialTheme.typography.titleMedium)
    if (!permission) {
        Text(
            "Allow \"Nearby devices\" to see intercoms around you.",
            style = MaterialTheme.typography.bodySmall,
        )
        OutlinedButton(onClick = actions.allowNearby) { Text("Allow") }
    } else if (hosts.isEmpty()) {
        Text("Searching… Hosts show up here once someone taps Host.", style = MaterialTheme.typography.bodySmall)
    }
    hosts.forEach { h ->
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text("\"${h.channel}\"", fontWeight = FontWeight.SemiBold)
                Text("Hosted by ${h.hostName}", style = MaterialTheme.typography.bodySmall)
            }
            OutlinedButton(onClick = { actions.joinNearby(h) }) { Text("Join") }
        }
    }
}

@Composable
private fun RunningHeader(onLeave: () -> Unit) {
    val c = IntercomController
    val channel by c.channel.collectAsStateWithLifecycle()
    val name by c.name.collectAsStateWithLifecycle()
    val ips by c.localIps.collectAsStateWithLifecycle()
    val role by c.nearbyRole.collectAsStateWithLifecycle()
    val nearbyStatus by c.nearbyStatus.collectAsStateWithLifecycle()
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("On channel \"$channel\" as $name", fontWeight = FontWeight.SemiBold)
            if (role != NearbyRole.NONE) {
                Text(
                    if (role == NearbyRole.HOST) "Nearby (Wi-Fi Direct) · host" else "Nearby (Wi-Fi Direct)",
                    style = MaterialTheme.typography.labelMedium,
                )
                nearbyStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
            Text(
                "This phone: " + ips.ifEmpty { listOf("no Wi-Fi address") }.joinToString(", "),
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedButton(onClick = onLeave, modifier = Modifier.padding(top = 6.dp)) { Text("Leave") }
        }
    }
}

@Composable
private fun PttButton(muted: Boolean) {
    val c = IntercomController
    val pressed by c.pttPressed.collectAsStateWithLifecycle()
    val sending by c.transmitting.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(190.dp)
                .clip(CircleShape)
                .background(if (sending) Green else if (muted) Color.DarkGray else MaterialTheme.colorScheme.primaryContainer)
                .pointerInput(Unit) {
                    detectTapGestures(onPress = {
                        c.pttPressed.value = true
                        try { awaitRelease() } finally { c.pttPressed.value = false }
                    })
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                when {
                    muted -> "Muted"
                    pressed -> "TALKING"
                    else -> "Hold to talk"
                },
                fontSize = 22.sp, fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun OpenMicMeter(muted: Boolean) {
    val c = IntercomController
    val level by c.micLevel.collectAsStateWithLifecycle()
    val sending by c.transmitting.collectAsStateWithLifecycle()
    val sensitivity by c.sensitivity.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Dot(if (sending) Green else Color.Gray)
            Spacer(Modifier.width(8.dp))
            Text(
                when {
                    muted -> "Muted"
                    sending -> "Sending your voice"
                    else -> "Listening (mic opens when you speak)"
                },
            )
        }
        LinearProgressIndicator(progress = { level }, modifier = Modifier.fillMaxWidth())
        Text("Voice gate sensitivity", style = MaterialTheme.typography.bodySmall)
        Slider(value = sensitivity, onValueChange = { c.sensitivity.value = it })
    }
}

@Composable
private fun PeersSection() {
    val peers by IntercomController.peers.collectAsStateWithLifecycle()
    Text("Other phones (${peers.size})", style = MaterialTheme.typography.titleMedium)
    if (peers.isEmpty()) {
        Text(
            "Looking for other phones… They must use the same channel and connection type. " +
                "If none show up, add one by IP address below.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
    peers.forEach { PeerRow(it) }
}

@Composable
private fun PeerRow(p: PeerInfo) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Dot(if (p.talking) Green else Color.Gray)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(p.name, fontWeight = FontWeight.SemiBold)
            Text(p.address, style = MaterialTheme.typography.bodySmall)
        }
        Text(if (p.pttMode) "PTT" else "Open mic", style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun OutputSection() {
    val c = IntercomController
    val route by c.route.collectAsStateWithLifecycle()
    val routes by c.availableRoutes.collectAsStateWithLifecycle()
    val active by c.activeOutput.collectAsStateWithLifecycle()
    val running by c.running.collectAsStateWithLifecycle()
    val volume by c.volume.collectAsStateWithLifecycle()
    Text("Audio output", style = MaterialTheme.typography.titleMedium)
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        routes.forEach { r ->
            FilterChip(selected = route == r, onClick = { c.route.value = r }, label = { Text(r.label) })
        }
    }
    if (running && active.isNotEmpty()) Text("Now using: $active", style = MaterialTheme.typography.bodySmall)
    Text("Intercom volume", style = MaterialTheme.typography.bodySmall)
    Slider(value = volume, onValueChange = { c.volume.value = it }, valueRange = 0f..2f)
}

@Composable
private fun ManualPeersSection() {
    val c = IntercomController
    val manual by c.manualPeers.collectAsStateWithLifecycle()
    var ip by remember { mutableStateOf("") }
    Text("Add a phone by IP (if it isn't found)", style = MaterialTheme.typography.titleMedium)
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = ip, onValueChange = { ip = it.filter { ch -> ch.isDigit() || ch == '.' }.take(15) },
            label = { Text("e.g. 192.168.43.12") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Button(
            onClick = { c.manualPeers.value = manual + ip.trim(); ip = "" },
            enabled = IPV4.matches(ip.trim()),
        ) { Text("Add") }
    }
    manual.forEach { addr ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(addr, modifier = Modifier.weight(1f))
            TextButton(onClick = { c.manualPeers.value = manual - addr }) { Text("Remove") }
        }
    }
}

@Composable
private fun OptionsSection() {
    val c = IntercomController
    val volKeys by c.volumeKeyPtt.collectAsStateWithLifecycle()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Volume keys push-to-talk")
            Text("Hold a volume key to talk while this screen is open.", style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = volKeys, onCheckedChange = { c.volumeKeyPtt.value = it })
    }
    Text(
        "Headset button: in push-to-talk mode one press starts talking and the next press stops; " +
            "in open-mic mode it mutes and unmutes. Some Bluetooth headsets treat the button as a call " +
            "button while the intercom is on, and then it may not reach the app.",
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun Dot(color: Color) {
    Box(Modifier.size(12.dp).clip(CircleShape).background(color))
}

private val IPV4 = Regex("""^((25[0-5]|2[0-4]\d|1?\d?\d)\.){3}(25[0-5]|2[0-4]\d|1?\d?\d)$""")
