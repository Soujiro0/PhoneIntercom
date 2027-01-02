package com.intercom.phone.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.intercom.phone.ConnectionMode
import com.intercom.phone.IntercomController
import com.intercom.phone.PeerInfo
import com.intercom.phone.R
import com.intercom.phone.TalkMode
import com.intercom.phone.audio.AudioMode
import com.intercom.phone.audio.AudioProfile
import com.intercom.phone.net.NearbyHost
import com.intercom.phone.net.NearbyPhase
import com.intercom.phone.net.NearbyRole
import com.intercom.phone.net.WifiDirect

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
        AnimatedContent(
            targetState = running,
            transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) },
            label = "screen",
        ) { isRunning ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 12.dp),
            ) {
                if (isRunning) InUseScreen(actions) else SetupScreen(actions)
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

// =====================================================================================
// Setup
// =====================================================================================

@Composable
private fun ColumnScope.SetupScreen(actions: IntercomActions) {
    val c = IntercomController
    val name by c.name.collectAsStateWithLifecycle()
    val channel by c.channel.collectAsStateWithLifecycle()
    val connection by c.connectionMode.collectAsStateWithLifecycle()
    val status by c.status.collectAsStateWithLifecycle()
    val signals = AppTheme.signals
    val canStart = channel.isNotBlank() && (connection == ConnectionMode.WIFI || actions.nearbySupported)

    Gap(12.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(52.dp).clip(CircleShape).background(signals.live),
    ) {
        Icon(painterResource(R.drawable.ic_headset), contentDescription = null, tint = signals.onLive, modifier = Modifier.size(28.dp))
    }
    Gap(20.dp)
    Text("Intercom", style = MaterialTheme.typography.displayMedium)
    Gap(4.dp)
    Text(
        "Talk hands-free with up to 4 phones nearby.",
        style = MaterialTheme.typography.bodyLarge, color = signals.muted,
    )
    status?.let { Gap(16.dp); ErrorLine(it) }

    Gap(32.dp)
    Field(value = name, onChange = { c.name.value = it.take(24) }, label = "Your name", icon = R.drawable.ic_person)
    Gap(12.dp)
    Field(value = channel, onChange = { c.channel.value = it.take(24) }, label = "Channel", prefix = "#")
    Gap(8.dp)
    Hint("Everyone in the group uses the same channel.")

    Gap(32.dp)
    Label("Connect over")
    Gap(12.dp)
    Segmented(
        options = listOf(
            Seg("Nearby", R.drawable.ic_nearby, enabled = actions.nearbySupported),
            Seg("Same Wi-Fi", R.drawable.ic_wifi),
        ),
        selected = if (connection == ConnectionMode.NEARBY) 0 else 1,
        onSelect = { c.connectionMode.value = if (it == 0) ConnectionMode.NEARBY else ConnectionMode.WIFI },
    )
    Gap(10.dp)
    Hint(
        when {
            connection == ConnectionMode.WIFI -> "Every phone joins the same Wi-Fi, or one phone's hotspot."
            actions.nearbySupported -> "Phone to phone, no router needed. Your mobile data stays free for maps."
            else -> "This phone doesn't support Nearby. Use Same Wi-Fi."
        },
    )

    Gap(32.dp)
    BigButton("Start", enabled = canStart, onClick = actions.start)
    Gap(12.dp)
    Hint(
        if (connection == ConnectionMode.NEARBY) {
            "Joins a phone already on #$channel, or hosts it so others can join you."
        } else {
            "Phones on this Wi-Fi using #$channel connect automatically."
        },
        center = true,
    )

    if (connection == ConnectionMode.NEARBY && actions.nearbySupported) {
        Gap(36.dp)
        NearbyList(actions)
    }

    Gap(28.dp)
    Advanced(running = false)
}

@Composable
private fun NearbyList(actions: IntercomActions) {
    val c = IntercomController
    val permission by c.nearbyPermission.collectAsStateWithLifecycle()
    val visible by c.uiVisible.collectAsStateWithLifecycle()
    val hosts by c.nearbyHosts.collectAsStateWithLifecycle()
    val signals = AppTheme.signals

    // Look for nearby hosts while this screen is showing.
    DisposableEffect(permission, visible) {
        if (permission && visible) WifiDirect.startScan()
        onDispose { WifiDirect.stopScan() }
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Label("Nearby now", Modifier.weight(1f))
        if (permission) {
            PulseDot(signals.waiting, 6.dp)
            Spacer(Modifier.width(6.dp))
            Text("Scanning", style = MaterialTheme.typography.labelMedium, color = signals.muted)
        }
    }
    Gap(8.dp)
    when {
        !permission -> {
            Hint("Allow \"Nearby devices\" to see who's around.")
            Gap(12.dp)
            SmallButton("Allow", onClick = actions.allowNearby)
        }
        hosts.isEmpty() -> Hint("Nobody nearby yet. Press Start, and others can join you.")
        else -> hosts.forEach { h ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .clickable { actions.joinNearby(h) }
                    .padding(vertical = 10.dp),
            ) {
                Avatar(h.hostName, 44.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("#${h.channel}", style = MaterialTheme.typography.titleMedium)
                    Text("Started by ${h.hostName}", style = MaterialTheme.typography.bodySmall, color = signals.muted)
                }
                SmallButton("Join", onClick = { actions.joinNearby(h) })
            }
        }
    }
}

