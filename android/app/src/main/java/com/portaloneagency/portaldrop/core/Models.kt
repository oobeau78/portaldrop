package com.portaloneagency.portaldrop.core

import org.json.JSONObject
import java.net.URI
import java.util.Base64
import java.util.UUID

enum class HandoffKind(val wireValue: String) {
    SCREENSHOT("screenshot"),
    PHOTO("photo"),
    LINK("link"),
    TEXT("text"),
    OTP("otp"),
    PING("ping"),
    PONG("pong");

    companion object {
        fun fromWire(value: String): HandoffKind =
            entries.firstOrNull { it.wireValue == value } ?: TEXT
    }
}

enum class TransportChannel(val label: String) {
    LOCAL_WIFI("LOCAL"),
    CLOUD_RELAY("RELAY")
}

enum class TargetMode {
    AUTO_LOCAL,
    SPECIFIC,
    ALL
}

data class PairedMac(
    val pairId: String,
    val macId: String,
    val macName: String,
    val pairingKeyB64: String,
    val rtdbUrl: String,
    val firebaseApiKey: String,
    val localHost: String? = null,
    val localPort: Int? = null
) {
    val pairHash: String
        get() = CryptoBox.sha256Prefix12(pairId)

    fun toJson(): JSONObject = JSONObject().apply {
        put("protocolVersion", 1)
        put("pairId", pairId)
        put("macId", macId)
        put("macName", macName)
        put("pairingKeyB64", pairingKeyB64)
        put("rtdbUrl", rtdbUrl)
        put("firebaseApiKey", firebaseApiKey)
        if (!localHost.isNullOrBlank()) put("localHost", localHost)
        if (localPort != null && localPort in 1..65535) put("localPort", localPort)
    }

    companion object {
        fun isValidFirebaseRtdbUrl(url: String): Boolean {
            return try {
                val uri = URI(url.trim())
                val scheme = uri.scheme?.lowercase()
                val host = uri.host?.lowercase() ?: return false
                scheme == "https" && (host.endsWith(".firebaseio.com") || host.endsWith(".firebasedatabase.app"))
            } catch (_: Exception) {
                false
            }
        }

        fun fromQrJson(raw: String): PairedMac? {
            return try {
                val obj = JSONObject(raw)
                val pairId = obj.getString("pairId").trim()
                val macId = obj.getString("macId").trim()
                val macName = obj.getString("macName").trim().ifEmpty { "Computer" }.take(64)
                val key = obj.getString("pairingKeyB64").trim()
                val rtdbUrl = obj.getString("rtdbUrl").trim()
                val apiKey = obj.getString("firebaseApiKey").trim()

                if (pairId.length !in 8..64 || macId.isEmpty() || apiKey.isEmpty()) {
                    return null
                }
                val decodedKey = Base64.getDecoder().decode(key)
                if (decodedKey.size != 32) {
                    return null
                }
                if (!isValidFirebaseRtdbUrl(rtdbUrl)) {
                    return null
                }

                val localHost = obj.optString("localHost", "").trim().takeIf { it.isNotEmpty() }
                val localPort = obj.optInt("localPort", 0).takeIf { it in 1..65535 }

                PairedMac(
                    pairId = pairId,
                    macId = macId,
                    macName = macName,
                    pairingKeyB64 = key,
                    rtdbUrl = rtdbUrl,
                    firebaseApiKey = apiKey,
                    localHost = localHost,
                    localPort = localPort
                )
            } catch (_: Exception) {
                null
            }
        }
    }
}

data class WireEnvelope(
    val protocolVersion: Int = 1,
    val id: String = UUID.randomUUID().toString().lowercase(),
    val kind: HandoffKind,
    val senderId: String,
    val createdAtMs: Long = System.currentTimeMillis(),
    val nonceB64: String,
    val ciphertextB64: String,
    val mimeType: String? = null,
    val filename: String? = null
) {
    fun toJsonString(): String = JSONObject().apply {
        put("protocolVersion", protocolVersion)
        put("id", id)
        put("kind", kind.wireValue)
        put("senderId", senderId)
        put("createdAtMs", createdAtMs)
        put("nonceB64", nonceB64)
        put("ciphertextB64", ciphertextB64)
        if (mimeType != null) put("mimeType", mimeType)
        if (filename != null) put("filename", filename)
    }.toString()
}

data class ActivityEntry(
    val id: String,
    val kind: HandoffKind,
    val title: String,
    val macName: String,
    val channel: TransportChannel,
    val timestampMs: Long = System.currentTimeMillis()
)
