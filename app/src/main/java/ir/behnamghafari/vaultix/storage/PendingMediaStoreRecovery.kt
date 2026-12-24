package ir.behnamghafari.vaultix.storage

/**
 * Reconciles interrupted MediaStore publication.
 *
 * Journaled cleanup uses the exact persisted URI. Orphan cleanup uses a deterministic
 * marker derived from an operation-item ID that was durably created before MediaStore
 * insertion. The gateway must match the exact marker/path and confirm both package
 * ownership and IS_PENDING before returning a URI. Visible or unowned rows are never
 * deleted.
 */
class PendingMediaStoreRecovery(
    private val gateway: PendingMediaStoreGateway,
    private val packageName: String
) {
    init {
        require(packageName.isNotBlank()) { "Application package name is required" }
    }

    fun cleanupJournaledPendingOutput(outputUri: String?): Boolean {
        if (outputUri.isNullOrBlank() || outputUri.length > 4096) return false
        val parsed = runCatching { java.net.URI(outputUri) }.getOrNull() ?: return false
        if (parsed.scheme != "content" || parsed.authority.isNullOrBlank()) return false

        val isOwnedPending = runCatching {
            gateway.isPendingOwnedBy(outputUri, packageName)
        }.getOrDefault(false)
        if (!isOwnedPending) return false

        return runCatching { gateway.delete(outputUri) }.getOrDefault(false)
    }

    /**
     * Cleans up the insert-before-journal crash window.
     *
     * Call only for an existing durable journal item whose outputUri is still null.
     * The marker is deterministic, but the provider must independently confirm owner
     * and pending state before this method attempts deletion.
     */
    fun cleanupUnjournaledPendingOutput(
        operationItemId: String,
        relativePath: String
    ): Boolean {
        if (operationItemId.isBlank() || relativePath.isBlank()) return false
        val marker = MediaStoreRecoveryMarker.forOperationItem(operationItemId)
        val uri = runCatching {
            gateway.findPendingOwnedByMarker(marker, relativePath, packageName)
        }.getOrNull() ?: return false

        val parsed = runCatching { java.net.URI(uri) }.getOrNull() ?: return false
        if (parsed.scheme != "content" || parsed.authority.isNullOrBlank()) return false

        val stillOwnedPending = runCatching {
            gateway.isPendingOwnedBy(uri, packageName)
        }.getOrDefault(false)
        if (!stillOwnedPending) return false

        return runCatching { gateway.delete(uri) }.getOrDefault(false)
    }
}
