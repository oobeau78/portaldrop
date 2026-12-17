package com.portaloneagency.portaldrop.core

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class StoredFirebaseSession(
    val idToken: String,
    val refreshToken: String,
    val localId: String,
    val expiresAtMs: Long
)

class PairedMacStore(context: Context) {
    private val prefs: SharedPreferences = try {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "portaldrop_secure_store",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    } catch (_: Exception) {
        context.getSharedPreferences("portaldrop_fallback_store", Context.MODE_PRIVATE)
    }

    fun deviceId(): String {
        val existing = prefs.getString("device_id", null)
        if (existing != null) return existing
        val fresh = UUID.randomUUID().toString().lowercase()
        prefs.edit().putString("device_id", fresh).apply()
        return fresh
    }

    fun listMacs(): List<PairedMac> {
        val raw = prefs.getString("paired_macs", "[]") ?: "[]"
        val arr = JSONArray(raw)
        val result = mutableListOf<PairedMac>()
        for (i in 0 until arr.length()) {
            PairedMac.fromQrJson(arr.getJSONObject(i).toString())?.let { result.add(it) }
        }
        return result
    }

    fun upsertMac(mac: PairedMac) {
        val current = listMacs().filterNot { it.pairId == mac.pairId || it.macId == mac.macId } + mac
        val arr = JSONArray()
        current.forEach { arr.put(it.toJson()) }
        prefs.edit().putString("paired_macs", arr.toString()).apply()
    }

    fun removeMac(pairId: String) {
        val current = listMacs().filterNot { it.pairId == pairId }
        val arr = JSONArray()
        current.forEach { arr.put(it.toJson()) }
        val editor = prefs.edit().putString("paired_macs", arr.toString())
        if (selectedPairId == pairId) {
            val fallback = current.firstOrNull()?.pairId
            if (fallback != null) {
                editor.putString("selected_pair_id", fallback)
            } else {
                editor.remove("selected_pair_id")
                editor.putString("target_mode", TargetMode.AUTO_LOCAL.name)
            }
        }
        clearRegisteredMemberForPair(pairId)
        editor.apply()
    }

    fun loadFirebaseSession(apiKey: String): StoredFirebaseSession? {
        val key = "fb_session_${CryptoBox.sha256Prefix12(apiKey)}"
        val raw = prefs.getString(key, null) ?: return null
        return try {
            val obj = JSONObject(raw)
            val idToken = obj.getString("idToken")
            val refreshToken = obj.getString("refreshToken")
            val localId = obj.getString("localId")
            val expiresAtMs = obj.getLong("expiresAtMs")
            if (idToken.isBlank() || localId.isBlank()) null
            else StoredFirebaseSession(idToken, refreshToken, localId, expiresAtMs)
        } catch (_: Exception) {
            null
        }
    }

    fun saveFirebaseSession(apiKey: String, session: StoredFirebaseSession?) {
        val key = "fb_session_${CryptoBox.sha256Prefix12(apiKey)}"
        if (session == null) {
            prefs.edit().remove(key).apply()
            return
        }
        val obj = JSONObject().apply {
            put("idToken", session.idToken)
            put("refreshToken", session.refreshToken)
            put("localId", session.localId)
            put("expiresAtMs", session.expiresAtMs)
        }
        prefs.edit().putString(key, obj.toString()).apply()
    }

    fun isMemberRegistered(pairId: String, localId: String): Boolean {
        val set = prefs.getStringSet("registered_memberships", emptySet()) ?: emptySet()
        return set.contains("$pairId:$localId")
    }

    fun markMemberRegistered(pairId: String, localId: String) {
        val current = (prefs.getStringSet("registered_memberships", emptySet()) ?: emptySet()).toMutableSet()
        current.add("$pairId:$localId")
        prefs.edit().putStringSet("registered_memberships", current).apply()
    }

    fun clearRegisteredMemberForPair(pairId: String) {
        val current = (prefs.getStringSet("registered_memberships", emptySet()) ?: emptySet())
            .filterNot { it.startsWith("$pairId:") }
            .toSet()
        prefs.edit().putStringSet("registered_memberships", current).apply()
    }

    var targetMode: TargetMode
        get() = TargetMode.entries.firstOrNull { it.name == prefs.getString("target_mode", TargetMode.AUTO_LOCAL.name) }
            ?: TargetMode.AUTO_LOCAL
        set(value) = prefs.edit().putString("target_mode", value.name).apply()

    var selectedPairId: String?
        get() = prefs.getString("selected_pair_id", null)
        set(value) = prefs.edit().putString("selected_pair_id", value).apply()

    var isProUnlocked: Boolean
        get() = com.portaloneagency.portaldrop.BuildConfig.OPEN_TESTING_UNLOCK_PRO || prefs.getBoolean("pro_unlocked", false)
        set(value) = prefs.edit().putBoolean("pro_unlocked", value).apply()

    var autoSendScreenshots: Boolean
        get() = prefs.getBoolean("auto_screenshots", false)
        set(value) = prefs.edit().putBoolean("auto_screenshots", value).apply()

    var autoSend2fa: Boolean
        get() = prefs.getBoolean("auto_2fa", false)
        set(value) = prefs.edit().putBoolean("auto_2fa", value).apply()

    var hasAcceptedScreenshotDisclosure: Boolean
        get() = prefs.getBoolean("accepted_screenshot_disclosure", false)
        set(value) = prefs.edit().putBoolean("accepted_screenshot_disclosure", value).apply()

    var hasAccepted2faDisclosure: Boolean
        get() = prefs.getBoolean("accepted_2fa_disclosure", false)
        set(value) = prefs.edit().putBoolean("accepted_2fa_disclosure", value).apply()

    var pendingQuickSnapPath: String?
        get() = prefs.getString("pending_quicksnap_path", null)
        set(value) {
            if (value == null) {
                prefs.edit().remove("pending_quicksnap_path").apply()
            } else {
                prefs.edit().putString("pending_quicksnap_path", value).apply()
            }
        }

    fun listRecent(): List<ActivityEntry> {
        val raw = prefs.getString("recent_handoffs", "[]") ?: "[]"
        val arr = JSONArray(raw)
        val out = mutableListOf<ActivityEntry>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(
                ActivityEntry(
                    id = o.optString("id"),
                    kind = HandoffKind.fromWire(o.optString("kind", "text")),
                    title = o.optString("title"),
                    macName = o.optString("macName"),
                    channel = if (o.optString("channel") == TransportChannel.LOCAL_WIFI.name) TransportChannel.LOCAL_WIFI else TransportChannel.CLOUD_RELAY,
                    timestampMs = o.optLong("timestampMs", System.currentTimeMillis())
                )
            )
        }
        return out
    }

    fun appendRecent(entry: ActivityEntry) {
        val updated = (listOf(entry) + listRecent()).take(15)
        val arr = JSONArray()
        updated.forEach { e ->
            arr.put(
                JSONObject().apply {
                    put("id", e.id)
                    put("kind", e.kind.wireValue)
                    put("title", e.title)
                    put("macName", e.macName)
                    put("channel", e.channel.name)
                    put("timestampMs", e.timestampMs)
                }
            )
        }
        prefs.edit().putString("recent_handoffs", arr.toString()).apply()
    }
}
