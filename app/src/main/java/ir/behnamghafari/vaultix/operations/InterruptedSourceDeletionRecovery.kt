package ir.behnamghafari.vaultix.operations

import ir.behnamghafari.vaultix.data.VaultOperationEntity
import ir.behnamghafari.vaultix.data.VaultOperationItemEntity
import ir.behnamghafari.vaultix.storage.SafSourceDeletionResult
import ir.behnamghafari.vaultix.storage.StorageOutputVerifier
import kotlinx.coroutines.CancellationException

interface InterruptedSourceDeletionJournal {
    suspend fun getOperation(operationId: String): VaultOperationEntity?
    suspend fun getItems(operationId: String): List<VaultOperationItemEntity>
    suspend fun requestSourceDeletion(operationId: String, itemId: String, now: Long): Boolean
    suspend fun markSourceRemoved(operationId: String, itemId: String, now: Long): Boolean
    suspend fun completeLockAfterSourceRemoval(operationId: String, itemId: String, now: Long): Boolean
    suspend fun failSourceDeletion(operationId: String, itemId: String, errorCode: String, now: Long): Boolean
}

class RoomInterruptedSourceDeletionJournal(
    private val dao: ir.behnamghafari.vaultix.data.VaultOperationDao
) : InterruptedSourceDeletionJournal {
    override suspend fun getOperation(operationId: String) = dao.getOperation(operationId)
    override suspend fun getItems(operationId: String) = dao.getItems(operationId)
    override suspend fun requestSourceDeletion(operationId: String, itemId: String, now: Long) =
        dao.requestSourceDeletion(operationId, itemId, now)
    override suspend fun markSourceRemoved(operationId: String, itemId: String, now: Long) =
        dao.markSourceRemoved(operationId, itemId, now)
    override suspend fun completeLockAfterSourceRemoval(operationId: String, itemId: String, now: Long) =
        dao.completeLockAfterSourceRemoval(operationId, itemId, now)
    override suspend fun failSourceDeletion(operationId: String, itemId: String, errorCode: String, now: Long) =
        dao.failSourceDeletion(operationId, itemId, errorCode, now)
}

fun interface InterruptedSafSourceDeleter {
    fun deleteExactDocument(uri: String): SafSourceDeletionResult
}

enum class InterruptedSourceDeletionState {
    COMPLETED,
    SOURCE_ALREADY_MISSING,
    SOURCE_RETAINED_RETRYABLE,
    OUTPUT_NOT_VERIFIED,
    JOURNAL_REJECTED,
    OPERATION_NOT_FOUND,
    UNSUPPORTED_OPERATION
}

data class InterruptedSourceDeletionOutcome(
    val state: InterruptedSourceDeletionState,
    val deletionResult: SafSourceDeletionResult? = null
)

/**
 * Resumes only the deletion checkpoint after the user re-enters the encryption password.
 * The exact published output is authenticated again before the exact journaled SAF URI
 * can be passed to the document deleter. Encryption and publication are never replayed.
 */
class InterruptedSourceDeletionRecovery(
    private val journal: InterruptedSourceDeletionJournal,
    private val outputVerifier: StorageOutputVerifier,
    private val sourceDeleter: InterruptedSafSourceDeleter,
    private val now: () -> Long = System::currentTimeMillis
) {
    suspend fun resume(operationId: String, passwordUtf8: ByteArray): InterruptedSourceDeletionOutcome {
        val operation = journal.getOperation(operationId)
            ?: return InterruptedSourceDeletionOutcome(InterruptedSourceDeletionState.OPERATION_NOT_FOUND)
        if (operation.type != OperationType.LOCK) {
            return InterruptedSourceDeletionOutcome(InterruptedSourceDeletionState.UNSUPPORTED_OPERATION)
        }
        val items = journal.getItems(operationId)
        if (items.size != 1) {
            return InterruptedSourceDeletionOutcome(InterruptedSourceDeletionState.JOURNAL_REJECTED)
        }
        val item = items.single()
        if (item.operationId != operationId || item.sourceUri.isBlank() || item.outputUri.isNullOrBlank()) {
            return InterruptedSourceDeletionOutcome(InterruptedSourceDeletionState.JOURNAL_REJECTED)
        }

        val alreadyRequested = operation.status == OperationStatus.SOURCE_DELETE_REQUESTED &&
            item.status == OperationItemStatus.SOURCE_DELETE_REQUESTED
        val retryable = operation.status == OperationStatus.SOURCE_DELETE_FAILED_RETRYABLE &&
            item.status == OperationItemStatus.SOURCE_DELETE_FAILED_RETRYABLE
        if (!alreadyRequested && !retryable) {
            return InterruptedSourceDeletionOutcome(InterruptedSourceDeletionState.JOURNAL_REJECTED)
        }

        val verified = try {
            outputVerifier.verify(item.outputUri, passwordUtf8)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
        if (!verified) {
            return InterruptedSourceDeletionOutcome(InterruptedSourceDeletionState.OUTPUT_NOT_VERIFIED)
        }

        if (retryable && !journal.requestSourceDeletion(operationId, item.id, now())) {
            return InterruptedSourceDeletionOutcome(InterruptedSourceDeletionState.JOURNAL_REJECTED)
        }

        val deletion = try {
            sourceDeleter.deleteExactDocument(item.sourceUri)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SecurityException) {
            SafSourceDeletionResult.PERMISSION_REVOKED
        } catch (_: RuntimeException) {
            SafSourceDeletionResult.PROVIDER_UNAVAILABLE
        }

        return when (deletion) {
            SafSourceDeletionResult.DELETED, SafSourceDeletionResult.SOURCE_MISSING -> {
                if (!journal.markSourceRemoved(operationId, item.id, now()) ||
                    !journal.completeLockAfterSourceRemoval(operationId, item.id, now())
                ) {
                    InterruptedSourceDeletionOutcome(
                        InterruptedSourceDeletionState.JOURNAL_REJECTED, deletion
                    )
                } else {
                    InterruptedSourceDeletionOutcome(
                        if (deletion == SafSourceDeletionResult.DELETED)
                            InterruptedSourceDeletionState.COMPLETED
                        else InterruptedSourceDeletionState.SOURCE_ALREADY_MISSING,
                        deletion
                    )
                }
            }
            else -> {
                val errorCode = when (deletion) {
                    SafSourceDeletionResult.NOT_ELIGIBLE -> "SOURCE_DELETE_NOT_ELIGIBLE"
                    SafSourceDeletionResult.PERMISSION_REVOKED -> "SOURCE_DELETE_PERMISSION_REVOKED"
                    SafSourceDeletionResult.PROVIDER_REJECTED -> "SOURCE_DELETE_PROVIDER_REJECTED"
                    SafSourceDeletionResult.PROVIDER_UNAVAILABLE -> "SOURCE_DELETE_PROVIDER_UNAVAILABLE"
                    else -> "SOURCE_DELETE_FAILED"
                }
                if (journal.failSourceDeletion(operationId, item.id, errorCode, now())) {
                    InterruptedSourceDeletionOutcome(
                        InterruptedSourceDeletionState.SOURCE_RETAINED_RETRYABLE, deletion
                    )
                } else {
                    InterruptedSourceDeletionOutcome(
                        InterruptedSourceDeletionState.JOURNAL_REJECTED, deletion
                    )
                }
            }
        }
    }
}
