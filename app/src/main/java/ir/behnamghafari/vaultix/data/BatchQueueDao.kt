package ir.behnamghafari.vaultix.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
abstract class BatchQueueDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    abstract suspend fun insertBatch(batch: BatchQueueEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    abstract suspend fun insertItems(items: List<BatchQueueItemEntity>)

    @Transaction
    open suspend fun insertBatchWithItems(
        batch: BatchQueueEntity,
        items: List<BatchQueueItemEntity>
    ) {
        require(items.isNotEmpty()) { "A batch must contain at least one item." }
        require(items.all { it.batchId == batch.id }) {
            "Every queued item must belong to the inserted batch."
        }
        require(items.map { it.position }.toSet().size == items.size) {
            "Batch item positions must be unique."
        }
        require(items.all { it.position >= 0 }) {
            "Batch item positions cannot be negative."
        }
        insertBatch(batch)
        insertItems(items)
    }

    @Transaction
    @Query("SELECT * FROM batch_queues WHERE id = :batchId LIMIT 1")
    abstract suspend fun getBatchWithItems(batchId: String): BatchQueueWithItems?

    @Query("SELECT * FROM batch_queues WHERE id = :batchId LIMIT 1")
    abstract suspend fun getBatch(batchId: String): BatchQueueEntity?

    @Query("SELECT * FROM batch_queue_items WHERE id = :itemId LIMIT 1")
    abstract suspend fun getItem(itemId: String): BatchQueueItemEntity?

    @Query("SELECT * FROM batch_queue_items WHERE batchId = :batchId ORDER BY position ASC")
    abstract suspend fun getItems(batchId: String): List<BatchQueueItemEntity>

    @Transaction
    @Query("""
        SELECT * FROM batch_queues
        WHERE status NOT IN ('COMPLETED', 'COMPLETED_WITH_ERRORS', 'CANCELLED')
        ORDER BY updatedAtEpochMs DESC
    """)
    abstract fun observeOpenBatches(): Flow<List<BatchQueueWithItems>>

    @Query("""
        UPDATE batch_queues
        SET status = :toStatus, updatedAtEpochMs = :now
        WHERE id = :batchId AND status = :expectedStatus
    """)
    abstract suspend fun compareAndSetBatchStatus(
        batchId: String,
        expectedStatus: BatchQueueStatus,
        toStatus: BatchQueueStatus,
        now: Long
    ): Int

    @Query("""
        UPDATE batch_queue_items
        SET status = :toStatus,
            updatedAtEpochMs = :now,
            errorCode = :errorCode,
            operationId = COALESCE(:operationId, operationId),
            operationItemId = COALESCE(:operationItemId, operationItemId)
        WHERE id = :itemId AND status = :expectedStatus
    """)
    abstract suspend fun compareAndSetItemStatus(
        itemId: String,
        expectedStatus: BatchQueueItemStatus,
        toStatus: BatchQueueItemStatus,
        now: Long,
        errorCode: String? = null,
        operationId: String? = null,
        operationItemId: String? = null
    ): Int

    @Query("""
        UPDATE batch_queue_items
        SET status = 'NEEDS_PERMISSION',
            updatedAtEpochMs = :now,
            errorCode = 'PERSISTED_READ_PERMISSION_MISSING'
        WHERE batchId = :batchId
          AND status = 'QUEUED'
          AND persistedReadPermission = 0
    """)
    abstract suspend fun markQueuedItemsWithoutPermission(batchId: String, now: Long): Int

    @Query("""
        UPDATE batch_queue_items
        SET status = 'QUEUED',
            persistedReadPermission = 1,
            persistedWritePermission = :persistedWritePermission,
            updatedAtEpochMs = :now,
            errorCode = NULL
        WHERE id = :itemId
          AND sourceUri = :expectedSourceUri
          AND status = 'NEEDS_PERMISSION'
    """)
    abstract suspend fun markExactSourceReadGrantRestored(
        itemId: String,
        expectedSourceUri: String,
        persistedWritePermission: Boolean,
        now: Long
    ): Int

    /**
     * Re-enables a permission-blocked item only when the exact saved document URI
     * is reselected. A different URI can never replace the original queue source.
     */
    @Transaction
    open suspend fun restoreReadGrantForExactSource(
        itemId: String,
        selectedSourceUri: String,
        persistedWritePermission: Boolean,
        now: Long
    ): Boolean {
        val item = getItem(itemId) ?: return false
        if (item.status != BatchQueueItemStatus.NEEDS_PERMISSION ||
            item.sourceUri != selectedSourceUri
        ) return false

        // Validate the parent before changing the item, so a failed recovery
        // cannot leave a partially updated queue entry.
        val batch = getBatch(item.batchId) ?: return false
        if (markExactSourceReadGrantRestored(itemId, selectedSourceUri, persistedWritePermission, now) != 1) {
            return false
        }

        val items = getItems(item.batchId)
        val resumableQueue = items.isNotEmpty() &&
            items.any { it.status == BatchQueueItemStatus.QUEUED } &&
            items.all {
                it.status == BatchQueueItemStatus.QUEUED ||
                    it.status == BatchQueueItemStatus.COMPLETED
            }
        if (batch.status == BatchQueueStatus.NEEDS_ATTENTION && resumableQueue) {
            compareAndSetBatchStatus(
                item.batchId,
                BatchQueueStatus.NEEDS_ATTENTION,
                BatchQueueStatus.PAUSED_NEEDS_PASSWORD,
                now
            )
        }
        return true
    }

    @Transaction
    open suspend fun pauseRunningBatchAfterProcessDeath(batchId: String, now: Long): Boolean {
        val batch = getBatch(batchId) ?: return false
        if (batch.status != BatchQueueStatus.RUNNING) return false
        val changed = compareAndSetBatchStatus(
            batchId,
            BatchQueueStatus.RUNNING,
            BatchQueueStatus.PAUSED_NEEDS_PASSWORD,
            now
        )
        return changed == 1
    }
}
