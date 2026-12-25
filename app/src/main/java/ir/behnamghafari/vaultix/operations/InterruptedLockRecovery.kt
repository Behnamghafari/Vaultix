package ir.behnamghafari.vaultix.operations

import ir.behnamghafari.vaultix.data.VaultOperationDao
import ir.behnamghafari.vaultix.data.VaultOperationEntity
import ir.behnamghafari.vaultix.data.VaultOperationItemEntity
import ir.behnamghafari.vaultix.storage.JournaledOutputCleanupResult
import ir.behnamghafari.vaultix.storage.PendingMediaStoreRecovery

interface InterruptedLockRecoveryJournal {
    suspend fun getOperation(operationId: String): VaultOperationEntity?
    suspend fun getItems(operationId: String): List<VaultOperationItemEntity>
    suspend fun finishPendingLockCleanup(operationId: String, itemId: String, expectedOutputUri: String, now: Long): Boolean
    suspend fun finishRecoveryRequiredLockCleanup(operationId: String, itemId: String, expectedOutputUri: String, now: Long): Boolean
    suspend fun finishUnjournaledOutputCleanup(operationId: String, itemId: String, now: Long): Boolean
}

class RoomInterruptedLockRecoveryJournal(private val dao: VaultOperationDao) : InterruptedLockRecoveryJournal {
    override suspend fun getOperation(operationId: String) = dao.getOperation(operationId)
    override suspend fun getItems(operationId: String) = dao.getItems(operationId)
    override suspend fun finishPendingLockCleanup(operationId: String, itemId: String, expectedOutputUri: String, now: Long) =
        dao.finishPendingLockCleanup(operationId, itemId, expectedOutputUri, now)
    override suspend fun finishRecoveryRequiredLockCleanup(operationId: String, itemId: String, expectedOutputUri: String, now: Long) =
        dao.finishRecoveryRequiredLockCleanup(operationId, itemId, expectedOutputUri, now)
    override suspend fun finishUnjournaledOutputCleanup(operationId: String, itemId: String, now: Long) =
        dao.finishUnjournaledOutputCleanup(operationId, itemId, now)
}

/**
 * Reconciles only the exact pending encrypted MediaStore row recorded in Room.
 * Visible, unowned, or unknown outputs are never removed or made retryable.
 */
class InterruptedLockRecovery(
    private val journal: InterruptedLockRecoveryJournal,
    private val pendingOutputRecovery: PendingMediaStoreRecovery,
    private val now: () -> Long = System::currentTimeMillis
) {
    suspend fun cleanupPendingOutputAndPrepareRetry(operationId: String): InterruptedLockRecoveryResult {
        val operation = journal.getOperation(operationId)
            ?: return InterruptedLockRecoveryResult.OPERATION_NOT_FOUND
        if (operation.type != OperationType.LOCK || operation.status != OperationStatus.ENCRYPTING) {
            return InterruptedLockRecoveryResult.NOT_AN_INTERRUPTED_LOCK
        }
        val items = journal.getItems(operationId)
        if (items.size != 1) return InterruptedLockRecoveryResult.UNSUPPORTED_ITEM_COUNT
        val item = items.single()
        if (item.status != OperationItemStatus.PROCESSING) return InterruptedLockRecoveryResult.ITEM_NOT_PROCESSING
        val uri = item.outputUri
        if (uri == null) {
            val cleanup = pendingOutputRecovery.reconcileUnjournaledPendingOutput(item.id, "Documents/Vaultix/")
            if (cleanup == JournaledOutputCleanupResult.UNSAFE_OR_UNKNOWN) {
                return InterruptedLockRecoveryResult.OUTPUT_NOT_CONFIRMED_SAFE_TO_DELETE
            }
            return if (journal.finishUnjournaledOutputCleanup(operationId, item.id, now())) {
                InterruptedLockRecoveryResult.CLEANED_AND_RETRYABLE
            } else InterruptedLockRecoveryResult.JOURNAL_CHANGED
        }
        if (pendingOutputRecovery.reconcileJournaledPendingOutput(uri) ==
            JournaledOutputCleanupResult.UNSAFE_OR_UNKNOWN
        ) return InterruptedLockRecoveryResult.OUTPUT_NOT_CONFIRMED_SAFE_TO_DELETE
        return if (journal.finishPendingLockCleanup(operationId, item.id, uri, now())) {
            InterruptedLockRecoveryResult.CLEANED_AND_RETRYABLE
        } else InterruptedLockRecoveryResult.JOURNAL_CHANGED
    }

    suspend fun cleanupRecoveryRequiredLockAndPrepareRetry(operationId: String): InterruptedLockRecoveryResult {
        val operation = journal.getOperation(operationId)
            ?: return InterruptedLockRecoveryResult.OPERATION_NOT_FOUND
        if (operation.type != OperationType.LOCK || operation.status != OperationStatus.RECOVERY_REQUIRED) {
            return InterruptedLockRecoveryResult.NOT_A_RECOVERY_REQUIRED_LOCK
        }
        val items = journal.getItems(operationId)
        if (items.size != 1) return InterruptedLockRecoveryResult.UNSUPPORTED_ITEM_COUNT
        val item = items.single()
        if (item.status != OperationItemStatus.RECOVERY_REQUIRED) {
            return InterruptedLockRecoveryResult.ITEM_NOT_RECOVERY_REQUIRED
        }
        val uri = item.outputUri
        if (uri == null) {
            val cleanup = pendingOutputRecovery.reconcileUnjournaledPendingOutput(item.id, "Documents/Vaultix/")
            if (cleanup == JournaledOutputCleanupResult.UNSAFE_OR_UNKNOWN) {
                return InterruptedLockRecoveryResult.OUTPUT_NOT_CONFIRMED_SAFE_TO_DELETE
            }
            return if (journal.finishUnjournaledOutputCleanup(operationId, item.id, now())) {
                InterruptedLockRecoveryResult.CLEANED_AND_RETRYABLE
            } else InterruptedLockRecoveryResult.JOURNAL_CHANGED
        }
        if (pendingOutputRecovery.reconcileJournaledPendingOutput(uri) ==
            JournaledOutputCleanupResult.UNSAFE_OR_UNKNOWN
        ) return InterruptedLockRecoveryResult.OUTPUT_NOT_CONFIRMED_SAFE_TO_DELETE
        return if (journal.finishRecoveryRequiredLockCleanup(operationId, item.id, uri, now())) {
            InterruptedLockRecoveryResult.CLEANED_AND_RETRYABLE
        } else InterruptedLockRecoveryResult.JOURNAL_CHANGED
    }
}

enum class InterruptedLockRecoveryResult {
    CLEANED_AND_RETRYABLE,
    OPERATION_NOT_FOUND,
    NOT_AN_INTERRUPTED_LOCK,
    NOT_A_RECOVERY_REQUIRED_LOCK,
    UNSUPPORTED_ITEM_COUNT,
    ITEM_NOT_PROCESSING,
    ITEM_NOT_RECOVERY_REQUIRED,
    NO_JOURNALED_OUTPUT,
    OUTPUT_NOT_CONFIRMED_SAFE_TO_DELETE,
    JOURNAL_CHANGED
}
