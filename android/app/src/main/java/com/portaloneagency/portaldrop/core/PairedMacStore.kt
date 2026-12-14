package com.portaloneagency.portaldrop.core

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import java.util.UUID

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
        prefs.edit().putString("paired_macs", arr.toString()).apply()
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
                org.json.JSONObject().apply {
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
