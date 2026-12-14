package com.portaloneagency.portaldrop

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File
import com.portaloneagency.portaldrop.automation.ScreenshotJobService
import com.portaloneagency.portaldrop.billing.ProBillingManager
import com.portaloneagency.portaldrop.core.ActivityEntry
import com.portaloneagency.portaldrop.core.HandoffKind
import com.portaloneagency.portaldrop.core.PairedMac
import com.portaloneagency.portaldrop.core.PairedMacStore
import com.portaloneagency.portaldrop.core.TargetMode
import com.portaloneagency.portaldrop.transport.DefaultTransportAdapter
import com.portaloneagency.portaldrop.transport.HandoffSender
import com.portaloneagency.portaldrop.transport.ImageCompressor
import com.portaloneagency.portaldrop.transport.LocalMacDiscovery
import com.portaloneagency.portaldrop.ui.HomeScreen
import com.portaloneagency.portaldrop.ui.ProUpgradeSheet
import com.portaloneagency.portaldrop.ui.QrScannerScreen
import com.portaloneagency.portaldrop.ui.theme.PortalDropTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.UUID

class MainActivity : ComponentActivity() {
    private lateinit var store: PairedMacStore
    private lateinit var discovery: LocalMacDiscovery
    private lateinit var billingManager: ProBillingManager
    private val recent = mutableStateListOf<ActivityEntry>()
    private var showQrScanner by mutableStateOf(false)
    private var showProSheet by mutableStateOf(false)
    private var proSheetReason by mutableStateOf<String?>(null)
    private var statusMessage by mutableStateOf<String?>(null)
    private var autoScreenshotsState by mutableStateOf(false)
    private var screenshotObserver: ContentObserver? = null

