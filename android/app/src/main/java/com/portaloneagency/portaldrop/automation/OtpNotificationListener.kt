package com.portaloneagency.portaldrop.automation

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.portaloneagency.portaldrop.core.HandoffKind
import com.portaloneagency.portaldrop.core.PairedMacStore
import com.portaloneagency.portaldrop.transport.DefaultTransportAdapter
import com.portaloneagency.portaldrop.transport.HandoffSender
import com.portaloneagency.portaldrop.transport.LocalMacDiscovery
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class OtpNotificationListener : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var lastCode: String? = null
    private var lastSentMs: Long = 0L

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName) return
        val store = PairedMacStore(applicationContext)
        if (!store.isProUnlocked || !store.autoSend2fa) return

        val extras = sbn.notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()

        val code = OtpExtractor.extract(title, text) ?: return
        val now = System.currentTimeMillis()
        if (code == lastCode && (now - lastSentMs) < 30_000L) return
        lastCode = code
        lastSentMs = now

        scope.launch {
            val macs = store.listMacs()
            if (macs.isEmpty()) return@launch
            val discovery = LocalMacDiscovery(applicationContext)
            discovery.start()
            try {
                discovery.waitForAnyMatch(macs.map { it.pairHash }.toSet(), maxWaitMs = 2000L)
                val relay = com.portaloneagency.portaldrop.transport.FirebaseRelayClient(store)
                val sender = HandoffSender(store.deviceId(), DefaultTransportAdapter(discovery, relay))
                val targets = sender.resolveTargets(macs, store.targetMode, store.selectedPairId)
                val outcomes = sender.send(
                    targets = targets,
                    kind = HandoffKind.OTP,
                    plaintext = code.toByteArray(Charsets.UTF_8)
                )
                outcomes.filter { it.success }.forEach { out ->
                    store.appendRecent(
                        com.portaloneagency.portaldrop.core.ActivityEntry(
                            id = java.util.UUID.randomUUID().toString(),
                            kind = HandoffKind.OTP,
                            title = if (code.length == 6) "${code.take(3)} ${code.takeLast(3)}" else code,
                            macName = out.mac.macName,
                            channel = out.channel
                        )
                    )
                }
            } finally {
                discovery.stop()
            }
        }
    }
}
