package ir.behnamghafari.vaultix.operations

import ir.behnamghafari.vaultix.data.VaultOperationDao
import ir.behnamghafari.vaultix.storage.SafSourceDeletionResult
import kotlinx.coroutines.CancellationException

fun interface SafSourceDocumentDeleter {
    fun deleteExactDocument(uri: String): SafSourceDeletionResult
}

enum class VerifiedSafDeletionState {
    COMPLETED, SOURCE_ALREADY_MISSING, SOURCE_RETAINED_RETRYABLE, SOURCE_URI_MISMATCH, JOURNAL_REJECTED
}

data class VerifiedSafDeletionOutcome(
    val state: VerifiedSafDeletionState,
    val deletionResult: SafSourceDeletionResult? = null
)

/** Runs only after the caller has independently verified and published the encrypted output. */
class VerifiedSafSourceDeletionWorkflow(
    private val dao: VaultOperationDao,
    private val deleter: SafSourceDocumentDeleter,
    private val now: () -> Long = System::currentTimeMillis
) {
    suspend fun deleteAfterVerifiedPublication(
        operationId: String,
        itemId: String,
        expectedSourceUri: String
    ): VerifiedSafDeletionOutcome {
        val operation = dao.getOperation(operationId)
            ?: return VerifiedSafDeletionOutcome(VerifiedSafDeletionState.JOURNAL_REJECTED)
        val item = dao.getItem(itemId)
            ?: return VerifiedSafDeletionOutcome(VerifiedSafDeletionState.JOURNAL_REJECTED)

        if (operation.type != OperationType.LOCK || item.operationId != operationId ||
            item.sourceUri != expectedSourceUri || item.outputUri.isNullOrBlank()
        ) return VerifiedSafDeletionOutcome(VerifiedSafDeletionState.SOURCE_URI_MISMATCH)

        when {
            operation.status == OperationStatus.ENCRYPTING &&
                item.status == OperationItemStatus.PROCESSING -> {
                if (!dao.markLockOutputVerified(operationId, itemId, now())) {
                    return VerifiedSafDeletionOutcome(VerifiedSafDeletionState.JOURNAL_REJECTED)
                }
            }
            operation.status == OperationStatus.SOURCE_DELETE_FAILED_RETRYABLE &&
                item.status == OperationItemStatus.SOURCE_DELETE_FAILED_RETRYABLE -> Unit
            else -> return VerifiedSafDeletionOutcome(VerifiedSafDeletionState.JOURNAL_REJECTED)
        }
        if (!dao.requestSourceDeletion(operationId, itemId, now())) {
            return VerifiedSafDeletionOutcome(VerifiedSafDeletionState.JOURNAL_REJECTED)
        }

        val result = try {
            deleter.deleteExactDocument(expectedSourceUri)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SecurityException) {
            SafSourceDeletionResult.PERMISSION_REVOKED
        } catch (_: RuntimeException) {
            SafSourceDeletionResult.PROVIDER_UNAVAILABLE
        }
        return when (result) {
            SafSourceDeletionResult.DELETED, SafSourceDeletionResult.SOURCE_MISSING -> {
                if (!dao.markSourceRemoved(operationId, itemId, now()) ||
                    !dao.completeLockAfterSourceRemoval(operationId, itemId, now())
                ) VerifiedSafDeletionOutcome(VerifiedSafDeletionState.JOURNAL_REJECTED, result)
                else VerifiedSafDeletionOutcome(
                    if (result == SafSourceDeletionResult.DELETED)
                        VerifiedSafDeletionState.COMPLETED
                    else VerifiedSafDeletionState.SOURCE_ALREADY_MISSING,
                    result
                )
            }
            else -> {
                val errorCode = when (result) {
                    SafSourceDeletionResult.NOT_ELIGIBLE -> "SOURCE_DELETE_NOT_ELIGIBLE"
                    SafSourceDeletionResult.PERMISSION_REVOKED -> "SOURCE_DELETE_PERMISSION_REVOKED"
                    SafSourceDeletionResult.PROVIDER_REJECTED -> "SOURCE_DELETE_PROVIDER_REJECTED"
                    SafSourceDeletionResult.PROVIDER_UNAVAILABLE -> "SOURCE_DELETE_PROVIDER_UNAVAILABLE"
                    else -> "SOURCE_DELETE_FAILED"
                }
                if (dao.failSourceDeletion(operationId, itemId, errorCode, now()))
                    VerifiedSafDeletionOutcome(VerifiedSafDeletionState.SOURCE_RETAINED_RETRYABLE, result)
                else VerifiedSafDeletionOutcome(VerifiedSafDeletionState.JOURNAL_REJECTED, result)
            }
        }
    }
}