// =====================================================================================
// In use
// =====================================================================================

@Composable
private fun ColumnScope.InUseScreen(actions: IntercomActions) {
    val status by IntercomController.status.collectAsStateWithLifecycle()
    TopBar(actions.leave)
    Gap(28.dp)
    StatusHeadline()
    status?.let { Gap(12.dp); ErrorLine(it) }
    Gap(8.dp)
    TalkingLine()
    TalkButton()
    Gap(20.dp)
    ModeRow()
    Gap(40.dp)
    People()
    Gap(40.dp)
    AudioSection()
    Gap(28.dp)
    Advanced(running = true)
}

@Composable
private fun TopBar(onLeave: () -> Unit) {
    val c = IntercomController
    val channel by c.channel.collectAsStateWithLifecycle()
    val connection by c.connectionMode.collectAsStateWithLifecycle()
    val role by c.nearbyRole.collectAsStateWithLifecycle()
    val signals = AppTheme.signals
    val how = when {
        connection == ConnectionMode.WIFI -> "Same Wi-Fi"
        role == NearbyRole.HOST -> "Nearby · you're hosting"
        else -> "Nearby"
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Column(Modifier.weight(1f)) {
            Text("#$channel", style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(how, style = MaterialTheme.typography.bodySmall, color = signals.muted)
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(CircleShape)
                .background(signals.stopSoft)
                .clickable(role = Role.Button, onClick = onLeave)
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            Icon(painterResource(R.drawable.ic_call_end), contentDescription = null, tint = signals.stop, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Leave", style = MaterialTheme.typography.labelLarge, color = signals.stop)
        }
    }
}

@Composable
private fun StatusHeadline() {
    val c = IntercomController
    val channel by c.channel.collectAsStateWithLifecycle()
    val connection by c.connectionMode.collectAsStateWithLifecycle()
    val role by c.nearbyRole.collectAsStateWithLifecycle()
    val phase by c.nearbyPhase.collectAsStateWithLifecycle()
    val detail by c.nearbyStatus.collectAsStateWithLifecycle()
    val peers by c.peers.collectAsStateWithLifecycle()
    val signals = AppTheme.signals

    val n = peers.size
    val nearby = connection == ConnectionMode.NEARBY && role != NearbyRole.NONE
    data class S(val live: Boolean, val tag: String, val headline: String, val sub: String?)
    val s = when {
        n == 1 -> S(true, "Live", "Connected to ${peers[0].name}", null)
        n > 1 -> S(true, "Live", "Connected to $n phones", null)
        !nearby -> S(false, "Waiting", "Waiting for others", "Phones on this Wi-Fi using #$channel appear here.")
        phase == NearbyPhase.SEARCHING -> S(false, "Searching", "Looking for others…", "If nobody is on #$channel yet, you'll host it.")
        phase == NearbyPhase.STARTING -> S(false, "Starting", "Getting ready…", null)
        phase == NearbyPhase.HOSTING -> S(false, "Hosting", "Waiting for others to join", "Others use #$channel and press Start.")
        phase == NearbyPhase.CONNECTING -> S(false, "Connecting", "Connecting…", null)
        phase == NearbyPhase.CONNECTED -> S(false, "Connecting", "Saying hello…", null)
        else -> S(false, "Starting", "Starting…", null)
    }
    val color = if (s.live) signals.liveText else signals.waiting

    Row(verticalAlignment = Alignment.CenterVertically) {
        if (s.live) Dot(signals.live, 8.dp) else PulseDot(color, 8.dp)
        Spacer(Modifier.width(8.dp))
        Text(s.tag.uppercase(), style = SectionLabel, color = color)
    }
    Gap(6.dp)
    AnimatedContent(targetState = s.headline, label = "headline") {
        Text(it, style = MaterialTheme.typography.displaySmall)
    }
    s.sub?.let { Gap(6.dp); Text(it, style = MaterialTheme.typography.bodyLarge, color = signals.muted) }
    detail?.let { Gap(6.dp); Text(it, style = MaterialTheme.typography.bodySmall, color = signals.muted) }
}

/** "Ana is talking", in yellow, right above the talk button. */
@Composable
private fun TalkingLine() {
    val peers by IntercomController.peers.collectAsStateWithLifecycle()
    val signals = AppTheme.signals
    val talkers = peers.filter { it.talking }.map { it.name }
    val text = when (talkers.size) {
        0 -> null
        1 -> "${talkers[0]} is talking"
        else -> "${talkers.dropLast(1).joinToString(", ")} and ${talkers.last()} are talking"
    }
    var shown by remember { mutableStateOf("") }
    if (text != null) shown = text
    AnimatedVisibility(visible = text != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
        ) {
            SoundBars(signals.liveText)
            Spacer(Modifier.width(12.dp))
            Text(shown, style = MaterialTheme.typography.titleLarge, color = signals.liveText)
        }
    }
}

/** The big round button: mic level and mute in open mic, hold-to-talk in push-to-talk. */
@Composable
private fun TalkButton() {
    val c = IntercomController
    val mode by c.mode.collectAsStateWithLifecycle()
    val muted by c.muted.collectAsStateWithLifecycle()
    val pressed by c.pttPressed.collectAsStateWithLifecycle()
    val sending by c.transmitting.collectAsStateWithLifecycle()
    val level by c.micLevel.collectAsStateWithLifecycle()
    val peers by c.peers.collectAsStateWithLifecycle()
    val volKeys by c.volumeKeyPtt.collectAsStateWithLifecycle()
    val signals = AppTheme.signals
    val onBg = MaterialTheme.colorScheme.onBackground
    val ptt = mode == TalkMode.PTT
    val active = !muted && (if (ptt) pressed else sending)
    // Push-to-talk is "ready" (yellow) until you press; open mic turns yellow only while sending.
    val yellow = !muted && (ptt || sending)

    val fill by animateColorAsState(
        when {
            muted -> signals.stopSoft
            yellow -> signals.live
            else -> signals.control
        },
        label = "fill",
    )
    val iconTint = when {
        muted -> signals.stop
        yellow -> signals.onLive
        else -> signals.liveText
    }
    val shownLevel by animateFloatAsState(if (muted || ptt) 0f else level, tween(90), label = "level")
    val press by animateFloatAsState(if (ptt && pressed) 0.93f else 1f, label = "press")
    val ring by animateColorAsState(if (active) signals.live else onBg, label = "ring")
    val pulse = rememberInfiniteTransition(label = "talkPulse")
    val wave by pulse.animateFloat(0f, 1f, infiniteRepeatable(tween(1300, easing = LinearEasing)), label = "wave")

    val (title, hint) = when {
        muted -> "Muted" to (if (ptt) "Unmute to talk" else "Tap to unmute")
        ptt && pressed -> "Talking…" to "Let go to stop"
        ptt -> "Hold to talk" to when {
            peers.isEmpty() -> "No one connected yet"
            volKeys -> "Or hold a volume key"
            else -> "Press and hold"
        }
        peers.isEmpty() -> "Mic on" to "No one to hear you yet"
        sending -> "Sending your voice" to "Tap to mute"
        else -> "Mic on" to "Just start talking · tap to mute"
    }

    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(272.dp)
                .drawBehind {
                    val base = size.minDimension * 0.33f
                    val room = size.minDimension * 0.5f - base
                    if (shownLevel > 0.01f) {
                        drawCircle(ring.copy(alpha = 0.10f), radius = base + room * (0.3f + 0.7f * shownLevel))
                        drawCircle(ring.copy(alpha = 0.16f), radius = base + room * 0.5f * shownLevel)
                    }
                    if (active) {
                        for (k in 0..1) {
                            val w = (wave + k * 0.5f) % 1f
                            drawCircle(
                                ring.copy(alpha = 0.5f * (1f - w)), radius = base + room * w,
                                style = Stroke(width = 2.dp.toPx()),
                            )
                        }
                    }
                },
        ) {
            val base = Modifier
                .size(180.dp)
                .scale(press)
                .clip(CircleShape)
                .background(fill)
                .semantics { contentDescription = title }
            Box(
                contentAlignment = Alignment.Center,
                modifier = if (ptt) {
                    base.pointerInput(Unit) {
                        detectTapGestures(onPress = {
                            c.pttPressed.value = true
                            try { awaitRelease() } finally { c.pttPressed.value = false }
                        })
                    }
                } else {
                    base.clickable(role = Role.Switch) { c.muted.value = !muted }
                },
            ) {
                if (ptt && !muted) {
                    Text(if (pressed) "TALKING" else "TALK", color = iconTint, fontWeight = FontWeight.Black, fontSize = 30.sp, letterSpacing = 1.sp)
                } else {
                    Icon(
                        painterResource(if (muted) R.drawable.ic_mic_off else R.drawable.ic_mic),
                        contentDescription = null, tint = iconTint, modifier = Modifier.size(68.dp),
                    )
                }
            }
        }
        Text(title, style = MaterialTheme.typography.headlineSmall)
        Gap(2.dp)
        Text(hint, style = MaterialTheme.typography.bodyMedium, color = signals.muted)
    }
}

