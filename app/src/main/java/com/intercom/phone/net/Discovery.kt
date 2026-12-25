package com.intercom.phone.net

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Finds other intercom phones in three ways:
 *  1. mDNS / NSD service `_phintercom._udp` (resolved hosts get unicast HELLOs),
 *  2. a broadcast HELLO every 2 s on every interface (works on most hotspots, where mDNS often doesn't),
 *  3. IP addresses the user typed in.
 *
 * A peer becomes known once a HELLO (or audio) from it arrives on our channel.
 */
class Discovery(
    context: Context,
    private val servicePort: Int,
    private val myId: Int,
) {
    private val nsd = context.getSystemService(Context.NSD_SERVICE) as NsdManager

    /** Addresses we should unicast HELLOs to: NSD results and manual entries. */
    val candidates: MutableSet<InetAddress> = ConcurrentHashMap.newKeySet()

    private var registration: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private val resolveQueue = ConcurrentLinkedQueue<NsdServiceInfo>()
    private val resolving = AtomicBoolean(false)

    fun start() {
        try {
            val info = NsdServiceInfo().apply {
                serviceName = "PI-" + Integer.toHexString(myId)
                serviceType = SERVICE_TYPE
                port = servicePort
            }
            val reg = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(info: NsdServiceInfo) {}
                override fun onRegistrationFailed(info: NsdServiceInfo, code: Int) {
                    Log.w(TAG, "NSD register failed: $code")
                }
                override fun onServiceUnregistered(info: NsdServiceInfo) {}
                override fun onUnregistrationFailed(info: NsdServiceInfo, code: Int) {}
            }
            nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, reg)
            registration = reg
        } catch (e: Exception) {
            Log.w(TAG, "NSD register error", e)
        }

        try {
            val dl = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(serviceType: String) {}
                override fun onDiscoveryStopped(serviceType: String) {}
                override fun onStartDiscoveryFailed(serviceType: String, code: Int) {
                    Log.w(TAG, "NSD discovery failed: $code")
                }
                override fun onStopDiscoveryFailed(serviceType: String, code: Int) {}
                override fun onServiceFound(info: NsdServiceInfo) {
                    if (info.serviceName == "PI-" + Integer.toHexString(myId)) return
                    resolveQueue.add(info)
                    resolveNext()
                }
                override fun onServiceLost(info: NsdServiceInfo) {}
            }
            nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, dl)
            discoveryListener = dl
        } catch (e: Exception) {
            Log.w(TAG, "NSD discovery error", e)
        }
    }

    /** Older Android versions allow only one resolve at a time, so resolve them one by one. */
    @Suppress("DEPRECATION")
    private fun resolveNext() {
        if (!resolving.compareAndSet(false, true)) return
        val next = resolveQueue.poll()
        if (next == null) {
            resolving.set(false)
            return
        }
        try {
            nsd.resolveService(next, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, code: Int) {
                    resolving.set(false)
                    resolveNext()
                }

                override fun onServiceResolved(info: NsdServiceInfo) {
                    info.host?.let { candidates.add(it) }
                    resolving.set(false)
                    resolveNext()
                }
            })
        } catch (e: Exception) {
            resolving.set(false)
        }
    }

    fun stop() {
        registration?.let { runCatching { nsd.unregisterService(it) } }
        discoveryListener?.let { runCatching { nsd.stopServiceDiscovery(it) } }
        registration = null
        discoveryListener = null
        candidates.clear()
    }

    companion object {
        private const val TAG = "Discovery"
        const val SERVICE_TYPE = "_phintercom._udp."
    }
}
