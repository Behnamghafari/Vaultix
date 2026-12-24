package ir.behnamghafari.vaultix.data

import ir.behnamghafari.vaultix.operations.OperationItemStatus

/**
 * Creates the durable-URI callback expected by JournaledMediaStorePendingOutputPublisher.
 *
 * The callback returns true only when Room updates exactly one PROCESSING item whose
 * outputUri is still null. A retry or stale operation therefore cannot redirect an
 * already journaled item to a different provider URI.
 */
fun VaultOperationDao.pendingMediaStoreUriRecorder(
    itemId: String,
    updatedAtEpochMs: () -> Long
): suspend (String) -> Boolean = { uri ->
    val parsed = runCatching { java.net.URI(uri) }.getOrNull()
    require(parsed != null && parsed.scheme == "content" && parsed.authority != null) {
        "A valid content URI is required for a MediaStore output"
    }
    require(uri.length <= 4096) { "MediaStore output URI is too long" }

    recordPendingOutputUri(
        itemId = itemId,
        expectedStatus = OperationItemStatus.PROCESSING,
        outputUri = uri,
        updatedAtEpochMs = updatedAtEpochMs()
    ) == 1
}
