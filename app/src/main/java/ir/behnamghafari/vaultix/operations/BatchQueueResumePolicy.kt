package ir.behnamghafari.vaultix.operations

import ir.behnamghafari.vaultix.data.BatchQueueItemEntity
import ir.behnamghafari.vaultix.data.BatchQueueItemStatus
import ir.behnamghafari.vaultix.data.BatchQueueStatus

/**
 * Only untouched queued entries may be resumed. Completed entries are retained,
 * while failed, permission-blocked, processing, and review entries fail closed.
 */
object BatchQueueResumePolicy {
    fun canResume(status: BatchQueueStatus, items: List<BatchQueueItemEntity>): Boolean {
        if (status != BatchQueueStatus.PAUSED_NEEDS_PASSWORD || items.isEmpty()) return false
        if (items.none { it.status == BatchQueueItemStatus.QUEUED }) return false
        if (items.any {
            it.status != BatchQueueItemStatus.QUEUED && it.status != BatchQueueItemStatus.COMPLETED
        }) return false
        return items.filter { it.status == BatchQueueItemStatus.QUEUED }.all {
            !it.operationId.isNullOrBlank() && !it.operationItemId.isNullOrBlank()
        }
    }
}
