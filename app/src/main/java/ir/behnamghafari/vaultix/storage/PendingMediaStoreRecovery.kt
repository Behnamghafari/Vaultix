package ir.behnamghafari.vaultix.storage

/**
 * Reconciles an interrupted publication using only the exact URI persisted in Room.
 *
 * It never searches by display name and never deletes visible rows. The provider must
 * confirm both IS_PENDING=1 and ownership by this app before deletion is attempted.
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
}