@Composable
private fun ModeRow() {
    val c = IntercomController
    val mode by c.mode.collectAsStateWithLifecycle()
    val muted by c.muted.collectAsStateWithLifecycle()
    val signals = AppTheme.signals
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Segmented(
            options = listOf(Seg("Open mic"), Seg("Push-to-talk")),
            selected = if (mode == TalkMode.OPEN) 0 else 1,
            onSelect = { c.setMode(if (it == 0) TalkMode.OPEN else TalkMode.PTT) },
            modifier = Modifier.weight(1f),
        )
        // In open mic the big button is the mute switch; in push-to-talk, mute gets its own.
        if (mode == TalkMode.PTT) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(if (muted) signals.stopSoft else signals.control)
                    .clickable(role = Role.Switch) { c.muted.value = !muted }
                    .semantics { contentDescription = if (muted) "Unmute" else "Mute" },
            ) {
                Icon(
                    painterResource(if (muted) R.drawable.ic_mic_off else R.drawable.ic_mic), contentDescription = null,
                    tint = if (muted) signals.stop else MaterialTheme.colorScheme.onBackground,
                )
            }
        }
    }
}

@Composable
private fun People() {
    val peers by IntercomController.peers.collectAsStateWithLifecycle()
    Label(if (peers.isEmpty()) "On the channel" else "On the channel · ${peers.size}")
    Gap(14.dp)
    if (peers.isEmpty()) {
        Hint("Nobody else yet. They'll show up here as they join, with a short tone in your ear.")
        return
    }
    Row(horizontalArrangement = Arrangement.spacedBy(18.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        peers.forEach { PersonChip(it) }
    }
}

@Composable
private fun PersonChip(p: PeerInfo) {
    val signals = AppTheme.signals
    val ring by animateColorAsState(if (p.talking) signals.live else Color.Transparent, label = "ring")
    val grow by animateFloatAsState(if (p.talking) 1.06f else 1f, label = "grow")
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(80.dp)) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(76.dp).scale(grow).border(3.dp, ring, CircleShape).padding(6.dp),
        ) { Avatar(p.name, 64.dp) }
        Gap(6.dp)
        Text(p.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            if (p.talking) "talking" else if (p.pttMode) "push-to-talk" else "open mic",
            style = MaterialTheme.typography.labelMedium,
            color = if (p.talking) signals.liveText else signals.muted,
        )
    }
}

