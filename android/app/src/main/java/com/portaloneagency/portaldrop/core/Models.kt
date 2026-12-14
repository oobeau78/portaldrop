package com.portaloneagency.portaldrop.core

import org.json.JSONObject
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
    val firebaseApiKey: String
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
    }

    companion object {
        fun fromQrJson(raw: String): PairedMac? = try {
            val obj = JSONObject(raw)
            val pairId = obj.getString("pairId")
            val macId = obj.getString("macId")
            val macName = obj.getString("macName")
            val key = obj.getString("pairingKeyB64")
            val rtdbUrl = obj.getString("rtdbUrl")
            val apiKey = obj.getString("firebaseApiKey")
            PairedMac(pairId, macId, macName, key, rtdbUrl, apiKey)
        } catch (_: Exception) {
            null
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
