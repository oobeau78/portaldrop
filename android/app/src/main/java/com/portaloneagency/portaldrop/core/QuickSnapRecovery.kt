package com.portaloneagency.portaldrop.core

import java.io.File

/**
 * Recovers pending Quick-Snap photo files across Android activity/process recreation
 * and validates captured files before handoff.
 */
object QuickSnapRecovery {
    fun resolveFile(inMemory: File?, savedInstancePath: String?, persistedPath: String?): File? {
        if (inMemory != null) return inMemory
        if (!savedInstancePath.isNullOrBlank()) return File(savedInstancePath)
        if (!persistedPath.isNullOrBlank()) return File(persistedPath)
        return null
    }

    fun isReadableNonEmptyImage(file: File?): Boolean =
        file != null && file.exists() && file.length() > 0L
}