@Composable
private fun AudioSection() {
    val c = IntercomController
    val route by c.route.collectAsStateWithLifecycle()
    val routes by c.availableRoutes.collectAsStateWithLifecycle()
    val output by c.activeOutput.collectAsStateWithLifecycle()
    val mic by c.micSource.collectAsStateWithLifecycle()
    val profile by c.audioProfile.collectAsStateWithLifecycle()
    val audioMode by c.audioMode.collectAsStateWithLifecycle()
    val volume by c.volume.collectAsStateWithLifecycle()
    val duck by c.duckMusic.collectAsStateWithLifecycle()

    Label("Audio")
    Gap(14.dp)
    InfoRow(R.drawable.ic_headset, "You hear on", output.ifBlank { "…" })
    Gap(14.dp)
    InfoRow(R.drawable.ic_mic, "Your voice", mic.ifBlank { "…" })
    val note = when {
        profile == AudioProfile.MEDIA && output.startsWith("Bluetooth") ->
            "Music stays in stereo. Bluetooth headsets only send their mic in call mode (see Advanced), " +
                "so the phone's mic picks up your voice. Keep the phone close."
        profile == AudioProfile.CALL && audioMode == AudioMode.MUSIC ->
            "No headset, so call mode is on to stop echo. Connect a headset for music-friendly audio."
        profile == AudioProfile.CALL -> "Call mode: music plays at call quality while the intercom is on."
        else -> null
    }
    note?.let { Gap(14.dp); Hint(it) }
    if (routes.size > 1) {
        Gap(18.dp)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            routes.forEach { r -> Pill(r.label, selected = route == r, onClick = { c.route.value = r }) }
        }
    }
    Gap(14.dp)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(R.drawable.ic_volume), contentDescription = null, tint = AppTheme.signals.muted, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        AppSlider(volume, { c.volume.value = it }, 0f..2f, "Intercom volume", Modifier.weight(1f))
    }
    if (profile == AudioProfile.MEDIA) {
        Gap(8.dp)
        SwitchRow("Lower music while someone talks", checked = duck, onChange = { c.duckMusic.value = it })
    }
}

