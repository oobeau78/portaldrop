package com.portaloneagency.portaldrop.transport

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import java.util.concurrent.ConcurrentHashMap

data class LocalEndpoint(
    val host: String,
    val port: Int,
    val pairHash: String
)

class LocalMacDiscovery(context: Context) {
    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val discovered = ConcurrentHashMap<String, LocalEndpoint>()
    private var discoveryListener: NsdManager.DiscoveryListener? = null

    fun endpointFor(pairHash: String): LocalEndpoint? = discovered[pairHash]

    fun discoveredHashes(): Set<String> = discovered.keys.toSet()

    suspend fun waitForAnyMatch(targetHashes: Set<String>, maxWaitMs: Long = 2500L) {
        val deadline = System.currentTimeMillis() + maxWaitMs
        while (System.currentTimeMillis() < deadline) {
            if (targetHashes.any { discovered.containsKey(it) }) return
            kotlinx.coroutines.delay(150)
        }
    }

    fun start() {
        if (discoveryListener != null) return
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                stop()
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                @Suppress("DEPRECATION")
                nsdManager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {}
                    override fun onServiceResolved(info: NsdServiceInfo) {
                        val host = info.host?.hostAddress ?: return
                        val port = info.port
                        val hashBytes = info.attributes["pairHash"] ?: return
                        val pairHash = String(hashBytes, Charsets.UTF_8)
                        discovered[pairHash] = LocalEndpoint(host, port, pairHash)
                    }
                })
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                // Keep cache fresh on next resolve
            }
        }
        discoveryListener = listener
        try {
            nsdManager.discoverServices("_portaldrop._tcp.", NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (_: Exception) {
            discoveryListener = null
        }
    }

    fun stop() {
        val l = discoveryListener ?: return
        discoveryListener = null
        try {
            nsdManager.stopServiceDiscovery(l)
        } catch (_: Exception) {}
    }
}
