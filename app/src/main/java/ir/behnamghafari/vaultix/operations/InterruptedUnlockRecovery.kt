package ir.behnamghafari.vaultix.operations

import ir.behnamghafari.vaultix.data.VaultOperationDao
import ir.behnamghafari.vaultix.data.VaultOperationEntity
import ir.behnamghafari.vaultix.data.VaultOperationItemEntity
import ir.behnamghafari.vaultix.storage.PendingMediaStoreRecovery

/** Minimal journal seam makes the recovery orchestration independently testable. */
interface InterruptedUnlockRecoveryJournal {
    suspend fun getOperation(operationId: String): VaultOperationEntity?
    suspend fun getItems(operationId: String): List<VaultOperationItemEntity>
    suspend fun finishPendingUnlockCleanup(
        operationId: String,
        itemId: String,
        expectedOutputUri: String,
        now: Long
    ): Boolean
}

class RoomInterruptedUnlockRecoveryJournal(
    private val dao: VaultOperationDao
) : InterruptedUnlockRecoveryJournal {
    override suspend fun getOperation(operationId: String) = dao.getOperation(operationId)
    override suspend fun getItems(operationId: String) = dao.getItems(operationId)
    override suspend fun finishPendingUnlockCleanup(
        operationId: String,
        itemId: String,
        expectedOutputUri: String,
        now: Long
    ) = dao.finishPendingUnlockCleanup(operationId, itemId, expectedOutputUri, now)
}

/**
 * Executes recovery for an interrupted unlock with a journaled pending MediaStore row.
 * Cleanup is attempted only for the exact URI persisted on the operation item.
 * Visible, unowned, or otherwise unverifiable rows are never deleted.
 */
class InterruptedUnlockRecovery(
    private val journal: InterruptedUnlockRecoveryJournal,
    private val pendingOutputRecovery: PendingMediaStoreRecovery,
    private val now: () -> Long = System::currentTimeMillis
) {
    suspend fun cleanupPendingOutputAndPrepareRetry(operationId: String): InterruptedUnlockRecoveryResult {
        val operation = journal.getOperation(operationId)
            ?: return InterruptedUnlockRecoveryResult.OPERATION_NOT_FOUND
        if (operation.type != OperationType.UNLOCK ||
            operation.status != OperationStatus.DECRYPTING
        ) return InterruptedUnlockRecoveryResult.NOT_AN_INTERRUPTED_UNLOCK

        val items = journal.getItems(operationId)
        if (items.size != 1) return InterruptedUnlockRecoveryResult.UNSUPPORTED_ITEM_COUNT
        val item = items.single()
        if (item.status != OperationItemStatus.PROCESSING) {
            return InterruptedUnlockRecoveryResult.ITEM_NOT_PROCESSING
        }
        val exactOutputUri = item.outputUri
            ?: return InterruptedUnlockRecoveryResult.NO_JOURNALED_OUTPUT

        val cleanup = pendingOutputRecovery.reconcileJournaledPendingOutput(exactOutputUri)
        if (cleanup == ir.behnamghafari.vaultix.storage.JournaledOutputCleanupResult.UNSAFE_OR_UNKNOWN) {
            return InterruptedUnlockRecoveryResult.OUTPUT_NOT_CONFIRMED_SAFE_TO_DELETE
        }

        val persisted = journal.finishPendingUnlockCleanup(
            operationId = operationId,
            itemId = item.id,
            expectedOutputUri = exactOutputUri,
            now = now()
        )
        return if (persisted) {
            InterruptedUnlockRecoveryResult.CLEANED_AND_RETRYABLE
        } else {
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
