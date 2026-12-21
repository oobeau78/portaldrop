package com.portaloneagency.portaldrop.share

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import com.portaloneagency.portaldrop.core.HandoffKind
import com.portaloneagency.portaldrop.core.PairedMacStore
import com.portaloneagency.portaldrop.transport.DefaultTransportAdapter
import com.portaloneagency.portaldrop.transport.FirebaseRelayClient
import com.portaloneagency.portaldrop.transport.HandoffSender
import com.portaloneagency.portaldrop.transport.ImageCompressor
import com.portaloneagency.portaldrop.transport.LocalMacDiscovery
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ShareReceiverActivity : Activity() {
    companion object {
        const val MAX_BULK_PHOTOS = 15

        fun formatResultToast(
            totalRequested: Int,
            cappedCount: Int,
            sentCount: Int,
            firstError: String?
        ): String = when {
            cappedCount <= 1 -> when {
                sentCount == 1 -> "Sent to computer ✓"
                !firstError.isNullOrBlank() -> firstError
                else -> "PortalDrop send failed"
            }
            sentCount == cappedCount -> if (totalRequested > cappedCount) {
                "Sent $sentCount of $totalRequested photos (max $MAX_BULK_PHOTOS) ✓"
            } else {
                "Sent $sentCount photos to computer ✓"
            }
            sentCount in 1 until cappedCount -> "Sent $sentCount of $cappedCount photos"
            !firstError.isNullOrBlank() -> firstError
            else -> "PortalDrop send failed"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val incoming = intent ?: run { finish(); return }
        if (incoming.action != Intent.ACTION_SEND && incoming.action != Intent.ACTION_SEND_MULTIPLE) {
            finish()
            return
        }

        val store = PairedMacStore(applicationContext)
        val macs = store.listMacs()
        if (macs.isEmpty()) {
            Toast.makeText(this, "Pair a Mac in PortalDrop first", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        val isBulk = incoming.action == Intent.ACTION_SEND_MULTIPLE
        val isImage = incoming.type?.startsWith("image/") == true || isBulk
        val imageUris: List<Uri> = if (isBulk) {
            @Suppress("DEPRECATION")
            val list: ArrayList<Uri>? = if (Build.VERSION.SDK_INT >= 33) {
                incoming.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                incoming.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
            }
            list?.filterNotNull().orEmpty()
        } else if (isImage) {
            @Suppress("DEPRECATION")
            val uri: Uri? = if (Build.VERSION.SDK_INT >= 33) {
                incoming.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                incoming.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            listOfNotNull(uri)
        } else {
            emptyList()
        }

        val totalRequested = imageUris.size
        val batch = imageUris.take(MAX_BULK_PHOTOS)

        CoroutineScope(Dispatchers.IO).launch {
            val discovery = LocalMacDiscovery(applicationContext)
            discovery.start()
            var sentCount = 0
            var expectedCount = 1
            var errorMsg: String? = null
            try {
                discovery.waitForAnyMatch(macs.map { it.pairHash }.toSet(), maxWaitMs = 2000L)
                val relay = FirebaseRelayClient(store)
                val sender = HandoffSender(store.deviceId(), DefaultTransportAdapter(discovery, relay))
                val targets = sender.resolveTargets(macs, store.targetMode, store.selectedPairId)
                val allowRelay = store.isProUnlocked

                if (isImage && batch.isNotEmpty()) {
                    expectedCount = batch.size
                    if (batch.size > 1) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(
                                applicationContext,
                                "Sending ${batch.size} photos to computer…",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }

                    for ((index, uri) in batch.withIndex()) {
                        try {
                            val raw = contentResolver.openInputStream(uri)?.use { s ->
                                val bytes = s.readBytes()
                                if (bytes.size > 25_000_000) error("Shared image exceeds 25 MB limit")
                                bytes
                            }
                            if (raw == null) {
                                if (errorMsg == null) errorMsg = "Could not read shared photo"
                                continue
                            }
                            val (compressed, mime) = ImageCompressor.compressForRelay(raw)
                            val fallbackName = if (batch.size > 1) "SharedPhoto_${index + 1}.jpg" else "SharedPhoto.jpg"
                            val filename = resolveDisplayName(uri, fallbackName)
                            val outcomes = sender.send(
                                targets,
                                HandoffKind.PHOTO,
                                compressed,
                                mime,
                                filename,
                                allowCloudRelay = allowRelay
                            )
                            if (outcomes.any { it.success }) {
                                sentCount += 1
                            } else if (errorMsg == null) {
                                errorMsg = outcomes.firstOrNull { !it.success }?.error
                            }
                        } catch (e: Exception) {
                            if (errorMsg == null) errorMsg = e.message ?: "PortalDrop send failed"
                        }
                    }
                } else {
                    val text = incoming.getStringExtra(Intent.EXTRA_TEXT)?.trim()
                    if (!text.isNullOrEmpty()) {
                        val kind = if (text.startsWith("http://") || text.startsWith("https://")) HandoffKind.LINK else HandoffKind.TEXT
                        val outcomes = sender.send(targets, kind, text.toByteArray(Charsets.UTF_8), allowCloudRelay = allowRelay)
                        if (outcomes.any { it.success }) {
                            sentCount = 1
                        } else {
                            errorMsg = outcomes.firstOrNull { !it.success }?.error
                        }
                    }
                }
            } catch (e: Exception) {
                if (errorMsg == null) errorMsg = e.message ?: "PortalDrop send failed"
            } finally {
                discovery.stop()
            }
            withContext(Dispatchers.Main) {
                Toast.makeText(
                    applicationContext,
                    formatResultToast(
                        totalRequested = if (isImage && totalRequested > 0) totalRequested else expectedCount,
                        cappedCount = expectedCount,
                        sentCount = sentCount,
                        firstError = errorMsg
                    ),
                    Toast.LENGTH_SHORT
                ).show()
                finish()
            }
        }
    }

    private fun resolveDisplayName(uri: Uri, fallback: String): String {
        return try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = cursor.getString(idx)?.trim()
                        if (!name.isNullOrEmpty()) return name
                    }
                }
            }
            fallback
        } catch (_: Exception) {
            fallback
        }
    }
}
