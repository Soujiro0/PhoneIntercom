# Phone Intercom

Turn 2–4 Android phones into an intercom. Each person wears a Bluetooth or wired headset,
all phones join the same Wi-Fi network (or one phone's hotspot), and everyone on the same
channel hears each other. It needs no internet, no server and no account.

```
 Phone A ─┐                         ┌─ BT headset
 Phone B ─┼── same Wi-Fi / hotspot ─┼─ wired headset
 Phone C ─┘   (UDP mesh, no server) └─ ...
```

## Features
- **Open mic (full duplex)** with a voice gate, so silence isn't sent, or **push-to-talk**, chosen per phone.
- **Headset routing:** Auto picks a Bluetooth headset, then a wired/USB headset, then the speaker. You can also choose the output by hand, and the app switches when a headset connects or disconnects.
- **Works with the screen off:** a foreground service with wake and Wi-Fi locks.
- **Push-to-talk inputs:** the on-screen hold button, a headset button (toggle), or a held volume key while the app is open.
- **Discovery:** mDNS plus UDP broadcast, and you can add a phone by IP address when neither works.
- **Channels:** several groups can share one Wi-Fi without hearing each other.
- **Notification controls:** Mute, Talk and Leave.

## Install
1. Download `PhoneIntercom-v0.1-debug.apk` from [Releases](../../releases).
2. Open it on the phone and allow "Install unknown apps" when asked. You can also run `adb install -r PhoneIntercom-v0.1-debug.apk`.
3. Requires Android 8.0 (API 26) or newer.

## Use
1. Put every phone on the same Wi-Fi, or turn on a hotspot on one phone and join it from the others.
2. Connect a headset to each phone.
3. Open the app, enter a name and the **same channel name** on every phone, and tap **Join channel**.
4. Allow microphone access (and Bluetooth and notifications) when asked.
5. Pick **Open mic** or **Push-to-talk**. Other phones show up in the list, and a green dot means that person is talking.

### Tips
- If phones don't find each other, the network may block broadcast (common on guest or corporate Wi-Fi). Use a phone hotspot, or add the other phone's IP under **Add a phone by IP**. Each phone shows its own IP at the top.
- Some Bluetooth headsets keep their button for calls while the intercom is on, and then the button won't reach the app. Use the on-screen button or a volume key instead.
- Some phones stop background apps aggressively. If the audio stops with the screen off, set battery usage for the app to *Unrestricted*.

## How it works
- 16 kHz mono PCM in 20 ms frames, one UDP datagram per frame (port 47800), sent directly to every peer as a full mesh. That is about 256 kbit/s per stream, which is small on local Wi-Fi.
- Each peer gets its own jitter buffer (60 ms cushion, reordering, loss concealment, and a cap on how much delay can build up). The streams are mixed with soft clipping.
- Capture uses `VOICE_COMMUNICATION` with the platform echo canceller, noise suppressor and automatic gain control.

| Path | What it does |
|---|---|
| `net/Packet.kt` | Wire format |
| `net/UdpTransport.kt` | Socket, broadcast addresses |
| `net/Discovery.kt` | mDNS / NSD |
| `audio/Capture.kt` | Mic + voice gate |
| `audio/JitterBuffer.kt`, `audio/Mixer.kt`, `audio/Playback.kt` | Receive path |
| `audio/AudioRouter.kt` | Headset / speaker routing |
| `IntercomEngine.kt` | Wires it all together |
| `IntercomService.kt` | Foreground service, locks, headset buttons, notification |
| `ui/` | Jetpack Compose screen |

## Build
Requires JDK 17+ and the Android SDK (platform 36).

```
./gradlew testDebugUnitTest
./gradlew assembleDebug      # app/build/outputs/apk/debug/app-debug.apk
```

## Limitations (v0.1)
- Android only. Up to about 4 phones (full mesh).
- Local network only, so it does not work over mobile data or the internet.
- Audio is not encrypted. Anyone on the same Wi-Fi who knows the channel name can listen.
- The release APK is debug-signed.
