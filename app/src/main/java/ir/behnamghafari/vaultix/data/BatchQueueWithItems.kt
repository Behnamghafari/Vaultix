package ir.behnamghafari.vaultix.data

import androidx.room.Embedded
import androidx.room.Relation

data class BatchQueueWithItems(
    @Embedded val batch: BatchQueueEntity,
    @Relation(parentColumn = "id", entityColumn = "batchId")
    val items: List<BatchQueueItemEntity>
)
