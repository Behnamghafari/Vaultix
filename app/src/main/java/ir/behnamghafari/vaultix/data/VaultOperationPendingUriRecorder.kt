package ir.behnamghafari.vaultix.data

import ir.behnamghafari.vaultix.operations.OperationItemStatus
import ir.behnamghafari.vaultix.storage.MediaStoreInputPolicy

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
): suspend (String) -> Boolean {
    require(itemId.isNotBlank() && itemId.length <= 256) {
        "A valid operation item ID is required"
    }
    return { uri ->
        require(MediaStoreInputPolicy.isValidContentUri(uri)) {
            "A valid content URI is required for a MediaStore output"
        }

        recordPendingOutputUri(
            itemId = itemId,
            expectedStatus = OperationItemStatus.PROCESSING,
            outputUri = uri,
            updatedAtEpochMs = updatedAtEpochMs()
        ) == 1
    }
}
