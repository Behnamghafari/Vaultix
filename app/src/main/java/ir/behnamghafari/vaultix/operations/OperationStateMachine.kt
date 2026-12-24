package ir.behnamghafari.vaultix.operations

object OperationStateMachine {
    private val lockTransitions = mapOf(
        OperationStatus.PENDING to setOf(OperationStatus.ENCRYPTING),
        OperationStatus.ENCRYPTING to setOf(
            OperationStatus.OUTPUT_VERIFIED,
            OperationStatus.ENCRYPTION_FAILED_RETRYABLE
        ),
        OperationStatus.OUTPUT_VERIFIED to setOf(
            OperationStatus.COMPLETED,
            OperationStatus.SOURCE_DELETE_REQUESTED
        ),
        OperationStatus.SOURCE_DELETE_REQUESTED to setOf(
            OperationStatus.SOURCE_REMOVED,
            OperationStatus.SOURCE_DELETE_FAILED_RETRYABLE
        ),
        OperationStatus.SOURCE_REMOVED to setOf(OperationStatus.COMPLETED),
        OperationStatus.ENCRYPTION_FAILED_RETRYABLE to setOf(OperationStatus.ENCRYPTING),
        OperationStatus.SOURCE_DELETE_FAILED_RETRYABLE to setOf(OperationStatus.SOURCE_DELETE_REQUESTED)
    )

    private val unlockTransitions = mapOf(
        OperationStatus.PENDING to setOf(OperationStatus.DECRYPTING),
        OperationStatus.DECRYPTING to setOf(
            OperationStatus.RESTORED_OUTPUT_VERIFIED,
            OperationStatus.DECRYPTION_FAILED_RETRYABLE
        ),
        OperationStatus.RESTORED_OUTPUT_VERIFIED to setOf(
            OperationStatus.COMPLETED,
            OperationStatus.ENCRYPTED_SOURCE_DELETE_REQUESTED
        ),
        OperationStatus.ENCRYPTED_SOURCE_DELETE_REQUESTED to setOf(
            OperationStatus.ENCRYPTED_SOURCE_REMOVED,
            OperationStatus.ENCRYPTED_SOURCE_DELETE_FAILED_RETRYABLE
        ),
        OperationStatus.ENCRYPTED_SOURCE_REMOVED to setOf(OperationStatus.COMPLETED),
        OperationStatus.DECRYPTION_FAILED_RETRYABLE to setOf(OperationStatus.DECRYPTING),
        OperationStatus.ENCRYPTED_SOURCE_DELETE_FAILED_RETRYABLE to setOf(OperationStatus.ENCRYPTED_SOURCE_DELETE_REQUESTED)
    )

    fun canTransition(type: OperationType, from: OperationStatus, to: OperationStatus): Boolean {
        if (to == OperationStatus.RECOVERY_REQUIRED) {
            return from != OperationStatus.COMPLETED && from != OperationStatus.RECOVERY_REQUIRED
        }
        val graph = when (type) {
            OperationType.LOCK -> lockTransitions
            OperationType.UNLOCK -> unlockTransitions
        }
        return to in graph[from].orEmpty()
    }

    fun requireTransition(type: OperationType, from: OperationStatus, to: OperationStatus) {
        require(canTransition(type, from, to)) {
            "Illegal $type operation transition: $from -> $to"
        }
    }
}
