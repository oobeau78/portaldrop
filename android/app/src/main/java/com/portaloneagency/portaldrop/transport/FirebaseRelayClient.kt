package com.portaloneagency.portaldrop.transport

import com.portaloneagency.portaldrop.core.CryptoBox
import com.portaloneagency.portaldrop.core.HandoffKind
import com.portaloneagency.portaldrop.core.PairedMac
import com.portaloneagency.portaldrop.core.PairedMacStore
import com.portaloneagency.portaldrop.core.StoredFirebaseSession
import com.portaloneagency.portaldrop.core.WireEnvelope
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class AuthSession(
    val idToken: String,
    val refreshToken: String,
    val localId: String,
    val expiresAtMs: Long
)

class FirebaseRelayClient(
    private val store: PairedMacStore? = null,
    private val client: OkHttpClient = sharedHttpClient
) {
    companion object {
        private val sharedHttpClient: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
        private val memorySessions = ConcurrentHashMap<String, AuthSession>()
        private val memoryMemberships = ConcurrentHashMap.newKeySet<String>()
        private val sessionLocks = ConcurrentHashMap<String, Any>()
    }

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val formMedia = "application/x-www-form-urlencoded".toMediaType()

    private fun validSession(apiKey: String, forceRefresh: Boolean = false): AuthSession {
        val lock = sessionLocks.getOrPut(apiKey) { Any() }
        synchronized(lock) {
            val now = System.currentTimeMillis()
            val mem = memorySessions[apiKey]
            if (!forceRefresh && mem != null && mem.expiresAtMs - now > 120_000L) {
                return mem
            }

            val persisted = store?.loadFirebaseSession(apiKey)?.let {
                AuthSession(it.idToken, it.refreshToken, it.localId, it.expiresAtMs)
            }
            if (!forceRefresh && persisted != null && persisted.expiresAtMs - now > 120_000L) {
                memorySessions[apiKey] = persisted
                return persisted
            }

            val existingRefresh = mem?.refreshToken?.takeIf { it.isNotBlank() }
                ?: persisted?.refreshToken?.takeIf { it.isNotBlank() }

            if (existingRefresh != null) {
                val refreshed = tryRefreshSession(apiKey, existingRefresh)
                if (refreshed != null) {
                    cacheSession(apiKey, refreshed)
                    return refreshed
                }
            }

            val fresh = signUpAnonymous(apiKey)
            cacheSession(apiKey, fresh)
            return fresh
        }
    }

    private fun cacheSession(apiKey: String, session: AuthSession) {
        memorySessions[apiKey] = session
        store?.saveFirebaseSession(
            apiKey,
            StoredFirebaseSession(
                idToken = session.idToken,
                refreshToken = session.refreshToken,
                localId = session.localId,
                expiresAtMs = session.expiresAtMs
            )
        )
    }

    private fun tryRefreshSession(apiKey: String, refreshToken: String): AuthSession? = try {
        val encoded = URLEncoder.encode(refreshToken, "UTF-8")
        val body = "grant_type=refresh_token&refresh_token=$encoded"
        val req = Request.Builder()
            .url("https://securetoken.googleapis.com/v1/token?key=$apiKey")
            .post(body.toRequestBody(formMedia))
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val json = JSONObject(resp.body?.string() ?: "{}")
            val ttlSec = json.optString("expires_in", "3600").toLongOrNull() ?: 3600L
            val idToken = json.optString("id_token")
            val nextRefresh = json.optString("refresh_token", refreshToken)
            val userId = json.optString("user_id")
            if (idToken.isBlank() || userId.isBlank()) return null
            AuthSession(
                idToken = idToken,
                refreshToken = nextRefresh,
                localId = userId,
                expiresAtMs = System.currentTimeMillis() + ttlSec * 1000L
            )
        }
    } catch (_: Exception) {
        null
    }

    private fun signUpAnonymous(apiKey: String): AuthSession {
        val req = Request.Builder()
            .url("https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=$apiKey")
            .post("{\"returnSecureToken\":true}".toRequestBody(jsonMedia))
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("Firebase anonymous auth failed: ${resp.code}")
            val json = JSONObject(resp.body?.string() ?: "{}")
            val ttlSec = json.optString("expiresIn", "3600").toLongOrNull() ?: 3600L
            return AuthSession(
                idToken = json.getString("idToken"),
                refreshToken = json.optString("refreshToken", ""),
                localId = json.getString("localId"),
                expiresAtMs = System.currentTimeMillis() + ttlSec * 1000L
            )
        }
    }

    private fun ensureMemberRegistered(mac: PairedMac, session: AuthSession, force: Boolean = false) {
        val key = "${mac.pairId}:${session.localId}"
        if (!force && (memoryMemberships.contains(key) || store?.isMemberRegistered(mac.pairId, session.localId) == true)) {
            memoryMemberships.add(key)
            return
        }
        val base = mac.rtdbUrl.trimEnd('/')
        val req = Request.Builder()
            .url("$base/pairs/${mac.pairId}/members/${session.localId}.json?auth=${session.idToken}")
            .put("true".toRequestBody(jsonMedia))
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("Failed to register pair member: ${resp.code}")
        }
        memoryMemberships.add(key)
        store?.markMemberRegistered(mac.pairId, session.localId)
    }

    fun pushToMacInbox(mac: PairedMac, envelope: WireEnvelope) {
        var session = validSession(mac.firebaseApiKey)
        ensureMemberRegistered(mac, session)
        val base = mac.rtdbUrl.trimEnd('/')
        val body = envelope.toJsonString().toRequestBody(jsonMedia)
        val req = Request.Builder()
            .url("$base/pairs/${mac.pairId}/inbox/mac/${envelope.id}.json?auth=${session.idToken}")
            .put(body)
            .build()
        client.newCall(req).execute().use { resp ->
            if (resp.code == 401 || resp.code == 403) {
                session = validSession(mac.firebaseApiKey, forceRefresh = true)
                ensureMemberRegistered(mac, session, force = true)
                val retryReq = Request.Builder()
                    .url("$base/pairs/${mac.pairId}/inbox/mac/${envelope.id}.json?auth=${session.idToken}")
                    .put(envelope.toJsonString().toRequestBody(jsonMedia))
                    .build()
                client.newCall(retryReq).execute().use { retryResp ->
                    if (!retryResp.isSuccessful) error("RTDB relay push failed: ${retryResp.code}")
                }
                return
            }
            if (!resp.isSuccessful) error("RTDB relay push failed: ${resp.code}")
        }
    }

    fun pollAndroidInbox(mac: PairedMac): List<Pair<HandoffKind, String>> {
        val results = mutableListOf<Pair<HandoffKind, String>>()
        try {
            var session = validSession(mac.firebaseApiKey)
            ensureMemberRegistered(mac, session)
            val base = mac.rtdbUrl.trimEnd('/')
            val req = Request.Builder()
                .url("$base/pairs/${mac.pairId}/inbox/android.json?auth=${session.idToken}")
                .get()
                .build()
            val bodyString: String? = client.newCall(req).execute().use { resp ->
                if (resp.code == 401 || resp.code == 403) {
                    session = validSession(mac.firebaseApiKey, forceRefresh = true)
                    ensureMemberRegistered(mac, session, force = true)
                    return@use null
                }
                if (!resp.isSuccessful) return results
                resp.body?.string()
            }
            val body = bodyString ?: return results
            if (body == "null" || body.isBlank()) return results
            val root = JSONObject(body)
            val keyBytes = Base64.getDecoder().decode(mac.pairingKeyB64)
            val nowMs = System.currentTimeMillis()
            val keys = root.keys()
            while (keys.hasNext()) {
                val msgId = keys.next()
                val obj = root.optJSONObject(msgId) ?: continue
                val createdAtMs = obj.optLong("createdAtMs", nowMs)
                val isExpired = (nowMs - createdAtMs) > 600_000L
                val kind = HandoffKind.fromWire(obj.optString("kind", "text"))
                val nonce = obj.optString("nonceB64")
                val ct = obj.optString("ciphertextB64")
                if (!isExpired) {
                    try {
                        val plain = CryptoBox.decrypt(nonce, ct, keyBytes)
                        results.add(Pair(kind, String(plain, Charsets.UTF_8)))
                    } catch (_: Exception) {}
                }
                // Delete immediately on receipt (or if expired)
                val delReq = Request.Builder()
                    .url("$base/pairs/${mac.pairId}/inbox/android/$msgId.json?auth=${session.idToken}")
                    .delete()
                    .build()
                try { client.newCall(delReq).execute().close() } catch (_: Exception) {}
            }
        } catch (_: Exception) {}
        return results
    }

    /**
     * Best-effort cleanup when a user unpairs a computer on Android:
     * removes pending relay messages and removes this phone's membership record.
     */
    fun cleanupOnUnpair(mac: PairedMac) {
        try {
            val session = validSession(mac.firebaseApiKey)
            val base = mac.rtdbUrl.trimEnd('/')
            for (inbox in listOf("android", "mac")) {
                val listReq = Request.Builder()
                    .url("$base/pairs/${mac.pairId}/inbox/$inbox.json?shallow=true&auth=${session.idToken}")
                    .get()
                    .build()
                val ids = client.newCall(listReq).execute().use { resp ->
                    if (!resp.isSuccessful) emptyList()
                    else {
                        val raw = resp.body?.string() ?: ""
                        if (raw.isBlank() || raw == "null") emptyList()
                        else JSONObject(raw).keys().asSequence().toList()
                    }
                }
                for (msgId in ids) {
                    val delMsg = Request.Builder()
                        .url("$base/pairs/${mac.pairId}/inbox/$inbox/$msgId.json?auth=${session.idToken}")
                        .delete()
                        .build()
                    try { client.newCall(delMsg).execute().close() } catch (_: Exception) {}
                }
            }
            val delMember = Request.Builder()
                .url("$base/pairs/${mac.pairId}/members/${session.localId}.json?auth=${session.idToken}")
                .delete()
                .build()
            try { client.newCall(delMember).execute().close() } catch (_: Exception) {}
            memoryMemberships.remove("${mac.pairId}:${session.localId}")
        } catch (_: Exception) {}
    }
}
