package com.portaloneagency.portaldrop.transport

import com.portaloneagency.portaldrop.core.CryptoBox
import com.portaloneagency.portaldrop.core.HandoffKind
import com.portaloneagency.portaldrop.core.PairedMac
import com.portaloneagency.portaldrop.core.TargetMode
import com.portaloneagency.portaldrop.core.TransportChannel
import com.portaloneagency.portaldrop.core.WireEnvelope
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Base64
import java.util.concurrent.TimeUnit

data class SendOutcome(
    val mac: PairedMac,
    val channel: TransportChannel,
    val success: Boolean,
    val error: String? = null
)

interface TransportAdapter {
    fun localEndpointFor(pairHash: String): LocalEndpoint?
    fun postLocal(endpoint: LocalEndpoint, envelope: WireEnvelope): Boolean
    fun pushRelay(mac: PairedMac, envelope: WireEnvelope)
}

class DefaultTransportAdapter(
    private val discovery: LocalMacDiscovery,
    private val relayClient: FirebaseRelayClient = FirebaseRelayClient()
) : TransportAdapter {
    companion object {
        private val localClient = OkHttpClient.Builder()
            .connectTimeout(1500, TimeUnit.MILLISECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .writeTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    override fun localEndpointFor(pairHash: String): LocalEndpoint? = discovery.endpointFor(pairHash)

    override fun postLocal(endpoint: LocalEndpoint, envelope: WireEnvelope): Boolean = try {
        val req = Request.Builder()
            .url("${endpoint.toHttpBaseUrl()}/handoff")
            .post(envelope.toJsonString().toRequestBody(jsonMedia))
            .build()
        localClient.newCall(req).execute().use { it.isSuccessful }
    } catch (_: Exception) {
        false
    }

    override fun pushRelay(mac: PairedMac, envelope: WireEnvelope) {
        relayClient.pushToMacInbox(mac, envelope)
    }
}

class HandoffSender(
    private val deviceId: String,
    private val adapter: TransportAdapter
) {
    fun resolveTargets(
        macs: List<PairedMac>,
        mode: TargetMode,
        selectedPairId: String?
    ): List<PairedMac> {
        if (macs.isEmpty()) return emptyList()
        return when (mode) {
            TargetMode.ALL -> macs
            TargetMode.SPECIFIC -> macs.filter { it.pairId == selectedPairId }.ifEmpty { listOf(macs.first()) }
            TargetMode.AUTO_LOCAL -> {
                val localReachable = macs.filter { adapter.localEndpointFor(it.pairHash) != null }
                if (localReachable.isNotEmpty()) {
                    localReachable
                } else {
                    macs.filter { it.pairId == selectedPairId }.ifEmpty { listOf(macs.first()) }
                }
            }
        }
    }

    fun send(
        targets: List<PairedMac>,
        kind: HandoffKind,
        plaintext: ByteArray,
        mimeType: String? = null,
        filename: String? = null,
        allowCloudRelay: Boolean = true
    ): List<SendOutcome> {
        return targets.map { mac ->
            try {
                val key = Base64.getDecoder().decode(mac.pairingKeyB64)
                val encrypted = CryptoBox.encrypt(plaintext, key)
                val envelope = WireEnvelope(
                    kind = kind,
                    senderId = deviceId,
                    nonceB64 = encrypted.nonceB64,
                    ciphertextB64 = encrypted.ciphertextB64,
                    mimeType = mimeType,
                    filename = filename
                )

                val discoveredLocal = adapter.localEndpointFor(mac.pairHash)
                val fallbackHintLocal = if (discoveredLocal == null && !mac.localHost.isNullOrBlank() && mac.localPort != null) {
                    LocalEndpoint(mac.localHost, mac.localPort, mac.pairHash)
                } else {
                    null
                }

                if (discoveredLocal != null && adapter.postLocal(discoveredLocal, envelope)) {
                    SendOutcome(mac, TransportChannel.LOCAL_WIFI, true)
                } else if (fallbackHintLocal != null && adapter.postLocal(fallbackHintLocal, envelope)) {
                    SendOutcome(mac, TransportChannel.LOCAL_WIFI, true)
                } else if (allowCloudRelay) {
                    adapter.pushRelay(mac, envelope)
                    SendOutcome(mac, TransportChannel.CLOUD_RELAY, true)
                } else {
                    SendOutcome(
                        mac,
                        TransportChannel.LOCAL_WIFI,
                        false,
                        "Not on local Wi-Fi — unlock Pro for Cloud Relay"
                    )
                }
            } catch (e: Exception) {
                SendOutcome(mac, TransportChannel.CLOUD_RELAY, false, e.message)
            }
        }
    }
}
