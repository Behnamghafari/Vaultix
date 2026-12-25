package ir.behnamghafari.vaultix.storage

/**
 * Reconciles interrupted MediaStore publication.
 *
 * Journaled cleanup uses the exact persisted URI. Orphan cleanup uses a deterministic
 * marker derived from an operation-item ID that was durably created before MediaStore
 * insertion. The gateway must match the exact marker/path and confirm package ownership
 * and IS_PENDING before returning a URI. Visible or unowned rows are never deleted.
 */
class PendingMediaStoreRecovery(
    private val gateway: PendingMediaStoreGateway,
    private val packageName: String
) {
    init {
        require(packageName.isNotBlank()) { "Application package name is required" }
    }

    /**
     * Reconciles a journaled URI. A confirmed missing row is safe to treat as already
     * cleaned because the exact URI was durably recorded before any output bytes were written.
     * Unknown provider state and visible/unowned rows are deliberately not recoverable here.
     */
    fun reconcileJournaledPendingOutput(outputUri: String?): JournaledOutputCleanupResult {
        if (outputUri == null || !MediaStoreInputPolicy.isValidContentUri(outputUri)) {
            return JournaledOutputCleanupResult.UNSAFE_OR_UNKNOWN
        }

        return when (runCatching {
            gateway.inspectPendingOutput(outputUri, packageName)
        }.getOrDefault(PendingOutputInspection.UNKNOWN)) {
            PendingOutputInspection.MISSING -> JournaledOutputCleanupResult.ALREADY_MISSING
            PendingOutputInspection.PRESENT_BUT_NOT_OWNED_OR_VISIBLE ->
                JournaledOutputCleanupResult.UNSAFE_OR_UNKNOWN
            PendingOutputInspection.UNKNOWN -> JournaledOutputCleanupResult.UNSAFE_OR_UNKNOWN
            PendingOutputInspection.OWNED_PENDING -> {
                val deleted = runCatching { gateway.delete(outputUri) }.getOrDefault(false)
                if (deleted) {
                    JournaledOutputCleanupResult.DELETED
                } else {
                    when (runCatching {
                        gateway.inspectPendingOutput(outputUri, packageName)
                    }.getOrDefault(PendingOutputInspection.UNKNOWN)) {
                        PendingOutputInspection.MISSING -> JournaledOutputCleanupResult.ALREADY_MISSING
                        else -> JournaledOutputCleanupResult.UNSAFE_OR_UNKNOWN
                    }
                }
            }
        }
    }

    fun cleanupJournaledPendingOutput(outputUri: String?): Boolean =
        reconcileJournaledPendingOutput(outputUri) == JournaledOutputCleanupResult.DELETED


    /**
     * Cleans up the insert-before-journal crash window.
     *
     * Call only for an existing durable journal item whose outputUri is still null.
     * The marker is deterministic, but the provider must independently confirm owner
     * and pending state before this method attempts deletion.
     */
    fun reconcileUnjournaledPendingOutput(
        operationItemId: String,
        relativePath: String
    ): JournaledOutputCleanupResult {
        if (operationItemId.isBlank() || operationItemId.length > 256 ||
            !MediaStoreInputPolicy.isSafeRelativePath(relativePath)
        ) return JournaledOutputCleanupResult.UNSAFE_OR_UNKNOWN
        val marker = runCatching {
            MediaStoreRecoveryMarker.forOperationItem(operationItemId)
        }.getOrNull() ?: return JournaledOutputCleanupResult.UNSAFE_OR_UNKNOWN

        when (runCatching {
            gateway.inspectPendingOutputByMarker(marker, relativePath, packageName)
        }.getOrDefault(MarkerOutputInspection.UNSAFE_OR_UNKNOWN)) {
            MarkerOutputInspection.MISSING -> return JournaledOutputCleanupResult.ALREADY_MISSING
            MarkerOutputInspection.UNSAFE_OR_UNKNOWN -> return JournaledOutputCleanupResult.UNSAFE_OR_UNKNOWN
            MarkerOutputInspection.OWNED_PENDING -> Unit
        }

        val uri = runCatching {
            gateway.findPendingOwnedByMarker(marker, relativePath, packageName)
        }.getOrNull() ?: return JournaledOutputCleanupResult.UNSAFE_OR_UNKNOWN
        if (!MediaStoreInputPolicy.isValidContentUri(uri)) return JournaledOutputCleanupResult.UNSAFE_OR_UNKNOWN
        if (runCatching { gateway.inspectPendingOutput(uri, packageName) }
                .getOrDefault(PendingOutputInspection.UNKNOWN) != PendingOutputInspection.OWNED_PENDING
        ) return JournaledOutputCleanupResult.UNSAFE_OR_UNKNOWN

        if (runCatching { gateway.delete(uri) }.getOrDefault(false)) {
            return JournaledOutputCleanupResult.DELETED
        }
        return when (runCatching {
            gateway.inspectPendingOutputByMarker(marker, relativePath, packageName)
        }.getOrDefault(MarkerOutputInspection.UNSAFE_OR_UNKNOWN)) {
            MarkerOutputInspection.MISSING -> JournaledOutputCleanupResult.ALREADY_MISSING
            else -> JournaledOutputCleanupResult.UNSAFE_OR_UNKNOWN
        }
    }

    fun cleanupUnjournaledPendingOutput(
        operationItemId: String,
        relativePath: String
    ): Boolean = reconcileUnjournaledPendingOutput(operationItemId, relativePath) ==
        JournaledOutputCleanupResult.DELETED
}

/** Result of reconciling one exact, durably journaled MediaStore output URI. */
enum class JournaledOutputCleanupResult {
    DELETED,
    ALREADY_MISSING,
    UNSAFE_OR_UNKNOWN
}
