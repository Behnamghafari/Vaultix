package ir.behnamghafari.vaultix.operations

import ir.behnamghafari.vaultix.data.BatchQueueItemStatus
import ir.behnamghafari.vaultix.data.VaultOperationEntity
import ir.behnamghafari.vaultix.data.VaultOperationItemEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class BatchQueueRecoveryPolicyTest {
    private val operationId = "00000000-0000-4000-8000-000000000001"
    private val itemId = "00000000-0000-4000-8000-000000000002"
    private val sourceUri = "content://provider/document/123"

    private fun operation(status: OperationStatus = OperationStatus.COMPLETED) =
        VaultOperationEntity(operationId, OperationType.LOCK, status, 1L, 2L)

    private fun item(status: OperationItemStatus = OperationItemStatus.COMPLETED) =
        VaultOperationItemEntity(
            itemId, operationId, sourceUri, originalDisplayName = "sample.txt",
            mimeType = "text/plain", expectedSizeBytes = 12L, status = status,
            createdAtEpochMs = 1L, updatedAtEpochMs = 2L
        )

    private fun decide(
        permission: Boolean = true,
        operation: VaultOperationEntity? = null,
        item: VaultOperationItemEntity? = null
    ) = BatchQueueRecoveryPolicy.decideInterruptedItem(
        persistedReadPermission = permission,
        expectedOperationId = operationId,
        expectedOperationItemId = itemId,
        expectedOperationType = OperationType.LOCK,
        expectedSourceUri = sourceUri,
        operation = operation,
        operationItem = item
    )

    @Test fun missingJournalWithGrantCanReturnToQueue() {
        assertEquals(BatchQueueItemStatus.QUEUED, decide())
    }

    @Test fun missingGrantRequiresPermission() {
        assertEquals(BatchQueueItemStatus.NEEDS_PERMISSION, decide(permission = false))
    }

    @Test fun completedJournalCompletesQueueEvenIfGrantWasRevoked() {
        assertEquals(
            BatchQueueItemStatus.COMPLETED,
            decide(permission = false, operation = operation(), item = item())
        )
    }

    @Test fun completedOperationAndItemCompleteQueueEntry() {
        assertEquals(BatchQueueItemStatus.COMPLETED, decide(operation = operation(), item = item()))
    }

    @Test fun recoveryRequiredNeverRetriesAutomatically() {
        assertEquals(
            BatchQueueItemStatus.NEEDS_REVIEW,
            decide(
                operation = operation(OperationStatus.RECOVERY_REQUIRED),
                item = item(OperationItemStatus.RECOVERY_REQUIRED)
            )
        )
    }

    @Test fun intermediateStateNeedsReview() {
        assertEquals(
            BatchQueueItemStatus.NEEDS_REVIEW,
            decide(
                operation = operation(OperationStatus.ENCRYPTING),
                item = item(OperationItemStatus.PROCESSING)
            )
        )
    }

    @Test fun inconsistentJournalNeedsReview() {
        assertEquals(
            BatchQueueItemStatus.NEEDS_REVIEW,
            decide(
                operation = operation(),
                item = item(OperationItemStatus.PROCESSING)
            )
        )
    }

    @Test fun orphanOperationItemNeedsReview() {
        assertEquals(BatchQueueItemStatus.NEEDS_REVIEW, decide(item = item()))
    }

    @Test fun sourceMismatchNeedsReview() {
        val mismatched = item().copy(sourceUri = "content://provider/document/other")
        assertEquals(BatchQueueItemStatus.NEEDS_REVIEW, decide(operation = operation(), item = mismatched))
    }
}
