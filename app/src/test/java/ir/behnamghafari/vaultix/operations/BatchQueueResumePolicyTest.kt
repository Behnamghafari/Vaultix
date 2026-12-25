package ir.behnamghafari.vaultix.operations

import ir.behnamghafari.vaultix.data.BatchQueueItemEntity
import ir.behnamghafari.vaultix.data.BatchQueueItemStatus
import ir.behnamghafari.vaultix.data.BatchQueueStatus
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchQueueResumePolicyTest {
    private fun item(status: BatchQueueItemStatus, index: Int = 0) = BatchQueueItemEntity(
        id = "item-$index",
        batchId = "batch-1",
        position = index,
        sourceUri = "content://provider/document/$index",
        displayName = "file-$index",
        persistedReadPermission = true,
        status = status,
        operationId = "operation-$index",
        operationItemId = "operation-item-$index",
        createdAtEpochMs = 1L,
        updatedAtEpochMs = 1L
    )

    @Test fun queuedItemsCanResumeWhenBatchIsPaused() {
        assertTrue(BatchQueueResumePolicy.canResume(
            BatchQueueStatus.PAUSED_NEEDS_PASSWORD,
            listOf(item(BatchQueueItemStatus.COMPLETED), item(BatchQueueItemStatus.QUEUED, 1))
        ))
    }

    @Test fun terminalOrAttentionBatchCannotResume() {
        assertFalse(BatchQueueResumePolicy.canResume(BatchQueueStatus.NEEDS_ATTENTION, listOf(item(BatchQueueItemStatus.QUEUED))))
        assertFalse(BatchQueueResumePolicy.canResume(BatchQueueStatus.COMPLETED, listOf(item(BatchQueueItemStatus.QUEUED))))
    }

    @Test fun processingAndReviewItemsNeverResume() {
        assertFalse(BatchQueueResumePolicy.canResume(BatchQueueStatus.PAUSED_NEEDS_PASSWORD, listOf(item(BatchQueueItemStatus.PROCESSING))))
        assertFalse(BatchQueueResumePolicy.canResume(BatchQueueStatus.PAUSED_NEEDS_PASSWORD, listOf(item(BatchQueueItemStatus.NEEDS_REVIEW))))
        assertFalse(BatchQueueResumePolicy.canResume(BatchQueueStatus.PAUSED_NEEDS_PASSWORD, listOf(item(BatchQueueItemStatus.FAILED))))
        assertFalse(BatchQueueResumePolicy.canResume(BatchQueueStatus.PAUSED_NEEDS_PASSWORD, listOf(item(BatchQueueItemStatus.NEEDS_PERMISSION))))
    }

    @Test fun queuedItemsRequireStableJournalIdentifiers() {
        val missingId = item(BatchQueueItemStatus.QUEUED).copy(operationId = null)
        assertFalse(BatchQueueResumePolicy.canResume(BatchQueueStatus.PAUSED_NEEDS_PASSWORD, listOf(missingId)))
    }

    @Test fun emptyOrCompletedOnlyBatchesCannotResume() {
        assertFalse(BatchQueueResumePolicy.canResume(BatchQueueStatus.PAUSED_NEEDS_PASSWORD, emptyList()))
        assertFalse(BatchQueueResumePolicy.canResume(BatchQueueStatus.PAUSED_NEEDS_PASSWORD, listOf(item(BatchQueueItemStatus.COMPLETED))))
    }
}
