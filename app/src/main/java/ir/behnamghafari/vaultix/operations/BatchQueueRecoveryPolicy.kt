package ir.behnamghafari.vaultix.operations

import ir.behnamghafari.vaultix.data.BatchQueueItemStatus
import ir.behnamghafari.vaultix.data.VaultOperationEntity
import ir.behnamghafari.vaultix.data.VaultOperationItemEntity

/**
 * Conservative decision policy for queue entries interrupted by process death.
 * Any journaled progress is delegated to manual operation review, never replayed.
 */
object BatchQueueRecoveryPolicy {
    fun decideInterruptedItem(
        persistedReadPermission: Boolean,
        expectedOperationId: String?,
        expectedOperationItemId: String?,
        expectedOperationType: OperationType,
        expectedSourceUri: String,
        operation: VaultOperationEntity?,
        operationItem: VaultOperationItemEntity?
    ): BatchQueueItemStatus {
        if (expectedOperationId.isNullOrBlank() || expectedOperationItemId.isNullOrBlank()) {
            return BatchQueueItemStatus.NEEDS_REVIEW
        }

        // Operation and item rows are inserted atomically by the coordinator.
        // If both are absent, it never began; retry only with a still-valid grant.
        if (operation == null && operationItem == null) {
            return if (persistedReadPermission) BatchQueueItemStatus.QUEUED
            else BatchQueueItemStatus.NEEDS_PERMISSION
        }
        if (operation == null || operationItem == null) return BatchQueueItemStatus.NEEDS_REVIEW

        val matches = operation.id == expectedOperationId &&
            operation.type == expectedOperationType &&
            operationItem.id == expectedOperationItemId &&
            operationItem.operationId == expectedOperationId &&
            operationItem.sourceUri == expectedSourceUri
        if (!matches) return BatchQueueItemStatus.NEEDS_REVIEW

        // Completion is proven by both journal rows; source access is no longer needed.
        return if (
            operation.status == OperationStatus.COMPLETED &&
            operationItem.status == OperationItemStatus.COMPLETED
        ) BatchQueueItemStatus.COMPLETED else BatchQueueItemStatus.NEEDS_REVIEW
    }
}
