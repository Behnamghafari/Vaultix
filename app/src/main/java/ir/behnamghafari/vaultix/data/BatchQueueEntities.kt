package ir.behnamghafari.vaultix.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class BatchQueueType { LOCK, UNLOCK }

enum class BatchQueueStatus {
    READY,
    RUNNING,
    PAUSED_NEEDS_PASSWORD,
    COMPLETED,
    COMPLETED_WITH_ERRORS,
    CANCELLED,
    NEEDS_ATTENTION
}

enum class BatchQueueItemStatus {
    QUEUED,
    PROCESSING,
    COMPLETED,
    FAILED,
    NEEDS_PERMISSION,
    NEEDS_REVIEW
}

/**
 * Durable user-selected batch metadata only. Passwords and derived keys must never
 * be added to this entity or to any queue persistence layer.
 */
@Entity(
    tableName = "batch_queues",
    indices = [Index("status"), Index("updatedAtEpochMs")]
)
data class BatchQueueEntity(
    @PrimaryKey val id: String,
    val type: BatchQueueType,
    val status: BatchQueueStatus,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long
)

/**
 * The source URI is useful only while Android's persisted read grant remains valid.
 * operationId/itemId correlate a queue entry with the existing operation journal so
 * startup reconciliation can distinguish a completed operation from an interrupted one.
 */
@Entity(
    tableName = "batch_queue_items",
    foreignKeys = [
        ForeignKey(
            entity = BatchQueueEntity::class,
            parentColumns = ["id"],
            childColumns = ["batchId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index("batchId"),
        Index(value = ["batchId", "position"], unique = true),
        Index(value = ["operationId"], unique = true)
    ]
)
data class BatchQueueItemEntity(
    @PrimaryKey val id: String,
    val batchId: String,
    val position: Int,
    val sourceUri: String,
    val displayName: String,
    val persistedReadPermission: Boolean,
    val persistedWritePermission: Boolean = false,
    val status: BatchQueueItemStatus,
    val operationId: String? = null,
    val operationItemId: String? = null,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val errorCode: String? = null
)
