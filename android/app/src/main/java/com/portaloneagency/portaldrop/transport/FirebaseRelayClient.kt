package com.portaloneagency.portaldrop.transport

import com.portaloneagency.portaldrop.core.PairedMac
import com.portaloneagency.portaldrop.core.WireEnvelope
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class AuthSession(
    val idToken: String,
    val localId: String,
    val expiresAtMs: Long
)

class FirebaseRelayClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()
) {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val sessions = mutableMapOf<String, AuthSession>()

    private fun validSession(apiKey: String): AuthSession {
        val cached = sessions[apiKey]
        if (cached != null && cached.expiresAtMs - System.currentTimeMillis() > 120_000) {
            return cached
        }
        val req = Request.Builder()
            .url("https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=$apiKey")
            .post("{\"returnSecureToken\":true}".toRequestBody(jsonMedia))
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("Firebase anonymous auth failed: ${resp.code}")
            val json = JSONObject(resp.body?.string() ?: "{}")
            val ttlSec = json.optString("expiresIn", "3600").toLongOrNull() ?: 3600L
            val session = AuthSession(
                idToken = json.getString("idToken"),
                localId = json.getString("localId"),
                expiresAtMs = System.currentTimeMillis() + ttlSec * 1000L
            )
            sessions[apiKey] = session
            return session
        }
    }

    fun registerMember(mac: PairedMac) {
        val session = validSession(mac.firebaseApiKey)
        val base = mac.rtdbUrl.trimEnd('/')
        val req = Request.Builder()
            .url("$base/pairs/${mac.pairId}/members/${session.localId}.json?auth=${session.idToken}")
            .put("true".toRequestBody(jsonMedia))
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("Failed to register pair member: ${resp.code}")
        }
    }

    fun pushToMacInbox(mac: PairedMac, envelope: WireEnvelope) {
        registerMember(mac)
        val session = validSession(mac.firebaseApiKey)
        val base = mac.rtdbUrl.trimEnd('/')
        val req = Request.Builder()
            .url("$base/pairs/${mac.pairId}/inbox/mac/${envelope.id}.json?auth=${session.idToken}")
            .put(envelope.toJsonString().toRequestBody(jsonMedia))
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("RTDB relay push failed: ${resp.code}")
        }
    }

    fun pollAndroidInbox(mac: PairedMac): List<Pair<com.portaloneagency.portaldrop.core.HandoffKind, String>> {
        val results = mutableListOf<Pair<com.portaloneagency.portaldrop.core.HandoffKind, String>>()
        try {
            registerMember(mac)
            val session = validSession(mac.firebaseApiKey)
            val base = mac.rtdbUrl.trimEnd('/')
            val req = Request.Builder()
                .url("$base/pairs/${mac.pairId}/inbox/android.json?auth=${session.idToken}")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return results
                val body = resp.body?.string() ?: return results
                if (body == "null" || body.isBlank()) return results
                val root = JSONObject(body)
                val keyBytes = java.util.Base64.getDecoder().decode(mac.pairingKeyB64)
                val keys = root.keys()
                while (keys.hasNext()) {
                    val msgId = keys.next()
                    val obj = root.optJSONObject(msgId) ?: continue
                    val kind = com.portaloneagency.portaldrop.core.HandoffKind.fromWire(obj.optString("kind", "text"))
                    val nonce = obj.optString("nonceB64")
                    val ct = obj.optString("ciphertextB64")
                    try {
                        val plain = com.portaloneagency.portaldrop.core.CryptoBox.decrypt(nonce, ct, keyBytes)
                        results.add(Pair(kind, String(plain, Charsets.UTF_8)))
                    } catch (_: Exception) {}
                    // Delete immediately on receipt
                    val delReq = Request.Builder()
                        .url("$base/pairs/${mac.pairId}/inbox/android/$msgId.json?auth=${session.idToken}")
                        .delete()
                        .build()
                    try { client.newCall(delReq).execute().close() } catch (_: Exception) {}
                }
            }
        } catch (_: Exception) {}
        return results
    }
}
