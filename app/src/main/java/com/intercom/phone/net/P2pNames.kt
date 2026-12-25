package com.intercom.phone.net

/**
 * Wi-Fi Direct group name and password, both derived from the channel name. A phone that knows
 * the channel can join the host's group directly (Android 10+), without discovery or a pairing
 * prompt. They only keep strangers from joining by accident: anyone who knows the channel name
 * can work them out.
 */
object P2pNames {
    /** Android requires "DIRECT-" + two characters; SSIDs are at most 32 bytes. */
    fun networkName(channel: String): String {
        val norm = channel.trim().lowercase()
        val slug = norm.filter { it in 'a'..'z' || it in '0'..'9' }.take(14).ifEmpty { "ch" }
        val tag = hex(Packet.channelHash(norm)).take(4)
        return "DIRECT-PI-$slug-$tag"
    }

    /** WPA2 passphrase, 8..63 characters. */
    fun passphrase(channel: String): String =
        "pi-" + hex(Packet.channelHash("p2p:" + channel.trim().lowercase()))

    private fun hex(v: Int): String = v.toUInt().toString(16).padStart(8, '0')
}
