package com.portaloneagency.portaldrop.transport

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import java.net.Inet4Address
import java.net.InetAddress
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap

data class LocalEndpoint(
    val host: String,
    val port: Int,
    val pairHash: String
) {
    fun toHttpBaseUrl(): String {
        val cleanHost = host.substringBefore('%').trim().removePrefix("[").removeSuffix("]")
        val formattedHost = if (cleanHost.contains(':')) "[$cleanHost]" else cleanHost
        return "http://$formattedHost:$port"
    }
}

class LocalMacDiscovery(context: Context) {
    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val discovered = ConcurrentHashMap<String, LocalEndpoint>()
    private val serviceNameToHash = ConcurrentHashMap<String, String>()
    private var discoveryListener: NsdManager.DiscoveryListener? = null

    private val resolveLock = Any()
    private val resolveQueue = ArrayDeque<NsdServiceInfo>()
    private var isResolving = false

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
                enqueueResolve(serviceInfo)
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                val hash = serviceNameToHash.remove(serviceInfo.serviceName)
                if (hash != null) {
                    discovered.remove(hash)
                }
            }
        }
        discoveryListener = listener
        try {
            nsdManager.discoverServices("_portaldrop._tcp.", NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (_: Exception) {
            discoveryListener = null
        }
    }

    private fun enqueueResolve(serviceInfo: NsdServiceInfo) {
        synchronized(resolveLock) {
            resolveQueue.addLast(serviceInfo)
            if (!isResolving) {
                isResolving = true
                resolveNextLocked()
            }
        }
    }

    private fun resolveNextLocked() {
        val next = resolveQueue.pollFirst()
        if (next == null) {
            isResolving = false
            return
        }
        try {
            @Suppress("DEPRECATION")
            nsdManager.resolveService(next, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                    synchronized(resolveLock) {
                        resolveNextLocked()
                    }
                }

                override fun onServiceResolved(info: NsdServiceInfo) {
                    try {
                        val host = selectBestHostAddress(info)
                        val port = info.port
                        val hashBytes = info.attributes["pairHash"]
                        if (host != null && port > 0 && hashBytes != null) {
                            val pairHash = String(hashBytes, Charsets.UTF_8).trim()
                            if (pairHash.isNotEmpty()) {
                                serviceNameToHash[info.serviceName] = pairHash
                                discovered[pairHash] = LocalEndpoint(host, port, pairHash)
                            }
                        }
                    } finally {
                        synchronized(resolveLock) {
                            resolveNextLocked()
                        }
                    }
                }
            })
        } catch (_: Exception) {
            synchronized(resolveLock) {
                resolveNextLocked()
            }
        }
    }

    private fun selectBestHostAddress(info: NsdServiceInfo): String? {
        if (Build.VERSION.SDK_INT >= 34) {
            val addresses: List<InetAddress> = info.hostAddresses
            val ipv4 = addresses.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
            if (ipv4 != null) return ipv4.hostAddress
            val usableV6 = addresses.firstOrNull { !it.isLoopbackAddress && !it.isLinkLocalAddress }
            if (usableV6 != null) return usableV6.hostAddress?.substringBefore('%')
        }
        @Suppress("DEPRECATION")
        val legacy = info.host ?: return null
        if (legacy.isLoopbackAddress) return null
        // Skip IPv6 link-local addresses containing zone scope when unroutable without sin6_scope_id
        if (legacy !is Inet4Address && legacy.isLinkLocalAddress) return null
        return legacy.hostAddress?.substringBefore('%')
    }

    fun stop() {
        val l = discoveryListener ?: return
        discoveryListener = null
        synchronized(resolveLock) {
            resolveQueue.clear()
            isResolving = false
        }
        try {
            nsdManager.stopServiceDiscovery(l)
        } catch (_: Exception) {}
    }
}
