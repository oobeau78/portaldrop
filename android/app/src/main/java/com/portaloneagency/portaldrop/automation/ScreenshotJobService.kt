package com.portaloneagency.portaldrop.automation

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import com.portaloneagency.portaldrop.core.HandoffKind
import com.portaloneagency.portaldrop.core.PairedMacStore
import com.portaloneagency.portaldrop.transport.DefaultTransportAdapter
import com.portaloneagency.portaldrop.transport.HandoffSender
import com.portaloneagency.portaldrop.transport.ImageCompressor
import com.portaloneagency.portaldrop.transport.LocalMacDiscovery
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class ScreenshotJobService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters): Boolean {
        val store = PairedMacStore(applicationContext)
        if (!store.isProUnlocked || !store.autoSendScreenshots) {
            jobFinished(params, false)
            return false
        }

        val triggeredUris = params.triggeredContentUris?.toList().orEmpty()
        scope.launch {
            try {
                processTriggeredUris(applicationContext, triggeredUris)
            } finally {
                jobFinished(params, false)
                Handler(Looper.getMainLooper()).post {
                    val refreshed = PairedMacStore(applicationContext)
                    if (refreshed.isProUnlocked && refreshed.autoSendScreenshots) {
                        schedule(applicationContext)
                    }
                }
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true

    companion object {
        private const val JOB_ID = 7042
        private val sharedFilter = ScreenshotFilter()

        fun schedule(context: Context) {
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
            val trigger = JobInfo.TriggerContentUri(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS
            )
            val job = JobInfo.Builder(JOB_ID, ComponentName(context, ScreenshotJobService::class.java))
                .addTriggerContentUri(trigger)
                .setTriggerContentUpdateDelay(300)
                .setTriggerContentMaxDelay(1500)
                .build()
            scheduler.schedule(job)
        }

        fun cancel(context: Context) {
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
            scheduler.cancel(JOB_ID)
        }

        suspend fun processTriggeredUris(context: Context, triggeredUris: List<Uri>) {
            val store = PairedMacStore(context)
            if (!store.isProUnlocked || !store.autoSendScreenshots) return
            val macs = store.listMacs()
            if (macs.isEmpty()) return

            // Collect specific item URIs first; if Android only sent the root collection URI
            // (common on Android 14-16), fall back to querying the newest MediaStore images.
            val itemCandidates = mutableListOf<Pair<Uri, ScreenshotCandidate>>()
            val specificUris = triggeredUris.filter { hasItemId(it) }
            for (uri in specificUris) {
                val candidate = waitForFinishedCandidate(context, uri)
                if (candidate != null) {
                    itemCandidates.add(uri to candidate)
                }
            }

            if (itemCandidates.isEmpty()) {
                itemCandidates.addAll(waitForLatestScreenshots(context))
            }

            val toSend = itemCandidates.filter { (_, candidate) -> sharedFilter.shouldProcess(candidate) }
            if (toSend.isEmpty()) return

            val discovery = LocalMacDiscovery(context)
            discovery.start()
            try {
                discovery.waitForAnyMatch(macs.map { it.pairHash }.toSet(), maxWaitMs = 2500L)
                val relay = com.portaloneagency.portaldrop.transport.FirebaseRelayClient(store)
                val sender = HandoffSender(store.deviceId(), DefaultTransportAdapter(discovery, relay))
                val targets = sender.resolveTargets(macs, store.targetMode, store.selectedPairId)

                for ((uri, candidate) in toSend) {
                    val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: continue
                    val (compressed, mime) = ImageCompressor.compressForRelay(rawBytes)
                    val outcomes = sender.send(
                        targets = targets,
                        kind = HandoffKind.SCREENSHOT,
                        plaintext = compressed,
                        mimeType = mime,
                        filename = candidate.displayName ?: "Screenshot.jpg",
                        allowCloudRelay = store.isProUnlocked
                    )
                    outcomes.filter { it.success }.forEach { out ->
                        store.appendRecent(
                            com.portaloneagency.portaldrop.core.ActivityEntry(
                                id = java.util.UUID.randomUUID().toString(),
                                kind = HandoffKind.SCREENSHOT,
                                title = candidate.displayName ?: "Screenshot",
                                macName = out.mac.macName,
                                channel = out.channel
                            )
                        )
                    }
                }
            } finally {
                discovery.stop()
            }
        }

        private fun hasItemId(uri: Uri): Boolean {
            return try {
                ContentUris.parseId(uri) >= 0L
            } catch (_: Exception) {
                false
            }
        }

        private suspend fun waitForFinishedCandidate(context: Context, uri: Uri): ScreenshotCandidate? {
            repeat(6) {
                val c = queryCandidate(context, uri)
                if (c != null && !c.isPending && c.sizeBytes > 0L) return c
                delay(350)
            }
            return queryCandidate(context, uri)
        }

        private suspend fun waitForLatestScreenshots(context: Context): List<Pair<Uri, ScreenshotCandidate>> {
            repeat(6) {
                val rows = queryLatestImages(context, limit = 5)
                val ready = rows.filter { (_, c) ->
                    val pathLower = (c.relativePath ?: "").lowercase()
                    val nameLower = (c.displayName ?: "").lowercase()
                    (pathLower.contains("screenshot") || nameLower.startsWith("screenshot")) &&
                        !c.isPending && c.sizeBytes > 0L
                }
                if (ready.isNotEmpty()) return ready
                delay(350)
            }
            return queryLatestImages(context, limit = 5)
        }

        private fun queryCandidate(context: Context, uri: Uri): ScreenshotCandidate? {
            val projection = arrayOf(
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.SIZE,
                MediaStore.Images.Media.DATE_ADDED,
                MediaStore.Images.Media.RELATIVE_PATH,
                MediaStore.Images.Media.IS_PENDING
            )
            return try {
                context.contentResolver.query(uri, projection, null, null, null)?.use { c ->
                    if (!c.moveToFirst()) return null
                    ScreenshotCandidate(
                        uriString = uri.toString(),
                        relativePath = c.getString(3),
                        displayName = c.getString(0),
                        sizeBytes = c.getLong(1),
                        isPending = if (Build.VERSION.SDK_INT >= 29) c.getInt(4) == 1 else false,
                        dateAddedSec = c.getLong(2)
                    )
                }
            } catch (_: Exception) {
                null
            }
        }

        private fun queryLatestImages(context: Context, limit: Int): List<Pair<Uri, ScreenshotCandidate>> {
            val projection = arrayOf(
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.SIZE,
                MediaStore.Images.Media.DATE_ADDED,
                MediaStore.Images.Media.RELATIVE_PATH,
                MediaStore.Images.Media.IS_PENDING
            )
            val results = mutableListOf<Pair<Uri, ScreenshotCandidate>>()
            try {
                context.contentResolver.query(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    null,
                    null,
                    "${MediaStore.Images.Media.DATE_ADDED} DESC"
                )?.use { c ->
                    var count = 0
                    while (c.moveToNext() && count < limit) {
                        val id = c.getLong(0)
                        val itemUri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                        results.add(
                            itemUri to ScreenshotCandidate(
                                uriString = itemUri.toString(),
                                relativePath = c.getString(4),
                                displayName = c.getString(1),
                                sizeBytes = c.getLong(2),
                                isPending = if (Build.VERSION.SDK_INT >= 29) c.getInt(5) == 1 else false,
                                dateAddedSec = c.getLong(3)
                            )
                        )
                        count++
                    }
                }
            } catch (_: Exception) {
                // Ignore query errors if permission was revoked
            }
            return results
        }
    }
}
