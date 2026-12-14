package com.portaloneagency.portaldrop.automation

import java.util.concurrent.ConcurrentHashMap

data class ScreenshotCandidate(
    val uriString: String,
    val relativePath: String?,
    val displayName: String?,
    val sizeBytes: Long,
    val isPending: Boolean,
    val dateAddedSec: Long
)

class ScreenshotFilter(
    private val maxAgeSeconds: Long = 15L
) {
    private val seen = ConcurrentHashMap<String, Long>()

    fun shouldProcess(candidate: ScreenshotCandidate, nowEpochSec: Long = System.currentTimeMillis() / 1000L): Boolean {
        if (candidate.isPending || candidate.sizeBytes <= 0L) return false
        val pathLower = (candidate.relativePath ?: "").lowercase()
        val nameLower = (candidate.displayName ?: "").lowercase()
        val isScreenshot = pathLower.contains("screenshot") || nameLower.startsWith("screenshot")
        if (!isScreenshot) return false

        if (nowEpochSec - candidate.dateAddedSec > maxAgeSeconds) return false

        val dedupeKey = "${candidate.uriString}:${candidate.sizeBytes}"
        if (seen.putIfAbsent(dedupeKey, nowEpochSec) != null) return false

        // Keep cache bounded
        if (seen.size > 100) {
            seen.entries.removeIf { nowEpochSec - it.value > 120 }
        }
        return true
    }
}