// =====================================================================================
// Advanced (collapsed), shared by both screens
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
    val signals = AppTheme.signals
    val turn by animateFloatAsState(if (open) 180f else 0f, tween(200, easing = FastOutSlowInEasing), label = "chev")

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable { open = !open }
            .padding(vertical = 14.dp),
    ) {
        Text("Advanced", style = MaterialTheme.typography.titleMedium, color = signals.muted, modifier = Modifier.weight(1f))
        Icon(
            painterResource(R.drawable.ic_chevron_down), contentDescription = if (open) "Collapse" else "Expand",
            tint = signals.muted, modifier = Modifier.rotate(turn),
        )
    }
    AnimatedVisibility(visible = open, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
        Column {
            Gap(12.dp)
            Label("Audio mode")
            Gap(6.dp)
            OptionRow(
                selected = audioMode == AudioMode.MUSIC, title = "Music-friendly",
                text = "Music keeps full quality. With a Bluetooth headset, your voice comes from the phone's mic.",
                onClick = { c.audioMode.value = AudioMode.MUSIC },
            )
            OptionRow(
                selected = audioMode == AudioMode.CALL, title = "Call mode",
                text = "Uses the Bluetooth headset's mic. Music drops to call quality while the intercom is on.",
                onClick = { c.audioMode.value = AudioMode.CALL },
            )

            if (mode == TalkMode.OPEN) {
                Gap(28.dp)
                Label("Open-mic sensitivity")
                Gap(4.dp)
                AppSlider(sensitivity, { c.sensitivity.value = it }, 0f..1f, "Open-mic sensitivity")
                Row {
                    Text("Less background", style = MaterialTheme.typography.bodySmall, color = signals.muted, modifier = Modifier.weight(1f))
                    Text("Quieter voices", style = MaterialTheme.typography.bodySmall, color = signals.muted)
                }
            }

            Gap(28.dp)
            Label("Controls")
            Gap(6.dp)
            SwitchRow(
                "Volume keys push-to-talk", checked = volKeys, onChange = { c.volumeKeyPtt.value = it },
                text = "Hold a volume key to talk while this screen is open.",
            )
            Gap(10.dp)
            Hint(
                "Headset button: in push-to-talk, one press starts talking and the next stops. " +
                    "Some Bluetooth headsets keep the button for calls or music, and then it won't reach the intercom.",
            )

            Gap(28.dp)
            Label("Add a phone by IP")
            Gap(6.dp)
            Hint("Only needed on Wi-Fi networks that block discovery.")
            Gap(12.dp)
            ManualPeers()
            if (running) {
                Gap(16.dp)
                Hint("This phone: " + ips.ifEmpty { listOf("no network address") }.joinToString(", "))
            }
        }
    }
}

