package com.intercom.phone

import com.intercom.phone.net.P2pNames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class P2pNamesTest {
    @Test
    fun networkNameMeetsAndroidRules() {
        for (ch in listOf("crew", "Crew Team 2026!!", "日本語", "a".repeat(24), "  x ")) {
            val n = P2pNames.networkName(ch)
            assertTrue(n, n.startsWith("DIRECT-PI-"))
            assertTrue(n, n.toByteArray().size <= 32)
            assertTrue(n, n.all { it.isLetterOrDigit() || it == '-' })
        }
    }

    @Test
    fun passphraseLength() {
        val p = P2pNames.passphrase("crew")
        assertTrue(p.length in 8..63)
    }

    @Test
    fun sameChannelSameNamesIgnoringCaseAndSpaces() {
        assertEquals(P2pNames.networkName("Crew"), P2pNames.networkName(" crew "))
        assertEquals(P2pNames.passphrase("Crew"), P2pNames.passphrase(" crew "))
    }

    @Test
    fun channelsThatLookAlikeStillDiffer() {
        // Same slug ("crew"), different channels: the hash suffix keeps them apart.
        assertNotEquals(P2pNames.networkName("crew"), P2pNames.networkName("crew!"))
        assertNotEquals(P2pNames.passphrase("crew"), P2pNames.passphrase("crew2"))
    }
}
