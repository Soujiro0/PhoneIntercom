package com.intercom.phone

import com.intercom.phone.net.UdpTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class UdpTransportTest {
    /** Regression: the socket must bind to the port we pass in (v0.1 bound to -1 and crashed). */
    @Test
    fun bindsToGivenPortAndReceivesOwnPacket() {
        val port = 47999
        val latch = CountDownLatch(1)
        var got = ""
        val t = UdpTransport(port) { data, len, _ ->
            got = String(data, 0, len, Charsets.UTF_8)
            latch.countDown()
        }
        t.start()
        try {
            t.send("hello".toByteArray(), InetAddress.getLoopbackAddress())
            assertTrue("packet not received on port $port", latch.await(3, TimeUnit.SECONDS))
            assertEquals("hello", got)
        } finally {
            t.stop()
        }
    }
}