@Composable
private fun ManualPeers() {
    val c = IntercomController
    val manual by c.manualPeers.collectAsStateWithLifecycle()
    var ip by remember { mutableStateOf("") }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Field(
            value = ip, onChange = { ip = it.filter { ch -> ch.isDigit() || ch == '.' }.take(15) },
            label = "e.g. 192.168.43.12", keyboard = KeyboardType.Decimal, modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(10.dp))
        SmallButton("Add", enabled = IPV4.matches(ip.trim()), onClick = { c.manualPeers.value = manual + ip.trim(); ip = "" })
    }
    manual.forEach { addr ->
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            Text(addr, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(
                "Remove", style = MaterialTheme.typography.labelLarge, color = AppTheme.signals.stop,
                modifier = Modifier.clip(CircleShape).clickable { c.manualPeers.value = manual - addr }.padding(8.dp),
            )
        }
    }
}

// =====================================================================================
// Building blocks. No outlines: space separates sections, only tappable things get a fill.
// =====================================================================================

@Composable
private fun Gap(h: Dp) = Spacer(Modifier.height(h))

@Composable
private fun Label(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), style = SectionLabel, color = AppTheme.signals.muted, modifier = modifier)
}

@Composable
private fun Hint(text: String, center: Boolean = false) {
    Text(
        text, style = MaterialTheme.typography.bodyMedium, color = AppTheme.signals.muted,
        textAlign = if (center) TextAlign.Center else TextAlign.Start,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ErrorLine(text: String) {
    val signals = AppTheme.signals
    Text(
        text, style = MaterialTheme.typography.bodyMedium, color = signals.stop,
        modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).background(signals.stopSoft).padding(14.dp),
    )
}

@Composable
private fun Field(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    @DrawableRes icon: Int? = null,
    prefix: String? = null,
    keyboard: KeyboardType = KeyboardType.Text,
) {
    val signals = AppTheme.signals
    val clear = Color.Transparent
    TextField(
        value = value, onValueChange = onChange, singleLine = true, modifier = modifier,
        label = { Text(label) },
        leadingIcon = when {
            icon != null -> { { Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(22.dp)) } }
            prefix != null -> { { Text(prefix, style = MaterialTheme.typography.titleLarge, color = signals.liveText) } }
            else -> null
        },
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        textStyle = MaterialTheme.typography.bodyLarge,
        shape = MaterialTheme.shapes.medium,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = signals.control,
            unfocusedContainerColor = signals.control,
            disabledContainerColor = signals.control,
            focusedIndicatorColor = clear,
            unfocusedIndicatorColor = clear,
            disabledIndicatorColor = clear,
            focusedLabelColor = signals.liveText,
            unfocusedLabelColor = signals.muted,
            focusedLeadingIconColor = signals.muted,
            unfocusedLeadingIconColor = signals.muted,
            cursorColor = signals.liveText,
        ),
    )
}

@Composable
private fun BigButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    val signals = AppTheme.signals
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
            .height(68.dp)
            .alpha(if (enabled) 1f else 0.35f)
            .clip(CircleShape)
            .background(signals.live)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
    ) {
        Text(text, color = signals.onLive, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp)
    }
}

@Composable
private fun SmallButton(text: String, onClick: () -> Unit, enabled: Boolean = true) {
    val signals = AppTheme.signals
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .height(44.dp)
            .alpha(if (enabled) 1f else 0.35f)
            .clip(CircleShape)
            .background(signals.live)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = signals.onLive)
    }
}

private class Seg(val label: String, @DrawableRes val icon: Int? = null, val enabled: Boolean = true)

@Composable
private fun Segmented(options: List<Seg>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val signals = AppTheme.signals
    val onBg = MaterialTheme.colorScheme.onBackground
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(CircleShape)
            .background(signals.control)
            .padding(4.dp),
    ) {
        options.forEachIndexed { i, o ->
            val on = i == selected
            val bg by animateColorAsState(if (on) signals.controlHigh else Color.Transparent, label = "seg")
            val fg = when {
                !o.enabled -> signals.muted.copy(alpha = 0.5f)
                on -> onBg
                else -> signals.muted
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .clip(CircleShape)
                    .background(bg)
                    .clickable(enabled = o.enabled, role = Role.Tab) { onSelect(i) },
            ) {
                o.icon?.let {
                    Icon(painterResource(it), contentDescription = null, tint = if (on && o.enabled) signals.liveText else fg, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                }
                Text(o.label, style = MaterialTheme.typography.labelLarge, color = fg)
            }
        }
    }
}

