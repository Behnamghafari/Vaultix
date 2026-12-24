package ir.behnamghafari.vaultix.operations

/**
 * Read-only evidence gathered from the storage layer during startup reconciliation.
 *
 * outputCryptographicallyVerified must only be true after reopening the exact output URI
 * and validating the complete VLT container or restored plaintext against trusted metadata.
 */
data class RecoveryEvidence(
    val sourceExists: Boolean,
    val outputExists: Boolean,
    val outputCryptographicallyVerified: Boolean
) {
    init {
        require(!outputCryptographicallyVerified || outputExists) {
            "A missing output cannot be considered verified."
        }
    }
}

enum class RecoveryAction {
    RESUME_ENCRYPTION,
    RETRY_ENCRYPTION,
    MARK_OUTPUT_VERIFIED,
    REQUEST_SOURCE_DELETION,
    RETRY_SOURCE_DELETION,
    MARK_SOURCE_REMOVED,
    RESUME_DECRYPTION,
    RETRY_DECRYPTION,
    MARK_RESTORED_OUTPUT_VERIFIED,
    REQUEST_ENCRYPTED_SOURCE_DELETION,
    RETRY_ENCRYPTED_SOURCE_DELETION,
    MARK_ENCRYPTED_SOURCE_REMOVED,
    MARK_COMPLETED,
    NO_ACTION,
    RECOVERY_REQUIRED
}

/**
 * Produces a conservative recovery decision from journal state plus freshly inspected files.
 *
 * This planner never performs I/O. The caller must persist any state transition with a
 * compare-and-set update, then perform the returned action through a storage transaction layer.
 */
object OperationRecoveryPlanner {
    fun plan(
        type: OperationType,
        status: OperationStatus,
        evidence: RecoveryEvidence
    ): RecoveryAction {
        return when (type) {
            OperationType.LOCK -> planLock(status, evidence)
            OperationType.UNLOCK -> planUnlock(status, evidence)
        }
    }

    private fun planLock(
        status: OperationStatus,
        e: RecoveryEvidence
    ): RecoveryAction = when (status) {
        OperationStatus.PENDING ->
            if (e.sourceExists && !e.outputExists) RecoveryAction.RESUME_ENCRYPTION
            else RecoveryAction.RECOVERY_REQUIRED

        OperationStatus.ENCRYPTING ->
            when {
                e.sourceExists && !e.outputExists -> RecoveryAction.RETRY_ENCRYPTION
                e.sourceExists && e.outputCryptographicallyVerified -> RecoveryAction.MARK_OUTPUT_VERIFIED
                else -> RecoveryAction.RECOVERY_REQUIRED
            }

        OperationStatus.ENCRYPTION_FAILED_RETRYABLE ->
            if (e.sourceExists && !e.outputExists) RecoveryAction.RETRY_ENCRYPTION
            else RecoveryAction.RECOVERY_REQUIRED

        OperationStatus.OUTPUT_VERIFIED ->
            if (e.sourceExists && e.outputCryptographicallyVerified) {
                RecoveryAction.REQUEST_SOURCE_DELETION
            } else if (!e.sourceExists && e.outputCryptographicallyVerified) {
                RecoveryAction.MARK_SOURCE_REMOVED
            } else {
                RecoveryAction.RECOVERY_REQUIRED
            }

        OperationStatus.SOURCE_DELETE_REQUESTED,
        OperationStatus.SOURCE_DELETE_FAILED_RETRYABLE ->
            when {
                e.sourceExists && e.outputCryptographicallyVerified -> RecoveryAction.RETRY_SOURCE_DELETION
                !e.sourceExists && e.outputCryptographicallyVerified -> RecoveryAction.MARK_SOURCE_REMOVED
                else -> RecoveryAction.RECOVERY_REQUIRED
            }

        OperationStatus.SOURCE_REMOVED ->
            if (!e.sourceExists && e.outputCryptographicallyVerified) RecoveryAction.MARK_COMPLETED
            else RecoveryAction.RECOVERY_REQUIRED

        OperationStatus.COMPLETED -> RecoveryAction.NO_ACTION
        else -> RecoveryAction.RECOVERY_REQUIRED
    }

    private fun planUnlock(
        status: OperationStatus,
        e: RecoveryEvidence
    ): RecoveryAction = when (status) {
        OperationStatus.PENDING ->
            if (e.sourceExists && !e.outputExists) RecoveryAction.RESUME_DECRYPTION
            else RecoveryAction.RECOVERY_REQUIRED

        OperationStatus.DECRYPTING ->
            when {
                e.sourceExists && !e.outputExists -> RecoveryAction.RETRY_DECRYPTION
                e.sourceExists && e.outputCryptographicallyVerified ->
                    RecoveryAction.MARK_RESTORED_OUTPUT_VERIFIED
                else -> RecoveryAction.RECOVERY_REQUIRED
            }

        OperationStatus.DECRYPTION_FAILED_RETRYABLE ->
            if (e.sourceExists && !e.outputExists) RecoveryAction.RETRY_DECRYPTION
            else RecoveryAction.RECOVERY_REQUIRED

        OperationStatus.RESTORED_OUTPUT_VERIFIED ->
            if (e.sourceExists && e.outputCryptographicallyVerified) {
                RecoveryAction.REQUEST_ENCRYPTED_SOURCE_DELETION
            } else if (!e.sourceExists && e.outputCryptographicallyVerified) {
                RecoveryAction.MARK_ENCRYPTED_SOURCE_REMOVED
            } else {
                RecoveryAction.RECOVERY_REQUIRED
            }

        OperationStatus.ENCRYPTED_SOURCE_DELETE_REQUESTED,
        OperationStatus.ENCRYPTED_SOURCE_DELETE_FAILED_RETRYABLE ->
            when {
                e.sourceExists && e.outputCryptographicallyVerified ->
                    RecoveryAction.RETRY_ENCRYPTED_SOURCE_DELETION
                !e.sourceExists && e.outputCryptographicallyVerified ->
                    RecoveryAction.MARK_ENCRYPTED_SOURCE_REMOVED
                else -> RecoveryAction.RECOVERY_REQUIRED
            }

        OperationStatus.ENCRYPTED_SOURCE_REMOVED ->
            if (!e.sourceExists && e.outputCryptographicallyVerified) RecoveryAction.MARK_COMPLETED
            else RecoveryAction.RECOVERY_REQUIRED

        OperationStatus.COMPLETED -> RecoveryAction.NO_ACTION
        else -> RecoveryAction.RECOVERY_REQUIRED
    }
}
