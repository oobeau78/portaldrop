package com.portaloneagency.portaldrop.share

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import com.portaloneagency.portaldrop.core.HandoffKind
import com.portaloneagency.portaldrop.core.PairedMacStore
import com.portaloneagency.portaldrop.transport.DefaultTransportAdapter
import com.portaloneagency.portaldrop.transport.HandoffSender
import com.portaloneagency.portaldrop.transport.ImageCompressor
import com.portaloneagency.portaldrop.transport.LocalMacDiscovery
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ShareReceiverActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val incoming = intent ?: run { finish(); return }
        if (incoming.action != Intent.ACTION_SEND) {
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

        CoroutineScope(Dispatchers.IO).launch {
            val discovery = LocalMacDiscovery(applicationContext)
            discovery.start()
            discovery.waitForAnyMatch(macs.map { it.pairHash }.toSet(), maxWaitMs = 2000L)
            val sender = HandoffSender(store.deviceId(), DefaultTransportAdapter(discovery))
            val targets = sender.resolveTargets(macs, store.targetMode, store.selectedPairId)

            val allowRelay = store.isProUnlocked
            val outcomes = if (incoming.type?.startsWith("image/") == true) {
                @Suppress("DEPRECATION")
                val uri: Uri? = if (Build.VERSION.SDK_INT >= 33) {
                    incoming.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    incoming.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                val raw = uri?.let { contentResolver.openInputStream(it)?.use { s -> s.readBytes() } }
                if (raw != null) {
                    val (compressed, mime) = ImageCompressor.compressForRelay(raw)
                    sender.send(targets, HandoffKind.PHOTO, compressed, mime, "SharedPhoto.jpg", allowCloudRelay = allowRelay)
                } else emptyList()
            } else {
                val text = incoming.getStringExtra(Intent.EXTRA_TEXT)?.trim()
                if (!text.isNullOrEmpty()) {
                    val kind = if (text.startsWith("http://") || text.startsWith("https://")) HandoffKind.LINK else HandoffKind.TEXT
                    sender.send(targets, kind, text.toByteArray(Charsets.UTF_8), allowCloudRelay = allowRelay)
                } else emptyList()
            }

            val ok = outcomes.any { it.success }
            val errorMsg = outcomes.firstOrNull { !it.success }?.error

            discovery.stop()
            withContext(Dispatchers.Main) {
                Toast.makeText(
                    applicationContext,
                    when {
                        ok -> "Sent to computer ✓"
                        !errorMsg.isNullOrBlank() -> errorMsg
                        else -> "PortalDrop send failed"
                    },
                    Toast.LENGTH_SHORT
                ).show()
                finish()
            }
        }
    }
}
