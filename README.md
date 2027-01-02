# Phone Intercom

Turn 2–4 Android phones into an intercom. Each person wears a Bluetooth or wired headset,
and everyone on the same channel hears each other. It needs no internet, no server and no account.
The phones connect in one of two ways:

- **Nearby (Wi-Fi Direct):** phones connect straight to each other with no router. Each phone keeps
  its **own mobile data** for maps and everything else.
- **Same Wi-Fi / hotspot:** every phone joins the same Wi-Fi network or one phone's hotspot.

```
 Phone A ─┐                                 ┌─ BT headset
 Phone B ─┼── Wi-Fi Direct, or same Wi-Fi ─┼─ wired headset
 Phone C ─┘     (UDP mesh, no server)     └─ ...
```

## Features
- **Made for a glance:** black background, one yellow that always means connected or talking, a big round talk button, and no clutter. Follows the phone's light or dark mode.
- **One-tap Start:** joins a phone already on your channel nearby, or hosts if there is none. The app remembers your setup.
- **Music first:** with a headset connected, music keeps full stereo quality and voices play over it. Music is lowered while someone talks (you can turn that off).
- **Open mic (full duplex)** with a voice gate that follows background noise, so silence isn't sent, or **push-to-talk**, chosen per phone.
- **Clear status and sounds:** "Looking for others", "Connected to 2 phones", "Ana is talking", plus short tones in your ear when someone joins or leaves.
- **Headset routing:** Auto picks a Bluetooth headset, then a wired/USB headset, then the speaker. You can also choose the output by hand, and the app switches when a headset connects or disconnects.
- **Works with the screen off:** a foreground service with wake and Wi-Fi locks.
- **Push-to-talk inputs:** the on-screen hold button, a headset button (toggle), or a held volume key while the app is open.
- **Discovery:** Wi-Fi Direct service discovery in Nearby mode, and mDNS plus UDP broadcast on Wi-Fi. Peers also share their peer lists with each other, and you can add a phone by IP address as a last resort.
- **Channels:** several groups can share one Wi-Fi without hearing each other.
- **Notification controls:** Mute, Talk and Leave.

## Install
1. Download `PhoneIntercom-v0.5-debug.apk` from [Releases](../../releases).
2. Open it on the phone and allow "Install unknown apps" when asked. You can also run `adb install -r PhoneIntercom-v0.5-debug.apk`.
3. Requires Android 8.0 (API 26) or newer.

## Use
### Nearby (Wi-Fi Direct): keeps your mobile data for maps
1. Turn Wi-Fi on. You don't need to connect to a network. Connect a headset to each phone.
2. On every phone, open the app, enter a name and the **same channel name**, leave **Nearby** selected, and tap **Start**.
3. The first phone becomes the host, and the others join it. You can also tap a channel in the *Nearby now* list to join it.
4. Allow microphone, nearby devices and Bluetooth access when asked. On Android 12 and older, Location must be on.

If the host leaves, the others search again and one of them takes over as host, usually within 10–30 s. A host
running Android 9 or older has to accept a prompt when each phone joins.

### Same Wi-Fi / hotspot
1. Put every phone on the same Wi-Fi, or turn on a hotspot on one phone and join it from the others.
2. Connect a headset to each phone.
3. Open the app, enter a name and the **same channel name** on every phone, choose **Same Wi-Fi or hotspot**, and tap **Start**.
4. Allow microphone access (and Bluetooth and notifications) when asked.

### Then
5. Pick **Open mic** or **Push-to-talk**. Other phones show up in the list, and a green dot means that person is talking.

### Tips
- **Music and the mic:** in the default *Music-friendly* mode, a Bluetooth headset plays music in stereo, but Android can only use a Bluetooth headset's mic in call mode, so the **phone's mic** picks up your voice. Keep the phone near you, for example in a chest pocket or on a mount. A wired headset uses its own mic. To use the Bluetooth headset's mic, choose **Call mode** under Advanced; music then drops to call quality.
- **Open mic picks up too much, or cuts you off?** Move **Open-mic sensitivity** under Advanced: left sends less background sound, right picks up quieter speech.
- If phones don't find each other, the network may block broadcast (common on guest or corporate Wi-Fi). Use a phone hotspot, or add the other phone's IP under **Advanced → Add a phone by IP address**. Each phone shows its own IP there.
- Some Bluetooth headsets keep their button for calls while the intercom is on, and then the button won't reach the app. Use the on-screen button or a volume key instead.
- Some phones stop background apps aggressively. If the audio stops with the screen off, set battery usage for the app to *Unrestricted*.

## How it works
- 16 kHz mono PCM in 20 ms frames, one UDP datagram per frame (port 47800), sent directly to every peer as a full mesh. That is about 256 kbit/s per stream, which is small on local Wi-Fi.
- Each peer gets its own jitter buffer (60 ms cushion, reordering, loss concealment, and a cap on how much delay can build up). The streams are mixed with soft clipping.
- Two audio profiles. **Media** (a headset is connected, Music-friendly mode): normal audio mode, the plain mic source with software gain, and voice playback as navigation-style audio that ducks music. **Call** (Call mode, or no headset): `MODE_IN_COMMUNICATION` with `VOICE_COMMUNICATION` capture and the platform echo canceller, used to stop speaker echo. The pipeline restarts by itself when a headset connects or disconnects.
- Voice gate: the noise floor is the quietest frame of the last 1.5 s. It opens after 60 ms clearly above that and holds 300 ms between words, and the 60 ms before it opened is sent too.
- Nearby one-tap Start: search for about 7 s for a host on the channel, else host. If two phones host at once, the one that started later gives way and joins the other.

| Path | What it does |
|---|---|
| `net/Packet.kt` | Wire format |
| `net/UdpTransport.kt` | Socket, broadcast addresses |
| `net/Discovery.kt` | mDNS / NSD |
| `net/WifiDirect.kt`, `net/P2pNames.kt` | Nearby mode: host, join, discovery |
| `audio/Capture.kt`, `audio/VoiceGate.kt` | Mic, voice gate, software gain |
| `audio/Cues.kt` | Join and leave tones |
| `audio/JitterBuffer.kt`, `audio/Mixer.kt`, `audio/Playback.kt` | Receive path |
| `audio/AudioRouter.kt` | Headset / speaker routing |
| `IntercomEngine.kt` | Wires it all together |
| `IntercomService.kt` | Foreground service, locks, headset buttons, notification |
| `ui/` | Jetpack Compose screens (`IntercomScreen.kt`) and theme (`Theme.kt`) |

## Build
Requires JDK 17+ and the Android SDK (platform 36).

```
./gradlew testDebugUnitTest
./gradlew assembleDebug      # app/build/outputs/apk/debug/app-debug.apk
```

## Limitations
- Android only. Up to about 4 phones (full mesh).
- Phones must be within Wi-Fi range of each other (Nearby mode) or on the same network. It does not carry audio over the internet.
- Audio is not encrypted. In Nearby mode the Wi-Fi Direct password comes from the channel name, so anyone who knows the channel can join.
- An energy-based voice gate can't tell your voice from loud voices nearby, so in a noisy room use push-to-talk or lower the sensitivity.
- The release APK is debug-signed.
