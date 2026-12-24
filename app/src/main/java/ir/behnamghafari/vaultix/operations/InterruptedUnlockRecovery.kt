package ir.behnamghafari.vaultix.operations

import ir.behnamghafari.vaultix.data.VaultOperationDao
import ir.behnamghafari.vaultix.storage.PendingMediaStoreRecovery

/**
 * Executes the narrow, safe recovery path for an interrupted unlock that left a
 * journaled MediaStore row pending. It never searches by display name: cleanup is
 * attempted only for the exact URI persisted on the operation item.
 *
 * Visible, unowned, missing/unknown, or otherwise unverifiable rows are not treated
 * as successfully cleaned. The operation journal remains untouched in those cases.
 */
class InterruptedUnlockRecovery(
    private val dao: VaultOperationDao,
    private val pendingOutputRecovery: PendingMediaStoreRecovery,
    private val now: () -> Long = System::currentTimeMillis
) {
    suspend fun cleanupPendingOutputAndPrepareRetry(operationId: String): InterruptedUnlockRecoveryResult {
        val operation = dao.getOperation(operationId)
            ?: return InterruptedUnlockRecoveryResult.OPERATION_NOT_FOUND
        if (operation.type != OperationType.UNLOCK ||
            operation.status != OperationStatus.DECRYPTING
        ) return InterruptedUnlockRecoveryResult.NOT_AN_INTERRUPTED_UNLOCK

        val items = dao.getItems(operationId)
        if (items.size != 1) return InterruptedUnlockRecoveryResult.UNSUPPORTED_ITEM_COUNT
        val item = items.single()
        if (item.status != OperationItemStatus.PROCESSING) {
            return InterruptedUnlockRecoveryResult.ITEM_NOT_PROCESSING
        }
        val exactOutputUri = item.outputUri
            ?: return InterruptedUnlockRecoveryResult.NO_JOURNALED_OUTPUT

        if (!pendingOutputRecovery.cleanupJournaledPendingOutput(exactOutputUri)) {
            return InterruptedUnlockRecoveryResult.OUTPUT_NOT_CONFIRMED_SAFE_TO_DELETE
        }

        val persisted = dao.finishPendingUnlockCleanup(
            operationId = operationId,
            itemId = item.id,
            expectedOutputUri = exactOutputUri,
            now = now()
        )
        return if (persisted) {
            InterruptedUnlockRecoveryResult.CLEANED_AND_RETRYABLE
        } else {
            // The row may already have been deleted, but the journal did not transition.
            // Keep the outcome explicit; never claim that a retry is ready.
            InterruptedUnlockRecoveryResult.JOURNAL_CHANGED
        }
    }
}

enum class InterruptedUnlockRecoveryResult {
    CLEANED_AND_RETRYABLE,
    OPERATION_NOT_FOUND,
    NOT_AN_INTERRUPTED_UNLOCK,
    UNSUPPORTED_ITEM_COUNT,
    ITEM_NOT_PROCESSING,
    NO_JOURNALED_OUTPUT,
    OUTPUT_NOT_CONFIRMED_SAFE_TO_DELETE,
    JOURNAL_CHANGED
}