    private val cameraPermLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) showQrScanner = true else statusMessage = "Camera permission is needed to scan Mac QR codes."
    }

    private val mediaPermLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            store.autoSendScreenshots = true
            autoScreenshotsState = true
            ScreenshotJobService.schedule(applicationContext)
            registerScreenshotObserver()
            statusMessage = "Auto-Send Screenshots enabled ✓"
        } else {
            store.autoSendScreenshots = false
            autoScreenshotsState = false
            statusMessage = "Choose 'Allow all' for Photos permission to enable Auto-Send Screenshots."
        }
    }

    private var pendingSnapFile: File? = null

    private val quickSnapLauncher = registerForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        val file = pendingSnapFile
        pendingSnapFile = null
        if (!saved || file == null || !file.exists()) {
            file?.delete()
            return@registerForActivityResult
        }
        val raw = file.readBytes()
        file.delete()
        sendPayload(HandoffKind.PHOTO, raw, "QuickSnap.jpg", "Quick-Snap Photo")
    }

    private fun launchQuickSnap() {
        val dir = File(cacheDir, "quicksnap").apply { mkdirs() }
        val tempFile = File(dir, "snap_${System.currentTimeMillis()}.jpg")
        pendingSnapFile = tempFile
        val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", tempFile)
        quickSnapLauncher.launch(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        store = PairedMacStore(applicationContext)
        billingManager = ProBillingManager(applicationContext, store) { message ->
            runOnUiThread {
                statusMessage = message
                if (store.isProUnlocked) {
                    showProSheet = false
                }
            }
        }
        billingManager.start()
        recent.addAll(store.listRecent())
        discovery = LocalMacDiscovery(applicationContext)
        discovery.start()

        autoScreenshotsState = store.autoSendScreenshots
        if (store.isProUnlocked && store.autoSendScreenshots && hasMediaPermission()) {
            ScreenshotJobService.schedule(applicationContext)
            registerScreenshotObserver()
        }

        setContent {
            PortalDropTheme {
                val snackbarHostState = remember { SnackbarHostState() }
                val scope = rememberCoroutineScope()
                val isProUnlocked by billingManager.isProUnlocked.collectAsState()
                val proPriceLabel by billingManager.formattedPrice.collectAsState()
                val isBillingBusy by billingManager.isBusy.collectAsState()
                var macs by remember { mutableStateOf(store.listMacs()) }
                var localHashes by remember { mutableStateOf(discovery.discoveredHashes()) }
                var targetMode by remember { mutableStateOf(store.targetMode) }
                var selectedPairId by remember { mutableStateOf(store.selectedPairId) }
                var auto2fa by remember { mutableStateOf(store.autoSend2fa) }
                var has2faPerm by remember { mutableStateOf(hasNotificationListenerPermission()) }

                LaunchedEffect(Unit) {
                    val relayClient = com.portaloneagency.portaldrop.transport.FirebaseRelayClient()
                    while (true) {
                        localHashes = discovery.discoveredHashes()
                        has2faPerm = hasNotificationListenerPermission()
                        val latest = store.listRecent()
                        if (latest.map { it.id } != recent.map { it.id }) {
                            recent.clear()
                            recent.addAll(latest)
                        }
                        // Poll Mac -> Android clipboard/link pushes over E2EE RTDB (Pro Cloud Relay)
                        val currentMacs = store.listMacs()
                        if (store.isProUnlocked && currentMacs.isNotEmpty()) {
                            val incoming = withContext(Dispatchers.IO) {
                                currentMacs.flatMap { m ->
                                    relayClient.pollAndroidInbox(m).map { Pair(m, it) }
                                }
                            }
                            if (incoming.isNotEmpty()) {
                                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                incoming.forEach { (mac, pair) ->
                                    val (kind, text) = pair
                                    cm.setPrimaryClip(android.content.ClipData.newPlainText("PortalDrop", text))
                                    val entry = ActivityEntry(
                                        id = UUID.randomUUID().toString(),
                                        kind = kind,
                                        title = text,
                                        macName = "From ${mac.macName}",
                                        channel = com.portaloneagency.portaldrop.core.TransportChannel.CLOUD_RELAY
                                    )
                                    store.appendRecent(entry)
                                    recent.add(0, entry)
                                    statusMessage = "Copied from ${mac.macName}: ${text.take(40)}"
                                }
                            }
                        }
                        delay(2500)
                    }
                }

                LaunchedEffect(statusMessage) {
                    val msg = statusMessage ?: return@LaunchedEffect
                    snackbarHostState.showSnackbar(msg)
                    statusMessage = null
                }

                if (showQrScanner) {
                    QrScannerScreen(
                        onPaired = { mac ->
                            store.upsertMac(mac)
                            store.selectedPairId = mac.pairId
                            macs = store.listMacs()
                            selectedPairId = mac.pairId
                            showQrScanner = false
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    val sender = HandoffSender(store.deviceId(), DefaultTransportAdapter(discovery))
                                    sender.send(
                                        listOf(mac),
                                        HandoffKind.PING,
                                        Build.MODEL.toByteArray(Charsets.UTF_8),
                                        allowCloudRelay = store.isProUnlocked
                                    )
                                }
                                statusMessage = "Paired with ${mac.macName} ✓"
                            }
                        },
                        onCancel = { showQrScanner = false }
                    )
                } else {
                    HomeScreen(
                        macs = macs,
                        localHashes = localHashes,
                        targetMode = targetMode,
                        selectedPairId = selectedPairId,
                        isProUnlocked = isProUnlocked,
                        proPriceLabel = proPriceLabel,
                        autoScreenshots = autoScreenshotsState && hasMediaPermission(),
                        auto2fa = auto2fa,
                        has2faPermission = has2faPerm,
                        recent = recent,
                        snackbarHostState = snackbarHostState,
                        onSelectAuto = {
                            targetMode = TargetMode.AUTO_LOCAL
                            store.targetMode = TargetMode.AUTO_LOCAL
                        },
                        onSelectMac = { mac ->
                            targetMode = TargetMode.SPECIFIC
                            selectedPairId = mac.pairId
                            store.targetMode = TargetMode.SPECIFIC
                            store.selectedPairId = mac.pairId
                        },
                        onPairMac = {
                            if (!isProUnlocked && macs.isNotEmpty()) {
                                proSheetReason = "Free tier includes 1 computer on local Wi-Fi. Unlock Pro once to pair unlimited Macs and Windows PCs."
                                showProSheet = true
                            } else if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                                showQrScanner = true
                            } else {
                                cameraPermLauncher.launch(Manifest.permission.CAMERA)
                            }
                        },
                        onQuickSnap = {
                            if (macs.isEmpty()) {
                                statusMessage = "Pair a Mac first"
                            } else {
                                launchQuickSnap()
                            }
                        },
                        onSendClipboard = {
                            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val item = cm.primaryClip?.getItemAt(0)
                            val uri = item?.uri
                            val mime = uri?.let { contentResolver.getType(it) }
                            if (uri != null && mime?.startsWith("image/") == true) {
                                val raw = try {
                                    contentResolver.openInputStream(uri)?.use { it.readBytes() }
                                } catch (_: Exception) {
                                    null
                                }
                                if (raw != null && raw.isNotEmpty()) {
                                    sendPayload(HandoffKind.PHOTO, raw, "Clipboard.jpg", "Clipboard Image")
                                } else {
                                    statusMessage = "Could not read image from Android clipboard"
                                }
                            } else {
                                val text = item?.coerceToText(this)?.toString()?.trim()
                                if (text.isNullOrEmpty()) {
                                    statusMessage = "Android clipboard is empty"
                                } else {
                                    val kind = if (text.startsWith("http://") || text.startsWith("https://")) HandoffKind.LINK else HandoffKind.TEXT
                                    sendPayload(kind, text.toByteArray(Charsets.UTF_8), null, text)
                                }
                            }
                        },
                        onToggleScreenshots = { enabled ->
                            if (!isProUnlocked) {
                                proSheetReason = "Unlock PortalDrop Pro once to send every screenshot straight to your computer's clipboard automatically."
                                showProSheet = true
                            } else if (enabled) {
                                if (hasMediaPermission()) {
                                    autoScreenshotsState = true
                                    store.autoSendScreenshots = true
                                    ScreenshotJobService.schedule(applicationContext)
                                    registerScreenshotObserver()
                                } else {
                                    val perm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE
                                    mediaPermLauncher.launch(perm)
                                }
                            } else {
                                autoScreenshotsState = false
                                store.autoSendScreenshots = false
                                ScreenshotJobService.cancel(applicationContext)
                                unregisterScreenshotObserver()
                            }
                        },
                        onToggle2fa = { enabled ->
                            if (!isProUnlocked) {
                                proSheetReason = "Unlock PortalDrop Pro once to hand off 2FA login codes straight to your computer automatically."
                                showProSheet = true
                            } else if (enabled && !hasNotificationListenerPermission()) {
                                store.autoSend2fa = true
                                auto2fa = true
                                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                                statusMessage = "Enable PortalDrop 2FA Handoff in Notification Access"
                            } else {
                                auto2fa = enabled
                                store.autoSend2fa = enabled
                            }
                        },
                        onOpenProUpgrade = { reason ->
                            proSheetReason = reason
                            showProSheet = true
                        }
                    )

                    if (showProSheet && !isProUnlocked) {
                        ProUpgradeSheet(
                            priceLabel = proPriceLabel,
                            isBusy = isBillingBusy,
                            reasonPrompt = proSheetReason,
                            onUnlockClick = { billingManager.launchPurchaseFlow(this) },
                            onRestoreClick = { billingManager.restorePurchases() },
                            onDismiss = {
                                showProSheet = false
                                proSheetReason = null
                            }
                        )
                    }
                }
            }
        }
    }

    private fun sendPayload(kind: HandoffKind, rawBytes: ByteArray, filename: String?, displayTitle: String) {
        val macs = store.listMacs()
        if (macs.isEmpty()) {
            statusMessage = "Pair a Mac first"
            return
        }
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
            val sender = HandoffSender(store.deviceId(), DefaultTransportAdapter(discovery))
            val targets = sender.resolveTargets(macs, store.targetMode, store.selectedPairId)
            val (payloadBytes, mime) = if (kind == HandoffKind.PHOTO || kind == HandoffKind.SCREENSHOT) {
                ImageCompressor.compressForRelay(rawBytes)
            } else {
                Pair(rawBytes, "text/plain")
            }
            val outcomes = sender.send(
                targets = targets,
                kind = kind,
                plaintext = payloadBytes,
                mimeType = mime,
                filename = filename,
                allowCloudRelay = store.isProUnlocked
            )
            withContext(Dispatchers.Main) {
                outcomes.filter { it.success }.forEach { out ->
                    val entry = ActivityEntry(
                        id = UUID.randomUUID().toString(),
                        kind = kind,
                        title = displayTitle,
                        macName = out.mac.macName,
                        channel = out.channel
                    )
                    store.appendRecent(entry)
                    recent.add(0, entry)
                    if (recent.size > 15) recent.removeAt(recent.lastIndex)
                }
                val firstSuccess = outcomes.firstOrNull { it.success }
                if (firstSuccess != null) {
                    statusMessage = "Sent to ${firstSuccess.mac.macName} (${firstSuccess.channel.label}) ✓"
                } else {
                    val error = outcomes.firstOrNull()?.error
                    if (!store.isProUnlocked && error?.contains("Cloud Relay") == true) {
                        proSheetReason = "Your computer isn't on the same local Wi-Fi. Unlock PortalDrop Pro once for E2EE Cloud Relay anywhere."
                        showProSheet = true
                    }
                    statusMessage = error ?: "Send failed: Check connection"
                }
            }
        }
    }

    private fun hasMediaPermission(): Boolean {
        val perm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE
        return ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED
    }

    private fun hasNotificationListenerPermission(): Boolean {
        return NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)
    }

    override fun onResume() {
        super.onResume()
        billingManager.refreshEntitlements()
    }

    private fun registerScreenshotObserver() {
        if (screenshotObserver != null) return
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                if (!store.isProUnlocked || !store.autoSendScreenshots || !hasMediaPermission()) return
                kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                    val uris = if (uri != null) listOf(uri) else emptyList()
                    ScreenshotJobService.processTriggeredUris(applicationContext, uris)
                }
            }
        }
        contentResolver.registerContentObserver(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            true,
            observer
        )
        screenshotObserver = observer
    }

    private fun unregisterScreenshotObserver() {
        screenshotObserver?.let {
            contentResolver.unregisterContentObserver(it)
            screenshotObserver = null
        }
    }

    override fun onDestroy() {
        unregisterScreenshotObserver()
        billingManager.endConnection()
        discovery.stop()
        super.onDestroy()
    }
}
