package ir.behnamghafari.vaultix.data

import androidx.room.Room
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class BatchQueueDaoTest {
    private lateinit var database: VaultixDatabase
    private lateinit var dao: BatchQueueDao

    @Before
    fun createDatabase() {
        database = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(),
            VaultixDatabase::class.java
        ).allowMainThreadQueries().build()
        dao = database.batchQueueDao()
    }

    @After
    fun closeDatabase() {
        database.close()
    }

    @Test
    fun batchAndItemsAreInsertedAtomicallyAndReturnedInSelectionOrder() = runBlocking {
        val batch = batch()
        val items = listOf(item("second", batch.id, 1), item("first", batch.id, 0))

        dao.insertBatchWithItems(batch, items)

        val restored = dao.getBatchWithItems(batch.id)!!
        assertEquals(batch, restored.batch)
        assertEquals(listOf("first", "second"), restored.items.sortedBy { it.position }.map { it.id })
        assertTrue(restored.items.all { it.status == BatchQueueItemStatus.QUEUED })
        assertTrue(restored.items.all { it.persistedWritePermission })
    }

    @Test
    fun itemInsertFailureRollsBackBatchParent() = runBlocking {
        val batch = batch()
        val duplicate = item("duplicate", batch.id, 0)

        val result = runCatching {
            dao.insertBatchWithItems(batch, listOf(duplicate, duplicate.copy(sourceUri = "content://other")))
        }

        assertTrue(result.isFailure)
        assertNull(dao.getBatch(batch.id))
        assertTrue(dao.getItems(batch.id).isEmpty())
    }

    @Test
    fun duplicatePositionsAreRejectedBeforeAnyWrite() = runBlocking {
        val batch = batch()
        val result = runCatching {
            dao.insertBatchWithItems(
                batch,
                listOf(item("one", batch.id, 0), item("two", batch.id, 0))
            )
        }

        assertTrue(result.isFailure)
        assertNull(dao.getBatch(batch.id))
    }

    @Test
    fun statusTransitionsUseCompareAndSetAndKeepOperationCorrelation() = runBlocking {
        val batch = batch()
        val queued = item("item", batch.id, 0)
        dao.insertBatchWithItems(batch, listOf(queued))

        assertEquals(
            1,
            dao.compareAndSetItemStatus(
                itemId = queued.id,
                expectedStatus = BatchQueueItemStatus.QUEUED,
                toStatus = BatchQueueItemStatus.PROCESSING,
                now = 20L,
                operationId = "operation-1",
                operationItemId = "operation-item-1"
            )
        )
        assertEquals(
            0,
            dao.compareAndSetItemStatus(
                itemId = queued.id,
                expectedStatus = BatchQueueItemStatus.QUEUED,
                toStatus = BatchQueueItemStatus.COMPLETED,
                now = 21L
            )
        )

        val updated = dao.getItem(queued.id)!!
        assertEquals(BatchQueueItemStatus.PROCESSING, updated.status)
        assertEquals("operation-1", updated.operationId)
        assertEquals("operation-item-1", updated.operationItemId)
    }

    @Test
    fun batchesWithoutPersistedReadGrantsAreNotEligibleForAutomaticResume() = runBlocking {
        val batch = batch()
        dao.insertBatchWithItems(
            batch,
            listOf(item("granted", batch.id, 0), item("temporary", batch.id, 1, persisted = false))
        )

        assertEquals(1, dao.markQueuedItemsWithoutPermission(batch.id, 30L))
        assertEquals(BatchQueueItemStatus.QUEUED, dao.getItem("granted")!!.status)
        assertEquals(BatchQueueItemStatus.NEEDS_PERMISSION, dao.getItem("temporary")!!.status)
        assertEquals("PERSISTED_READ_PERMISSION_MISSING", dao.getItem("temporary")!!.errorCode)
    }

    @Test
    fun exactSameDocumentCanRestorePermissionAndMakeQueueResumable() = runBlocking {
        val batch = batch(status = BatchQueueStatus.NEEDS_ATTENTION)
        val blocked = item("blocked", batch.id, 0, persisted = false).copy(
            status = BatchQueueItemStatus.NEEDS_PERMISSION
        )
        dao.insertBatchWithItems(batch, listOf(blocked))

        assertTrue(dao.restoreReadGrantForExactSource(blocked.id, blocked.sourceUri, false, 50L))

        val restored = dao.getItem(blocked.id)!!
        assertEquals(BatchQueueItemStatus.QUEUED, restored.status)
        assertTrue(restored.persistedReadPermission)
        assertNull(restored.errorCode)
        assertEquals(BatchQueueStatus.PAUSED_NEEDS_PASSWORD, dao.getBatch(batch.id)!!.status)
    }

    @Test
    fun differentDocumentUriCannotReplacePermissionBlockedQueueSource() = runBlocking {
        val batch = batch(status = BatchQueueStatus.NEEDS_ATTENTION)
        val blocked = item("blocked", batch.id, 0, persisted = false).copy(
            status = BatchQueueItemStatus.NEEDS_PERMISSION
        )
        dao.insertBatchWithItems(batch, listOf(blocked))

        assertFalse(dao.restoreReadGrantForExactSource(
            blocked.id, "content://provider/document/a-different-file", false, 51L
        ))

        val unchanged = dao.getItem(blocked.id)!!
        assertEquals(BatchQueueItemStatus.NEEDS_PERMISSION, unchanged.status)
        assertFalse(unchanged.persistedReadPermission)
        assertEquals(blocked.sourceUri, unchanged.sourceUri)
        assertEquals(BatchQueueStatus.NEEDS_ATTENTION, dao.getBatch(batch.id)!!.status)
    }

    @Test
    fun itemThatIsNoLongerPermissionBlockedCannotBeRestoredAgain() = runBlocking {
        val batch = batch(status = BatchQueueStatus.PAUSED_NEEDS_PASSWORD)
        val queued = item("already-queued", batch.id, 0)
        dao.insertBatchWithItems(batch, listOf(queued))

        assertFalse(dao.restoreReadGrantForExactSource(queued.id, queued.sourceUri, true, 53L))

        val unchanged = dao.getItem(queued.id)!!
        assertEquals(BatchQueueItemStatus.QUEUED, unchanged.status)
        assertTrue(unchanged.persistedReadPermission)
        assertEquals(10L, unchanged.updatedAtEpochMs)
        assertEquals(BatchQueueStatus.PAUSED_NEEDS_PASSWORD, dao.getBatch(batch.id)!!.status)
    }

    @Test
    fun queueDoesNotBecomeResumableWhileAnotherItemStillNeedsReview() = runBlocking {
        val batch = batch(status = BatchQueueStatus.NEEDS_ATTENTION)
        val blocked = item("blocked", batch.id, 0, persisted = false).copy(
            status = BatchQueueItemStatus.NEEDS_PERMISSION
        )
        val review = item("review", batch.id, 1).copy(status = BatchQueueItemStatus.NEEDS_REVIEW)
        dao.insertBatchWithItems(batch, listOf(blocked, review))

        assertTrue(dao.restoreReadGrantForExactSource(blocked.id, blocked.sourceUri, false, 52L))

        assertEquals(BatchQueueStatus.NEEDS_ATTENTION, dao.getBatch(batch.id)!!.status)
        assertEquals(BatchQueueItemStatus.QUEUED, dao.getItem(blocked.id)!!.status)
        assertEquals(BatchQueueItemStatus.NEEDS_REVIEW, dao.getItem(review.id)!!.status)
    }

    @Test
    fun runningBatchCanBePausedForPasswordReentryAfterProcessDeath() = runBlocking {
        val batch = batch(status = BatchQueueStatus.RUNNING)
        dao.insertBatchWithItems(batch, listOf(item("one", batch.id, 0)))

        assertTrue(dao.pauseRunningBatchAfterProcessDeath(batch.id, 40L))
        assertEquals(BatchQueueStatus.PAUSED_NEEDS_PASSWORD, dao.getBatch(batch.id)!!.status)
        assertFalse(dao.pauseRunningBatchAfterProcessDeath(batch.id, 41L))
    }

    @Test
    fun openBatchFlowExcludesOnlyTerminalStates() = runBlocking {
        val active = batch(id = "active")
        val completed = batch(id = "done", status = BatchQueueStatus.COMPLETED)
        dao.insertBatchWithItems(active, listOf(item("active-item", active.id, 0)))
        dao.insertBatchWithItems(completed, listOf(item("done-item", completed.id, 0)))

        val open = dao.observeOpenBatches().first()
        assertEquals(listOf("active"), open.map { it.batch.id })
    }

    @Test
    fun foreignKeyCascadeRemovesQueueItemsWhenBatchIsDeleted() = runBlocking {
        val batch = batch()
        dao.insertBatchWithItems(batch, listOf(item("child", batch.id, 0)))
        database.openHelper.writableDatabase.execSQL("DELETE FROM batch_queues WHERE id = ?", arrayOf(batch.id))
        assertNull(dao.getItem("child"))
    }

    private fun batch(
        id: String = "batch-1",
        status: BatchQueueStatus = BatchQueueStatus.READY
    ) = BatchQueueEntity(
        id = id,
        type = BatchQueueType.LOCK,
        status = status,
        createdAtEpochMs = 10L,
        updatedAtEpochMs = 10L
    )

    private fun item(
        id: String,
        batchId: String,
        position: Int,
        persisted: Boolean = true
    ) = BatchQueueItemEntity(
        id = id,
        batchId = batchId,
        position = position,
        sourceUri = "content://provider/document/$id",
        displayName = "$id.bin",
        persistedReadPermission = persisted,
        persistedWritePermission = persisted,
        status = BatchQueueItemStatus.QUEUED,
        createdAtEpochMs = 10L,
        updatedAtEpochMs = 10L
    )
}
