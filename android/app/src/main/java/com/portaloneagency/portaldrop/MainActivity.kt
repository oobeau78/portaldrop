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
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.portaloneagency.portaldrop.automation.ScreenshotJobService
import com.portaloneagency.portaldrop.billing.ProBillingManager
import com.portaloneagency.portaldrop.core.ActivityEntry
import com.portaloneagency.portaldrop.core.HandoffKind
import com.portaloneagency.portaldrop.core.PairedMac
import com.portaloneagency.portaldrop.core.PairedMacStore
import com.portaloneagency.portaldrop.core.QuickSnapRecovery
import com.portaloneagency.portaldrop.core.TargetMode
import com.portaloneagency.portaldrop.core.TransportChannel
import com.portaloneagency.portaldrop.share.ShareReceiverActivity
import com.portaloneagency.portaldrop.transport.DefaultTransportAdapter
import com.portaloneagency.portaldrop.transport.FirebaseRelayClient
import com.portaloneagency.portaldrop.transport.HandoffSender
import com.portaloneagency.portaldrop.transport.ImageCompressor
import com.portaloneagency.portaldrop.transport.LocalMacDiscovery
import com.portaloneagency.portaldrop.ui.HomeScreen
import com.portaloneagency.portaldrop.ui.ProUpgradeSheet
import com.portaloneagency.portaldrop.ui.QrScannerScreen
import com.portaloneagency.portaldrop.ui.theme.PortalDropTheme
import com.portaloneagency.portaldrop.ui.theme.StudioColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class MainActivity : ComponentActivity() {
    private lateinit var store: PairedMacStore
    private lateinit var discovery: LocalMacDiscovery
    private lateinit var billingManager: ProBillingManager
    private lateinit var relayClient: FirebaseRelayClient
    private val recent = mutableStateListOf<ActivityEntry>()
    private var showQrScanner by mutableStateOf(false)
    private var showProSheet by mutableStateOf(false)
    private var proSheetReason by mutableStateOf<String?>(null)
    private var showScreenshotDisclosure by mutableStateOf(false)
    private var show2faDisclosure by mutableStateOf(false)
    private var showAppSettingsPrompt by mutableStateOf(false)
    private var macPendingUnpair by mutableStateOf<PairedMac?>(null)
    private var statusMessage by mutableStateOf<String?>(null)
    private var autoScreenshotsState by mutableStateOf(false)
    private var screenshotObserver: ContentObserver? = null

    private enum class PendingCameraAction { QR_SCANNER, QUICK_SNAP }

    private var pendingCameraAction: PendingCameraAction? = null

    private val cameraPermLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val action = pendingCameraAction
        pendingCameraAction = null
        if (granted) {
            when (action) {
                PendingCameraAction.QUICK_SNAP -> launchQuickSnap()
                PendingCameraAction.QR_SCANNER, null -> showQrScanner = true
            }
        } else {
            statusMessage = when (action) {
                PendingCameraAction.QUICK_SNAP -> "Camera permission is needed for Quick-Snap Photo."
                PendingCameraAction.QR_SCANNER, null -> "Camera permission is needed to scan pairing QR codes."
            }
        }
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
            val perm = mediaPermissionName()
            if (!ActivityCompat.shouldShowRequestPermissionRationale(this, perm)) {
                showAppSettingsPrompt = true
            } else {
                statusMessage = "Choose 'Allow all' for Photos permission to enable Auto-Send Screenshots."
            }
        }
    }

    private var pendingSnapFile: File? = null

    private val photoPickerLauncher = registerForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(ShareReceiverActivity.MAX_BULK_PHOTOS)
    ) { uris ->
        if (uris.isEmpty()) return@registerForActivityResult
        val macs = store.listMacs()
        if (macs.isEmpty()) {
            statusMessage = "Pair a computer first"
            return@registerForActivityResult
        }
        val batch = uris.take(ShareReceiverActivity.MAX_BULK_PHOTOS)
        statusMessage = if (batch.size > 1) "Sending ${batch.size} photos…" else "Sending photo…"
        lifecycleScope.launch(Dispatchers.IO) {
            var sentCount = 0
            var firstError: String? = null
            try {
                if (discovery.discoveredHashes().isEmpty()) {
                    discovery.waitForAnyMatch(macs.map { it.pairHash }.toSet(), maxWaitMs = 2000L)
                }
                val sender = HandoffSender(store.deviceId(), DefaultTransportAdapter(discovery, relayClient))
                val targets = sender.resolveTargets(macs, store.targetMode, store.selectedPairId)
                val allowRelay = store.isProUnlocked

                for ((index, uri) in batch.withIndex()) {
                    try {
                        val raw = contentResolver.openInputStream(uri)?.use { stream ->
                            val bytes = stream.readBytes()
                            if (bytes.size > 25_000_000) error("Selected image exceeds 25 MB limit")
                            bytes
                        }
                        if (raw == null) {
                            if (firstError == null) firstError = "Could not read selected photo"
                            continue
                        }
                        val (compressed, mime) = ImageCompressor.compressForRelay(raw)
                        val fallbackName = if (batch.size > 1) "Photo_${index + 1}.jpg" else "Photo.jpg"
                        val filename = resolveDisplayName(uri, fallbackName)
                        val outcomes = sender.send(
                            targets = targets,
                            kind = HandoffKind.PHOTO,
                            plaintext = compressed,
                            mimeType = mime,
                            filename = filename,
                            allowCloudRelay = allowRelay
                        )
                        val succeeded = outcomes.filter { it.success }
                        if (succeeded.isNotEmpty()) {
                            sentCount += 1
                            withContext(Dispatchers.Main) {
                                succeeded.forEach { out ->
                                    val entry = ActivityEntry(
                                        id = UUID.randomUUID().toString(),
                                        kind = HandoffKind.PHOTO,
                                        title = filename,
                                        macName = out.mac.macName,
                                        channel = out.channel
                                    )
                                    store.appendRecent(entry)
                                    recent.add(0, entry)
                                    if (recent.size > 15) recent.removeAt(recent.lastIndex)
                                }
                            }
                        } else if (firstError == null) {
                            firstError = outcomes.firstOrNull { !it.success }?.error
                        }
                    } catch (e: Exception) {
                        if (firstError == null) firstError = e.message ?: "Send failed"
                    }
                }
            } catch (e: Exception) {
                if (firstError == null) firstError = e.message ?: "Send failed"
            }

            withContext(Dispatchers.Main) {
                if (sentCount == 0 && !store.isProUnlocked && firstError?.contains("Cloud Relay") == true) {
                    proSheetReason = "Your computer isn't on the same local Wi-Fi. Unlock PortalDrop Pro once for E2EE Cloud Relay anywhere."
                    showProSheet = true
                }
                statusMessage = ShareReceiverActivity.formatResultToast(
                    totalRequested = uris.size,
                    cappedCount = batch.size,
                    sentCount = sentCount,
                    firstError = firstError
                )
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

    private val quickSnapLauncher = registerForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        val file = QuickSnapRecovery.resolveFile(
            inMemory = pendingSnapFile,
            savedInstancePath = null,
            persistedPath = if (::store.isInitialized) store.pendingQuickSnapPath else null
        )
        pendingSnapFile = null
        if (::store.isInitialized) {
            store.pendingQuickSnapPath = null
        }

        if (!saved) {
            file?.delete()
            return@registerForActivityResult
        }
        if (!QuickSnapRecovery.isReadableNonEmptyImage(file) || file == null) {
            file?.delete()
            statusMessage = "Quick-Snap failed: captured photo was empty or missing"
            return@registerForActivityResult
        }
        val macs = store.listMacs()
        if (macs.isEmpty()) {
            file.delete()
            statusMessage = "Pair a computer first"
            return@registerForActivityResult
        }

        statusMessage = "Sending Quick-Snap Photo…"
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val raw = try {
                    file.readBytes()
                } finally {
                    file.delete()
                }
                sendPayloadInternal(macs, HandoffKind.PHOTO, raw, "QuickSnap.jpg", "Quick-Snap Photo")
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    statusMessage = "Quick-Snap failed: ${e.message ?: "unknown error"}"
                }
            }
        }
    }

    private fun launchQuickSnap() {
        val dir = File(cacheDir, "quicksnap").apply { mkdirs() }
        val tempFile = File(dir, "snap_${System.currentTimeMillis()}.jpg")
        try {
            if (!tempFile.exists()) {
                tempFile.createNewFile()
            }
            pendingSnapFile = tempFile
            store.pendingQuickSnapPath = tempFile.absolutePath
            val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", tempFile)
            quickSnapLauncher.launch(uri)
        } catch (e: Exception) {
            pendingSnapFile = null
            store.pendingQuickSnapPath = null
            tempFile.delete()
            statusMessage = "Could not open camera: ${e.message ?: "unknown error"}"
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pendingSnapFile?.absolutePath?.let { outState.putString(KEY_PENDING_SNAP_PATH, it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        store = PairedMacStore(applicationContext)
        relayClient = FirebaseRelayClient(store)
        pendingSnapFile = QuickSnapRecovery.resolveFile(
            inMemory = pendingSnapFile,
            savedInstancePath = savedInstanceState?.getString(KEY_PENDING_SNAP_PATH),
            persistedPath = store.pendingQuickSnapPath
        )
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
                    while (true) {
                        localHashes = discovery.discoveredHashes()
                        has2faPerm = hasNotificationListenerPermission()
                        val latest = store.listRecent()
                        if (latest.map { it.id } != recent.map { it.id }) {
                            recent.clear()
                            recent.addAll(latest)
                        }
                        // Poll Mac/PC -> Android clipboard/link pushes over E2EE RTDB (Pro Cloud Relay)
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
                                        channel = TransportChannel.CLOUD_RELAY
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
                                    val sender = HandoffSender(store.deviceId(), DefaultTransportAdapter(discovery, relayClient))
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
                        onRequestUnpairMac = { mac ->
                            macPendingUnpair = mac
                        },
                        onPairMac = {
                            if (!isProUnlocked && macs.isNotEmpty()) {
                                proSheetReason = "Free tier includes 1 computer on local Wi-Fi (tap × on your paired computer to switch, or unlock Pro once for unlimited Macs and Windows PCs)."
                                showProSheet = true
                            } else if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                                showQrScanner = true
                            } else {
                                pendingCameraAction = PendingCameraAction.QR_SCANNER
                                cameraPermLauncher.launch(Manifest.permission.CAMERA)
                            }
                        },
                        onQuickSnap = {
                            if (macs.isEmpty()) {
                                statusMessage = "Pair a computer first"
                            } else if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                                launchQuickSnap()
                            } else {
                                pendingCameraAction = PendingCameraAction.QUICK_SNAP
                                cameraPermLauncher.launch(Manifest.permission.CAMERA)
                            }
                        },
                        onSendClipboard = {
                            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val item = cm.primaryClip?.getItemAt(0)
                            val uri = item?.uri
                            val mime = uri?.let { contentResolver.getType(it) }
                            if (uri != null && mime?.startsWith("image/") == true) {
                                val raw = try {
                                    contentResolver.openInputStream(uri)?.use { stream ->
                                        val bytes = stream.readBytes()
                                        if (bytes.size > 25_000_000) null else bytes
                                    }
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
                        onSendPhotos = {
                            if (macs.isEmpty()) {
                                statusMessage = "Pair a computer first"
                            } else {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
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
                                } else if (!store.hasAcceptedScreenshotDisclosure) {
                                    showScreenshotDisclosure = true
                                } else {
                                    mediaPermLauncher.launch(mediaPermissionName())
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
                                show2faDisclosure = true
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

                    // Prominent Disclosure Dialog for READ_MEDIA_IMAGES (Google Play Photo & Video / User Data Policy)
                    if (showScreenshotDisclosure) {
                        AlertDialog(
                            onDismissRequest = { showScreenshotDisclosure = false },
                            title = { Text("Allow Automatic Screenshot Detection?") },
                            text = {
                                Text(
                                    "To detect newly captured screenshots without manual share taps, PortalDrop requests Photos & Media access (choose \"Allow all\" on the next prompt).\n\n" +
                                        "• PortalDrop only reads newly taken screenshots while this toggle is on.\n" +
                                        "• Every screenshot is encrypted on-device with AES-256-GCM using your private pairing key and sent solely to your paired computer.\n" +
                                        "• Your media is never sold, analyzed for ads, or readable by Portal One Agency."
                                )
                            },
                            confirmButton = {
                                Button(
                                    onClick = {
                                        showScreenshotDisclosure = false
                                        store.hasAcceptedScreenshotDisclosure = true
                                        mediaPermLauncher.launch(mediaPermissionName())
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = StudioColors.StudioTeal,
                                        contentColor = Color.White
                                    )
                                ) {
                                    Text("Continue")
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { showScreenshotDisclosure = false }) {
                                    Text("Not now")
                                }
                            }
                        )
                    }

                    // Prominent Disclosure Dialog for NotificationListenerService (Google Play User Data Policy)
                    if (show2faDisclosure) {
                        AlertDialog(
                            onDismissRequest = { show2faDisclosure = false },
                            title = { Text("Allow Local 2FA Code Detection?") },
                            text = {
                                Text(
                                    "To copy incoming verification codes straight to your paired computer's clipboard, PortalDrop uses Android Notification Access (\"PortalDrop 2FA Handoff\").\n\n" +
                                        "• Incoming notifications are checked locally on your phone strictly for 4–8 digit login codes.\n" +
                                        "• Only the numeric code is encrypted (AES-256-GCM) and sent to your paired computer.\n" +
                                        "• Full notification bodies, conversations, and non-2FA alerts are never stored or transmitted."
                                )
                            },
                            confirmButton = {
                                Button(
                                    onClick = {
                                        show2faDisclosure = false
                                        store.hasAccepted2faDisclosure = true
                                        store.autoSend2fa = true
                                        auto2fa = true
                                        startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = StudioColors.StudioTeal,
                                        contentColor = Color.White
                                    )
                                ) {
                                    Text("Open Settings")
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { show2faDisclosure = false }) {
                                    Text("Not now")
                                }
                            }
                        )
                    }

                    // Recovery dialog when Android suppresses repeated READ_MEDIA_IMAGES prompts or user chose partial access
                    if (showAppSettingsPrompt) {
                        AlertDialog(
                            onDismissRequest = { showAppSettingsPrompt = false },
                            title = { Text("Full Photos Access Required") },
                            text = {
                                Text("Android background screenshot detection requires \"Allow all\" Photos & videos permission. Open App Settings → Permissions → Photos and videos → select \"Allow all\".")
                            },
                            confirmButton = {
                                Button(
                                    onClick = {
                                        showAppSettingsPrompt = false
                                        val intent = Intent(
                                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                            Uri.fromParts("package", packageName, null)
                                        )
                                        startActivity(intent)
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = StudioColors.StudioTeal,
                                        contentColor = Color.White
                                    )
                                ) {
                                    Text("Open App Settings")
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { showAppSettingsPrompt = false }) {
                                    Text("Cancel")
                                }
                            }
                        )
                    }

                    // Unpair Computer Confirmation Dialog (honors Privacy Policy Section 4 & lets Free users switch computers)
                    macPendingUnpair?.let { targetMac ->
                        AlertDialog(
                            onDismissRequest = { macPendingUnpair = null },
                            title = { Text("Unpair ${targetMac.macName}?") },
                            text = {
                                Text("This permanently deletes the local pairing key for ${targetMac.macName} from your phone and clears any undelivered cloud relay items.")
                            },
                            confirmButton = {
                                Button(
                                    onClick = {
                                        macPendingUnpair = null
                                        store.removeMac(targetMac.pairId)
                                        macs = store.listMacs()
                                        targetMode = store.targetMode
                                        selectedPairId = store.selectedPairId
                                        scope.launch(Dispatchers.IO) {
                                            relayClient.cleanupOnUnpair(targetMac)
                                        }
                                        statusMessage = "Unpaired ${targetMac.macName}"
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = StudioColors.StudioTeal,
                                        contentColor = Color.White
                                    )
                                ) {
                                    Text("Unpair")
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { macPendingUnpair = null }) {
                                    Text("Cancel")
                                }
                            }
                        )
                    }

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
            statusMessage = "Pair a computer first"
            return
        }
        lifecycleScope.launch(Dispatchers.IO) {
            sendPayloadInternal(macs, kind, rawBytes, filename, displayTitle)
        }
    }

    private suspend fun sendPayloadInternal(
        macs: List<PairedMac>,
        kind: HandoffKind,
        rawBytes: ByteArray,
        filename: String?,
        displayTitle: String
    ) {
        try {
            if (discovery.discoveredHashes().isEmpty()) {
                discovery.waitForAnyMatch(macs.map { it.pairHash }.toSet(), maxWaitMs = 2000L)
            }
            val sender = HandoffSender(store.deviceId(), DefaultTransportAdapter(discovery, relayClient))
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
        } catch (e: Exception) {
            withContext(Dispatchers.Main) {
                statusMessage = "Send failed: ${e.message ?: "unknown error"}"
            }
        }
    }

    private fun mediaPermissionName(): String =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE

    private fun hasMediaPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, mediaPermissionName()) == PackageManager.PERMISSION_GRANTED

    private fun hasNotificationListenerPermission(): Boolean {
        return NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)
    }

    override fun onResume() {
        super.onResume()
        billingManager.refreshEntitlements()
        if (store.isProUnlocked && store.autoSendScreenshots && hasMediaPermission()) {
            autoScreenshotsState = true
            ScreenshotJobService.schedule(applicationContext)
            registerScreenshotObserver()
        }
    }

    private fun registerScreenshotObserver() {
        if (screenshotObserver != null) return
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                if (!store.isProUnlocked || !store.autoSendScreenshots || !hasMediaPermission()) return
                lifecycleScope.launch(Dispatchers.IO) {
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

    companion object {
        private const val KEY_PENDING_SNAP_PATH = "pending_snap_path"
    }
}
