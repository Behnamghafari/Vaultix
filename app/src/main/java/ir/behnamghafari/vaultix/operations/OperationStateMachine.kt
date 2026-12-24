package ir.behnamghafari.vaultix.operations

object OperationStateMachine {
    private val lockTransitions = mapOf(
        OperationStatus.PENDING to setOf(OperationStatus.ENCRYPTING),
        OperationStatus.ENCRYPTING to setOf(OperationStatus.OUTPUT_VERIFIED),
        OperationStatus.OUTPUT_VERIFIED to setOf(OperationStatus.SOURCE_DELETE_REQUESTED),
        OperationStatus.SOURCE_DELETE_REQUESTED to setOf(OperationStatus.SOURCE_REMOVED),
        OperationStatus.SOURCE_REMOVED to setOf(OperationStatus.COMPLETED),
        OperationStatus.FAILED_RETRYABLE to setOf(OperationStatus.ENCRYPTING)
    )

    private val unlockTransitions = mapOf(
        OperationStatus.PENDING to setOf(OperationStatus.DECRYPTING),
        OperationStatus.DECRYPTING to setOf(OperationStatus.RESTORED_OUTPUT_VERIFIED),
        OperationStatus.RESTORED_OUTPUT_VERIFIED to setOf(OperationStatus.ENCRYPTED_SOURCE_DELETE_REQUESTED),
        OperationStatus.ENCRYPTED_SOURCE_DELETE_REQUESTED to setOf(OperationStatus.ENCRYPTED_SOURCE_REMOVED),
        OperationStatus.ENCRYPTED_SOURCE_REMOVED to setOf(OperationStatus.COMPLETED),
        OperationStatus.FAILED_RETRYABLE to setOf(OperationStatus.DECRYPTING)
    )

    fun canTransition(type: OperationType, from: OperationStatus, to: OperationStatus): Boolean {
        if (to == OperationStatus.FAILED_RETRYABLE || to == OperationStatus.RECOVERY_REQUIRED) {
            return from != OperationStatus.COMPLETED && from != OperationStatus.RECOVERY_REQUIRED
        }
        if (from == OperationStatus.RECOVERY_REQUIRED) return false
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
