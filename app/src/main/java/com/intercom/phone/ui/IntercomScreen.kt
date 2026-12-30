package com.intercom.phone.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.intercom.phone.audio.AudioMode
import com.intercom.phone.audio.AudioProfile
import com.intercom.phone.net.NearbyHost
import com.intercom.phone.net.NearbyPhase
import com.intercom.phone.net.NearbyRole
import com.intercom.phone.net.WifiDirect

private val Green = Color(0xFF43A047)
private val GreenDark = Color(0xFF1B5E20)
private val Red = Color(0xFFE53935)

/** What the screen can ask the activity to do. */
class IntercomActions(
    val start: () -> Unit,
    val joinNearby: (NearbyHost) -> Unit,
    val allowNearby: () -> Unit,
    val leave: () -> Unit,
    val nearbySupported: Boolean,
)

@Composable
fun IntercomScreen(actions: IntercomActions) {
    val running by IntercomController.running.collectAsStateWithLifecycle()
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (running) InUseScreen(actions) else SetupScreen(actions)
        }
    }
}

// =====================================================================================
// Setup: name, channel, how to connect, Start.
// =====================================================================================

@Composable
private fun ColumnScope.SetupScreen(actions: IntercomActions) {
    val c = IntercomController
    val name by c.name.collectAsStateWithLifecycle()
    val channel by c.channel.collectAsStateWithLifecycle()
    val connection by c.connectionMode.collectAsStateWithLifecycle()
    val status by c.status.collectAsStateWithLifecycle()

    Column {
        Text("Phone Intercom", fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text(
            "Talk to nearby phones through your headset.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    status?.let { Text(it, color = Red) }

    OutlinedTextField(
        value = name, onValueChange = { c.name.value = it.take(24) },
        label = { Text("Your name") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = channel, onValueChange = { c.channel.value = it.take(24) },
        label = { Text("Channel") },
        supportingText = { Text("Everyone uses the same channel name.") },
        singleLine = true, modifier = Modifier.fillMaxWidth(),
    )

    Text("How phones connect", style = MaterialTheme.typography.titleMedium)
    ChoiceCard(
        selected = connection == ConnectionMode.NEARBY,
        title = "Nearby",
        text = if (actions.nearbySupported) {
            "Phone to phone. No Wi-Fi network needed, and your mobile data stays free for maps."
        } else {
            "Not supported on this phone."
        },
        enabled = actions.nearbySupported,
        onClick = { c.connectionMode.value = ConnectionMode.NEARBY },
    )
    ChoiceCard(
        selected = connection == ConnectionMode.WIFI,
        title = "Same Wi-Fi or hotspot",
        text = "Every phone joins the same Wi-Fi network, or one phone's hotspot.",
        onClick = { c.connectionMode.value = ConnectionMode.WIFI },
    )

    Button(
        onClick = actions.start,
        enabled = channel.isNotBlank() && (connection == ConnectionMode.WIFI || actions.nearbySupported),
        modifier = Modifier.fillMaxWidth().height(56.dp),
    ) { Text("Start", fontSize = 20.sp) }
    Text(
        if (connection == ConnectionMode.NEARBY) {
            "Joins a phone already on \"$channel\" nearby, or waits for others to join you. " +
                "Wi-Fi must be on, but you don't need to connect to a network."
        } else {
            "Phones on this Wi-Fi using \"$channel\" connect automatically."
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    if (connection == ConnectionMode.NEARBY && actions.nearbySupported) NearbyList(actions)

    Advanced(running = false)
}

@Composable
private fun ChoiceCard(
    selected: Boolean,
    title: String,
    text: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val border = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .border(if (selected) 2.dp else 1.dp, border, RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
    ) {
        RadioButton(selected = selected, onClick = onClick, enabled = enabled)
        Column(Modifier.padding(start = 4.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun NearbyList(actions: IntercomActions) {
    val c = IntercomController
    val permission by c.nearbyPermission.collectAsStateWithLifecycle()
    val visible by c.uiVisible.collectAsStateWithLifecycle()
    val hosts by c.nearbyHosts.collectAsStateWithLifecycle()

    // Look for nearby hosts while this screen is showing.
    DisposableEffect(permission, visible) {
        if (permission && visible) WifiDirect.startScan()
        onDispose { WifiDirect.stopScan() }
    }

    Text("Nearby now", style = MaterialTheme.typography.titleMedium)
    when {
        !permission -> {
            Text(
                "Allow \"Nearby devices\" to see who's around.",
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedButton(onClick = actions.allowNearby) { Text("Allow") }
        }
        hosts.isEmpty() -> Text(
            "Nobody nearby yet. Press Start and others can join you.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    hosts.forEach { h ->
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text("\"${h.channel}\"", fontWeight = FontWeight.SemiBold)
                Text("Started by ${h.hostName}", style = MaterialTheme.typography.bodySmall)
            }
            OutlinedButton(onClick = { actions.joinNearby(h) }) { Text("Join") }
        }
    }
}

// =====================================================================================
// In use: status, who's talking, talk controls, people, audio.
// =====================================================================================

@Composable
private fun ColumnScope.InUseScreen(actions: IntercomActions) {
    val c = IntercomController
    val status by c.status.collectAsStateWithLifecycle()
    StatusCard(actions.leave)
    status?.let { Text(it, color = Red) }
    TalkingBanner()
    TalkCard()
    PeopleCard()
    AudioCard()
    Advanced(running = true)
}

@Composable
private fun StatusCard(onLeave: () -> Unit) {
    val c = IntercomController
    val channel by c.channel.collectAsStateWithLifecycle()
    val connection by c.connectionMode.collectAsStateWithLifecycle()
    val role by c.nearbyRole.collectAsStateWithLifecycle()
    val phase by c.nearbyPhase.collectAsStateWithLifecycle()
    val detail by c.nearbyStatus.collectAsStateWithLifecycle()
    val peers by c.peers.collectAsStateWithLifecycle()

    val n = peers.size
    val connectedText = if (n == 1) "Connected to ${peers[0].name}" else "Connected to $n phones"
    val nearby = connection == ConnectionMode.NEARBY && role != NearbyRole.NONE
    val (headline, sub) = when {
        n > 0 -> connectedText to null
        !nearby -> "Waiting for others" to "Phones on this Wi-Fi using \"$channel\" will appear here."
        phase == NearbyPhase.SEARCHING -> "Looking for others nearby…" to "If nobody is on \"$channel\" yet, you'll host it."
        phase == NearbyPhase.STARTING -> "Getting ready…" to null
        phase == NearbyPhase.HOSTING -> "Waiting for others to join" to "Others press Start with channel \"$channel\"."
        phase == NearbyPhase.CONNECTING -> "Connecting…" to null
        phase == NearbyPhase.CONNECTED -> "Connected, saying hello…" to null
        else -> "Starting…" to null
    }
    val how = if (nearby) {
        if (role == NearbyRole.HOST) "Nearby · you're hosting" else "Nearby"
    } else {
        "Same Wi-Fi"
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = if (n > 0) CardDefaults.cardColors(containerColor = GreenDark) else CardDefaults.cardColors(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(headline, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = onLeave) { Text("Leave", color = Red) }
            }
            Text("Channel \"$channel\" · $how", style = MaterialTheme.typography.bodyMedium)
            sub?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun TalkingBanner() {
    val c = IntercomController
    val peers by c.peers.collectAsStateWithLifecycle()
    val sending by c.transmitting.collectAsStateWithLifecycle()
    val talkers = peers.filter { it.talking }.map { it.name }
    val text = when {
        talkers.isNotEmpty() && sending -> "${talkers.joinToString(", ")} and you are talking"
        talkers.size == 1 -> "${talkers[0]} is talking"
        talkers.size > 1 -> "${talkers.joinToString(", ")} are talking"
        sending -> "You're on air"
        else -> return
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Green)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Dot(Color.White)
        Spacer(Modifier.width(10.dp))
        Text(text, color = Color.White, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun TalkCard() {
    val c = IntercomController
    val mode by c.mode.collectAsStateWithLifecycle()
    val muted by c.muted.collectAsStateWithLifecycle()
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
            Button(
                onClick = { c.muted.value = !muted },
                colors = if (muted) ButtonDefaults.buttonColors(containerColor = Red) else ButtonDefaults.filledTonalButtonColors(),
            ) { Text(if (muted) "Unmute" else "Mute") }
        }
        if (mode == TalkMode.PTT) PttButton(muted) else OpenMicStatus(muted)
    }
}

@Composable
private fun PttButton(muted: Boolean) {
    val c = IntercomController
    val pressed by c.pttPressed.collectAsStateWithLifecycle()
    val peers by c.peers.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(180.dp)
                .clip(CircleShape)
                .background(
                    when {
                        muted -> Color.DarkGray
                        pressed -> Green
                        else -> MaterialTheme.colorScheme.primaryContainer
                    },
                )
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
                    pressed -> "Talking…"
                    else -> "Hold to talk"
                },
                fontSize = 22.sp, fontWeight = FontWeight.Bold,
            )
        }
        if (peers.isEmpty() && !muted) {
            Text(
                "No one connected yet.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
private fun OpenMicStatus(muted: Boolean) {
    val c = IntercomController
    val level by c.micLevel.collectAsStateWithLifecycle()
    val sending by c.transmitting.collectAsStateWithLifecycle()
    val peers by c.peers.collectAsStateWithLifecycle()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Dot(if (sending) Green else Color.Gray)
        Spacer(Modifier.width(8.dp))
        Text(
            when {
                muted -> "Muted. Nobody hears you."
                peers.isEmpty() -> "Mic on. No one to hear you yet."
                sending -> "Sending your voice"
                else -> "Mic on. Just start talking."
            },
        )
    }
    if (!muted) LinearProgressIndicator(progress = { level }, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun PeopleCard() {
    val peers by IntercomController.peers.collectAsStateWithLifecycle()
    if (peers.isEmpty()) return
    SectionCard {
        Text("On the channel", style = MaterialTheme.typography.titleMedium)
        peers.forEach { PeerRow(it) }
    }
}

@Composable
private fun PeerRow(p: PeerInfo) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Dot(if (p.talking) Green else Color.Gray)
        Spacer(Modifier.width(10.dp))
        Text(p.name, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Text(
            if (p.talking) "talking" else if (p.pttMode) "push-to-talk" else "open mic",
            style = MaterialTheme.typography.labelMedium,
            color = if (p.talking) Green else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AudioCard() {
    val c = IntercomController
    val route by c.route.collectAsStateWithLifecycle()
    val routes by c.availableRoutes.collectAsStateWithLifecycle()
    val output by c.activeOutput.collectAsStateWithLifecycle()
    val mic by c.micSource.collectAsStateWithLifecycle()
    val profile by c.audioProfile.collectAsStateWithLifecycle()
    val audioMode by c.audioMode.collectAsStateWithLifecycle()
    val volume by c.volume.collectAsStateWithLifecycle()
    val duck by c.duckMusic.collectAsStateWithLifecycle()
    SectionCard {
        Text("Audio", style = MaterialTheme.typography.titleMedium)
        Text("You hear on: $output")
        Text("Your voice: ${mic.lowercase()}")
        val note = when {
            profile == AudioProfile.MEDIA && output.startsWith("Bluetooth") ->
                "Music stays in stereo. Bluetooth headsets can only send their mic in call mode " +
                    "(see Advanced), so the phone's mic picks up your voice."
            profile == AudioProfile.CALL && audioMode == AudioMode.MUSIC ->
                "No headset connected, so the intercom uses call mode to stop echo. Connect a headset for music-friendly audio."
            profile == AudioProfile.CALL -> "Call mode: music plays at call quality while the intercom is on."
            else -> null
        }
        note?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (routes.size > 1) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                routes.forEach { r ->
                    FilterChip(selected = route == r, onClick = { c.route.value = r }, label = { Text(r.label) })
                }
            }
        }
        Text("Intercom volume", style = MaterialTheme.typography.bodySmall)
        Slider(value = volume, onValueChange = { c.volume.value = it }, valueRange = 0f..2f)
        if (profile == AudioProfile.MEDIA) {
            SwitchRow(
                title = "Lower music while someone talks",
                checked = duck,
                onChange = { c.duckMusic.value = it },
            )
        }
    }
}

// =====================================================================================
// Advanced settings (collapsed by default), shared by both screens.
// =====================================================================================

@Composable
private fun Advanced(running: Boolean) {
    val c = IntercomController
    var open by rememberSaveable { mutableStateOf(false) }
    val audioMode by c.audioMode.collectAsStateWithLifecycle()
    val mode by c.mode.collectAsStateWithLifecycle()
    val sensitivity by c.sensitivity.collectAsStateWithLifecycle()
    val volKeys by c.volumeKeyPtt.collectAsStateWithLifecycle()
    val ips by c.localIps.collectAsStateWithLifecycle()

    HorizontalDivider()
    TextButton(onClick = { open = !open }) { Text(if (open) "Advanced ▾" else "Advanced ▸") }
    if (!open) return

    Text("Audio mode", style = MaterialTheme.typography.titleSmall)
    ChoiceCard(
        selected = audioMode == AudioMode.MUSIC,
        title = "Music-friendly",
        text = "Music keeps full quality. With a Bluetooth headset, your voice comes from the phone's mic.",
        onClick = { c.audioMode.value = AudioMode.MUSIC },
    )
    ChoiceCard(
        selected = audioMode == AudioMode.CALL,
        title = "Call mode",
        text = "Uses the Bluetooth headset's mic. Music drops to call quality while the intercom is on.",
        onClick = { c.audioMode.value = AudioMode.CALL },
    )

    if (mode == TalkMode.OPEN) {
        Text("Open-mic sensitivity", style = MaterialTheme.typography.titleSmall)
        Text(
            "Move right if your voice gets cut off, left if background noise gets sent.",
            style = MaterialTheme.typography.bodySmall,
        )
        Slider(value = sensitivity, onValueChange = { c.sensitivity.value = it })
    }

    SwitchRow(
        title = "Volume keys push-to-talk",
        text = "Hold a volume key to talk while this screen is open.",
        checked = volKeys,
        onChange = { c.volumeKeyPtt.value = it },
    )
    Text(
        "Headset button: in push-to-talk, one press starts talking and the next stops. " +
            "Some Bluetooth headsets keep the button for calls or music, and then it won't reach the intercom.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    ManualPeers()
    if (running) {
        Text(
            "This phone: " + ips.ifEmpty { listOf("no network address") }.joinToString(", "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ManualPeers() {
    val c = IntercomController
    val manual by c.manualPeers.collectAsStateWithLifecycle()
    var ip by remember { mutableStateOf("") }
    Text("Add a phone by IP address", style = MaterialTheme.typography.titleSmall)
    Text(
        "Only needed on Wi-Fi networks that block discovery.",
        style = MaterialTheme.typography.bodySmall,
    )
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

// =====================================================================================
// Small pieces
// =====================================================================================

@Composable
private fun SectionCard(content: @Composable ColumnScope.() -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
private fun SwitchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit, text: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title)
            text?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun Dot(color: Color) {
    Box(Modifier.size(12.dp).clip(CircleShape).background(color))
}

private val IPV4 = Regex("""^((25[0-5]|2[0-4]\d|1?\d?\d)\.){3}(25[0-5]|2[0-4]\d|1?\d?\d)$""")