@Composable
private fun Pill(text: String, selected: Boolean, onClick: () -> Unit) {
    val signals = AppTheme.signals
    val bg by animateColorAsState(if (selected) signals.live else signals.control, label = "pill")
    Text(
        text, style = MaterialTheme.typography.labelLarge,
        color = if (selected) signals.onLive else MaterialTheme.colorScheme.onBackground,
        modifier = Modifier
            .clip(CircleShape)
            .background(bg)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 11.dp),
    )
}

@Composable
private fun AppSlider(
    value: Float,
    onChange: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float>,
    description: String,
    modifier: Modifier = Modifier,
) {
    val signals = AppTheme.signals
    Slider(
        value = value, onValueChange = onChange, valueRange = range,
        modifier = modifier.semantics { contentDescription = description },
        colors = SliderDefaults.colors(
            thumbColor = signals.live,
            activeTrackColor = signals.live,
            inactiveTrackColor = signals.controlHigh,
            activeTickColor = Color.Transparent,
            inactiveTickColor = Color.Transparent,
        ),
    )
}

@Composable
private fun OptionRow(selected: Boolean, title: String, text: String, onClick: () -> Unit) {
    val signals = AppTheme.signals
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 12.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(if (selected) signals.live else signals.controlHigh),
        ) {
            if (selected) Box(Modifier.size(9.dp).clip(CircleShape).background(signals.onLive))
        }
        Spacer(Modifier.width(16.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodySmall, color = signals.muted)
        }
    }
}

@Composable
private fun InfoRow(@DrawableRes icon: Int, label: String, value: String) {
    val signals = AppTheme.signals
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(22.dp), tint = signals.muted)
        Spacer(Modifier.width(14.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = signals.muted, modifier = Modifier.weight(1f))
        Text(value.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun SwitchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit, text: String? = null) {
    val signals = AppTheme.signals
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 6.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            text?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = signals.muted) }
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedTrackColor = signals.live,
                checkedThumbColor = signals.onLive,
                checkedBorderColor = Color.Transparent,
                uncheckedTrackColor = signals.controlHigh,
                uncheckedThumbColor = signals.muted,
                uncheckedBorderColor = Color.Transparent,
            ),
        )
    }
}

private val AvatarColors = listOf(
    Color(0xFF5E8BF0), Color(0xFFF07A55), Color(0xFFA070E8), Color(0xFF30B8A6),
    Color(0xFFE8629A), Color(0xFF58A6E0), Color(0xFF7DB356), Color(0xFFE09A3C),
)

@Composable
private fun Avatar(name: String, size: Dp) {
    val color = AvatarColors[(name.trim().lowercase().hashCode() and 0x7FFFFFFF) % AvatarColors.size]
    val initials = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.take(2)
        .joinToString("") { it.first().uppercase() }.ifEmpty { "?" }
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(size).clip(CircleShape).background(color)) {
        Text(initials, color = Color.White, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.36f).sp)
    }
}

@Composable
private fun Dot(color: Color, size: Dp) {
    Box(Modifier.size(size).clip(CircleShape).background(color))
}

/** A dot with a ring breathing out of it: "working on it". */
@Composable
private fun PulseDot(color: Color, size: Dp) {
    val t = rememberInfiniteTransition(label = "pulse")
    val p by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1200, easing = LinearEasing)), label = "p")
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(size * 2).drawBehind {
            drawCircle(color.copy(alpha = 0.45f * (1f - p)), radius = this.size.minDimension / 2 * (0.5f + 0.5f * p))
        },
    ) { Dot(color, size) }
}

/** Three bouncing bars, shown next to whoever is talking. */
@Composable
private fun SoundBars(color: Color) {
    val t = rememberInfiniteTransition(label = "bars")
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(20.dp)) {
        listOf(0, 180, 360).forEach { delay ->
            val h by t.animateFloat(
                0.3f, 1f,
                infiniteRepeatable(tween(420, easing = FastOutSlowInEasing), RepeatMode.Reverse, StartOffset(delay)),
                label = "bar$delay",
            )
            Box(Modifier.width(4.dp).height(20.dp * h).clip(CircleShape).background(color))
        }
    }
}

private val IPV4 = Regex("""^((25[0-5]|2[0-4]\d|1?\d?\d)\.){3}(25[0-5]|2[0-4]\d|1?\d?\d)$""")
