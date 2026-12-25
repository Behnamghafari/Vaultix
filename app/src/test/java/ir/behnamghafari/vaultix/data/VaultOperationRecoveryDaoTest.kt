package ir.behnamghafari.vaultix.data

import androidx.room.Room
import ir.behnamghafari.vaultix.operations.OperationItemStatus
import ir.behnamghafari.vaultix.operations.OperationStatus
import ir.behnamghafari.vaultix.operations.OperationType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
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
class VaultOperationRecoveryDaoTest {
    private lateinit var database: VaultixDatabase
    private lateinit var dao: VaultOperationDao

    @Before
    fun createDatabase() {
        database = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(),
            VaultixDatabase::class.java
        ).allowMainThreadQueries().build()
        dao = database.vaultOperationDao()
    }

    @After
    fun closeDatabase() {
        database.close()
    }

    private suspend fun insert(
        type: OperationType,
        operationStatus: OperationStatus,
        itemStatus: OperationItemStatus,
        outputUri: String? = OUTPUT_URI
    ) {
        dao.insertOperationWithItems(
            VaultOperationEntity(
                id = OPERATION_ID,
                type = type,
                status = operationStatus,
                createdAtEpochMs = 1L,
                updatedAtEpochMs = 2L
            ),
            listOf(
                VaultOperationItemEntity(
                    id = ITEM_ID,
                    operationId = OPERATION_ID,
                    sourceUri = "content://source/document",
                    outputUri = outputUri,
                    originalDisplayName = "document.bin",
                    mimeType = "application/octet-stream",
                    expectedSizeBytes = 12L,
                    status = itemStatus,
                    createdAtEpochMs = 1L,
                    updatedAtEpochMs = 2L
                )
            )
        )
    }

    @Test
    fun pendingLockCleanupAtomicallyClearsExactUriAndMakesBothRowsRetryable() = runBlocking {
        insert(OperationType.LOCK, OperationStatus.ENCRYPTING, OperationItemStatus.PROCESSING)

        assertTrue(dao.finishPendingLockCleanup(OPERATION_ID, ITEM_ID, OUTPUT_URI, 99L))

        val operation = dao.getOperation(OPERATION_ID)!!
        val item = dao.getItem(ITEM_ID)!!
        assertEquals(OperationStatus.ENCRYPTION_FAILED_RETRYABLE, operation.status)
        assertEquals(OperationItemStatus.FAILED_RETRYABLE, item.status)
        assertNull(item.outputUri)
        assertEquals("INTERRUPTED_PENDING_OUTPUT_CLEANED", operation.errorCode)
        assertEquals("INTERRUPTED_PENDING_OUTPUT_CLEANED", item.errorCode)
    }

    @Test
    fun recoveryRequiredUnlockCleanupAtomicallyClearsExactUriAndMakesBothRowsRetryable() = runBlocking {
        insert(
            OperationType.UNLOCK,
            OperationStatus.RECOVERY_REQUIRED,
            OperationItemStatus.RECOVERY_REQUIRED
        )

        assertTrue(dao.finishRecoveryRequiredUnlockCleanup(OPERATION_ID, ITEM_ID, OUTPUT_URI, 100L))

        val operation = dao.getOperation(OPERATION_ID)!!
        val item = dao.getItem(ITEM_ID)!!
        assertEquals(OperationStatus.DECRYPTION_FAILED_RETRYABLE, operation.status)
        assertEquals(OperationItemStatus.FAILED_RETRYABLE, item.status)
        assertNull(item.outputUri)
        assertEquals("RECOVERY_REQUIRED_OUTPUT_RECONCILED", operation.errorCode)
        assertEquals("RECOVERY_REQUIRED_OUTPUT_RECONCILED", item.errorCode)
    }

    @Test
    fun pendingUnlockCleanupRejectsDifferentUriWithoutChangingAnyRow() = runBlocking {
        insert(OperationType.UNLOCK, OperationStatus.DECRYPTING, OperationItemStatus.PROCESSING)

        assertFalse(
            dao.finishPendingUnlockCleanup(OPERATION_ID, ITEM_ID, "content://media/wrong", 101L)
        )

        assertEquals(OperationStatus.DECRYPTING, dao.getOperation(OPERATION_ID)!!.status)
        val item = dao.getItem(ITEM_ID)!!
        assertEquals(OperationItemStatus.PROCESSING, item.status)
        assertEquals(OUTPUT_URI, item.outputUri)
    }

    @Test
    fun pendingLockCleanupRejectsMismatchedOperationAndItemStatesWithoutPartialWrites() = runBlocking {
        insert(
            OperationType.LOCK,
            OperationStatus.ENCRYPTING,
            OperationItemStatus.RECOVERY_REQUIRED
        )

        assertFalse(dao.finishPendingLockCleanup(OPERATION_ID, ITEM_ID, OUTPUT_URI, 102L))

        assertEquals(OperationStatus.ENCRYPTING, dao.getOperation(OPERATION_ID)!!.status)
        val item = dao.getItem(ITEM_ID)!!
        assertEquals(OperationItemStatus.RECOVERY_REQUIRED, item.status)
        assertEquals(OUTPUT_URI, item.outputUri)
    }

    @Test
    fun recoveryRequiredLockCleanupRejectsWrongOperationTypeWithoutClearingUri() = runBlocking {
        insert(
            OperationType.UNLOCK,
            OperationStatus.RECOVERY_REQUIRED,
            OperationItemStatus.RECOVERY_REQUIRED
        )

        assertFalse(
            dao.finishRecoveryRequiredLockCleanup(OPERATION_ID, ITEM_ID, OUTPUT_URI, 103L)
        )

        assertEquals(OperationStatus.RECOVERY_REQUIRED, dao.getOperation(OPERATION_ID)!!.status)
        assertEquals(OUTPUT_URI, dao.getItem(ITEM_ID)!!.outputUri)
    }

    @Test
    fun unjournaledLockCleanupMakesRetryableWithoutClearingNonexistentUri() = runBlocking {
        insert(OperationType.LOCK, OperationStatus.ENCRYPTING, OperationItemStatus.PROCESSING, outputUri = null)

        assertTrue(dao.finishUnjournaledOutputCleanup(OPERATION_ID, ITEM_ID, 110L))

        val operation = dao.getOperation(OPERATION_ID)!!
        val item = dao.getItem(ITEM_ID)!!
        assertEquals(OperationStatus.ENCRYPTION_FAILED_RETRYABLE, operation.status)
        assertEquals(OperationItemStatus.FAILED_RETRYABLE, item.status)
        assertNull(item.outputUri)
        assertEquals("INTERRUPTED_UNJOURNALED_OUTPUT_RECONCILED", operation.errorCode)
        assertEquals("INTERRUPTED_UNJOURNALED_OUTPUT_RECONCILED", item.errorCode)
    }

    @Test
    fun unjournaledUnlockRecoveryRequiredCleanupMakesRetryable() = runBlocking {
        insert(OperationType.UNLOCK, OperationStatus.RECOVERY_REQUIRED, OperationItemStatus.RECOVERY_REQUIRED, outputUri = null)

        assertTrue(dao.finishUnjournaledOutputCleanup(OPERATION_ID, ITEM_ID, 111L))

        assertEquals(OperationStatus.DECRYPTION_FAILED_RETRYABLE, dao.getOperation(OPERATION_ID)!!.status)
        assertEquals(OperationItemStatus.FAILED_RETRYABLE, dao.getItem(ITEM_ID)!!.status)
        assertNull(dao.getItem(ITEM_ID)!!.outputUri)
    }

    @Test
    fun unjournaledCleanupRejectsMismatchedStateOrAlreadyJournaledUri() = runBlocking {
        insert(OperationType.LOCK, OperationStatus.ENCRYPTING, OperationItemStatus.RECOVERY_REQUIRED, outputUri = null)
        assertFalse(dao.finishUnjournaledOutputCleanup(OPERATION_ID, ITEM_ID, 112L))
        assertEquals(OperationStatus.ENCRYPTING, dao.getOperation(OPERATION_ID)!!.status)
        assertEquals(OperationItemStatus.RECOVERY_REQUIRED, dao.getItem(ITEM_ID)!!.status)

        database.clearAllTables()
        insert(OperationType.LOCK, OperationStatus.ENCRYPTING, OperationItemStatus.PROCESSING, outputUri = OUTPUT_URI)
        assertFalse(dao.finishUnjournaledOutputCleanup(OPERATION_ID, ITEM_ID, 113L))
        assertEquals(OperationStatus.ENCRYPTING, dao.getOperation(OPERATION_ID)!!.status)
        assertEquals(OUTPUT_URI, dao.getItem(ITEM_ID)!!.outputUri)
    }

    @Test
    fun concurrentCompareAndSetTransitionsAllowExactlyOneWinner() = runBlocking {
        insert(OperationType.LOCK, OperationStatus.PENDING, OperationItemStatus.PENDING, outputUri = null)
        val start = CompletableDeferred<Unit>()

        val first = async(Dispatchers.IO) {
            start.await()
            dao.compareAndSetStatus(
                OPERATION_ID,
                OperationStatus.PENDING,
                OperationStatus.ENCRYPTING,
                200L
            )
        }
        val second = async(Dispatchers.IO) {
            start.await()
            dao.compareAndSetStatus(
                OPERATION_ID,
                OperationStatus.PENDING,
                OperationStatus.ENCRYPTION_FAILED_RETRYABLE,
                201L
            )
        }

        start.complete(Unit)
        val results = listOf(first.await(), second.await())

        assertEquals(1, results.sum())
        assertTrue(results.all { it == 0 || it == 1 })
        val finalStatus = dao.getOperation(OPERATION_ID)!!.status
        assertTrue(
            finalStatus == OperationStatus.ENCRYPTING ||
                finalStatus == OperationStatus.ENCRYPTION_FAILED_RETRYABLE
        )
    }

    @Test
    fun beginLockOperationRollsBackOperationWhenItemCompareAndSetFails() = runBlocking {
        insert(
            OperationType.LOCK,
            OperationStatus.PENDING,
            OperationItemStatus.PROCESSING,
            outputUri = null
        )

        val result = runCatching {
            dao.beginLockOperation(OPERATION_ID, ITEM_ID, 300L)
        }

        assertTrue(result.isFailure)
        assertEquals(OperationStatus.PENDING, dao.getOperation(OPERATION_ID)!!.status)
        assertEquals(OperationItemStatus.PROCESSING, dao.getItem(ITEM_ID)!!.status)
        assertEquals(2L, dao.getOperation(OPERATION_ID)!!.updatedAtEpochMs)
        assertEquals(2L, dao.getItem(ITEM_ID)!!.updatedAtEpochMs)
    }


    @Test
    fun deletingOperationCascadesToItsJournalItems() = runBlocking {
        insert(OperationType.LOCK, OperationStatus.PENDING, OperationItemStatus.PENDING)

        database.openHelper.writableDatabase.execSQL(
            "DELETE FROM vault_operations WHERE id = ?",
            arrayOf(OPERATION_ID)
        )

        assertNull(dao.getOperation(OPERATION_ID))
        assertNull(dao.getItem(ITEM_ID))
    }

    @Test
    fun databaseRejectsJournalItemWithMissingParentOperation() = runBlocking {
        val orphan = VaultOperationItemEntity(
            id = "orphan-item",
            operationId = "missing-operation",
            sourceUri = "content://source/orphan",
            outputUri = null,
            originalDisplayName = "orphan.bin",
            mimeType = "application/octet-stream",
            expectedSizeBytes = 1L,
            status = OperationItemStatus.PENDING,
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 1L
        )

        val result = runCatching { dao.insertItems(listOf(orphan)) }

        assertTrue(result.isFailure)
        assertNull(dao.getItem("orphan-item"))
    }


    @Test
    fun insertOperationWithItemsRollsBackParentWhenItemInsertFails() = runBlocking {
        val operation = VaultOperationEntity(
            id = "atomic-insert-operation",
            type = OperationType.LOCK,
            status = OperationStatus.PENDING,
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 1L
        )
        val item = VaultOperationItemEntity(
            id = "duplicate-item",
            operationId = operation.id,
            sourceUri = "content://source/document",
            outputUri = null,
            originalDisplayName = "document.bin",
            mimeType = "application/octet-stream",
            expectedSizeBytes = 12L,
            status = OperationItemStatus.PENDING,
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 1L
        )

        val result = runCatching {
            dao.insertOperationWithItems(operation, listOf(item, item.copy(sourceUri = "content://source/other")))
        }

        assertTrue(result.isFailure)
        assertNull(dao.getOperation(operation.id))
        assertTrue(dao.getItems(operation.id).isEmpty())
    }


    @Test
    fun journalSurvivesDatabaseCloseAndReopen() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val databaseName = "vaultix_persistence_test.db"
        context.deleteDatabase(databaseName)

        var firstDatabase: VaultixDatabase? = null
        try {
            firstDatabase = Room.databaseBuilder(
                context,
                VaultixDatabase::class.java,
                databaseName
            ).allowMainThreadQueries().build()

            firstDatabase.vaultOperationDao().insertOperationWithItems(
                VaultOperationEntity(
                    id = "persistent-operation",
                    type = OperationType.UNLOCK,
                    status = OperationStatus.COMPLETED,
                    createdAtEpochMs = 10L,
                    updatedAtEpochMs = 20L
                ),
                listOf(
                    VaultOperationItemEntity(
                        id = "persistent-item",
                        operationId = "persistent-operation",
                        sourceUri = "content://source/persistent",
                        outputUri = "content://media/persistent",
                        originalDisplayName = "archive.zip",
                        mimeType = "application/zip",
                        expectedSizeBytes = 4096L,
                        status = OperationItemStatus.COMPLETED,
                        createdAtEpochMs = 10L,
                        updatedAtEpochMs = 20L
                    )
                )
            )

            firstDatabase.close()
            firstDatabase = null

            val reopened = Room.databaseBuilder(
                context,
                VaultixDatabase::class.java,
                databaseName
            ).allowMainThreadQueries().build()
            try {
                val reopenedDao = reopened.vaultOperationDao()
                val operation = reopenedDao.getOperation("persistent-operation")!!
                val item = reopenedDao.getItem("persistent-item")!!

                assertEquals(OperationType.UNLOCK, operation.type)
                assertEquals(OperationStatus.COMPLETED, operation.status)
                assertEquals(OperationItemStatus.COMPLETED, item.status)
                assertEquals("content://media/persistent", item.outputUri)
                assertEquals("archive.zip", item.originalDisplayName)
                assertEquals(4096L, item.expectedSizeBytes)
            } finally {
                reopened.close()
            }
        } finally {
            firstDatabase?.close()
            context.deleteDatabase(databaseName)
        }
    }

    @Test
    fun recentHistoryReturnsNewestTwentyOperationsFirst() = runBlocking {
        for (index in 1..22) {
            val operationId = "history-operation-$index"
            dao.insertOperationWithItems(
                VaultOperationEntity(
                    id = operationId,
                    type = OperationType.LOCK,
                    status = OperationStatus.COMPLETED,
                    createdAtEpochMs = index.toLong(),
                    updatedAtEpochMs = index.toLong()
                ),
                listOf(
                    VaultOperationItemEntity(
                        id = "history-item-$index",
                        operationId = operationId,
                        sourceUri = "content://source/$index",
                        originalDisplayName = "file-$index.bin",
                        mimeType = "application/octet-stream",
                        expectedSizeBytes = index.toLong(),
                        status = OperationItemStatus.COMPLETED,
                        createdAtEpochMs = index.toLong(),
                        updatedAtEpochMs = index.toLong()
                    )
                )
            )
        }

        val recent = dao.observeRecentOperations().first()

        assertEquals(20, recent.size)
        assertEquals("history-operation-22", recent.first().operation.id)
        assertEquals("history-operation-3", recent.last().operation.id)
    }

    @Test
    fun operationDetailsCanBeLoadedByIdAndIncompleteEntriesRemainVisibleOutsideLatestTwenty() = runBlocking {
        for (index in 1..22) {
            val operationId = "old-history-operation-$index"
            dao.insertOperationWithItems(
                VaultOperationEntity(
                    id = operationId,
                    type = OperationType.UNLOCK,
                    status = OperationStatus.RECOVERY_REQUIRED,
                    createdAtEpochMs = index.toLong(),
                    updatedAtEpochMs = index.toLong()
                ),
                listOf(
                    VaultOperationItemEntity(
                        id = "old-history-item-$index",
                        operationId = operationId,
                        sourceUri = "content://source/old-$index",
                        originalDisplayName = "old-file-$index.vltx",
                        mimeType = "application/octet-stream",
                        expectedSizeBytes = index.toLong(),
                        status = OperationItemStatus.RECOVERY_REQUIRED,
                        createdAtEpochMs = index.toLong(),
                        updatedAtEpochMs = index.toLong(),
                        errorCode = "RECOVERY_REQUIRED"
                    )
                )
            )
        }

        val recentIds = dao.observeRecentOperations().first().map { it.operation.id }
        assertEquals(22, recentIds.size)
        assertTrue("old incomplete operations must remain visible beyond the latest 20", recentIds.contains("old-history-operation-1"))

        val historical = dao.getOperationWithItems("old-history-operation-1")

        assertEquals("old-history-operation-1", historical?.operation?.id)
        assertEquals(OperationStatus.RECOVERY_REQUIRED, historical?.operation?.status)
        assertEquals(1, historical?.items?.size)
        assertEquals("old-file-1.vltx", historical?.items?.single()?.originalDisplayName)
        assertEquals(OperationItemStatus.RECOVERY_REQUIRED, historical?.items?.single()?.status)
    }

    @Test
    fun insertOperationWithItemsRejectsEmptyItemListWithoutWritingParent() = runBlocking {
        val operation = VaultOperationEntity(
            id = "empty-operation",
            type = OperationType.LOCK,
            status = OperationStatus.PENDING,
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 1L
        )

        val result = runCatching {
            dao.insertOperationWithItems(operation, emptyList())
        }

        assertTrue(result.isFailure)
        assertNull(dao.getOperation(operation.id))
    }

    @Test
    fun roomEnablesForeignKeysAndReportsNoIntegrityViolations() = runBlocking {
        val foreignKeysEnabled = database.openHelper.writableDatabase
            .query("PRAGMA foreign_keys").use { cursor ->
                assertTrue(cursor.moveToFirst())
                cursor.getInt(0) == 1
            }
        assertTrue(foreignKeysEnabled)

        val violations = database.openHelper.writableDatabase
            .query("PRAGMA foreign_key_check").use { cursor -> cursor.count }
        assertEquals(0, violations)
    }

    @Test
    fun interruptedSourceDeletionJournalSurvivesDatabaseReopenAndRemainsDiscoverable() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val databaseName = "vaultix-source-deletion-restart-test.db"
        app.deleteDatabase(databaseName)
        database.close()
        database = Room.databaseBuilder(
            app,
            VaultixDatabase::class.java,
            databaseName
        ).allowMainThreadQueries().build()
        dao = database.vaultOperationDao()

        insert(
            OperationType.LOCK,
            OperationStatus.OUTPUT_VERIFIED,
            OperationItemStatus.OUTPUT_VERIFIED
        )
        assertTrue(dao.requestSourceDeletion(OPERATION_ID, ITEM_ID, 400L))

        database.close()
        database = Room.databaseBuilder(
            app,
            VaultixDatabase::class.java,
            databaseName
        ).allowMainThreadQueries().build()
        dao = database.vaultOperationDao()

        val requested = dao.getInterruptedSourceDeletionOperations()
        assertEquals(listOf(OPERATION_ID), requested.map { it.id })
        assertEquals(OperationStatus.SOURCE_DELETE_REQUESTED, dao.getOperation(OPERATION_ID)!!.status)
        assertEquals(OperationItemStatus.SOURCE_DELETE_REQUESTED, dao.getItem(ITEM_ID)!!.status)
        assertEquals(OUTPUT_URI, dao.getItem(ITEM_ID)!!.outputUri)

        assertTrue(dao.failSourceDeletion(OPERATION_ID, ITEM_ID, "SOURCE_DELETE_PROVIDER_REJECTED", 401L))
        database.close()
        database = Room.databaseBuilder(
            app,
            VaultixDatabase::class.java,
            databaseName
        ).allowMainThreadQueries().build()
        dao = database.vaultOperationDao()

        val retryable = dao.getInterruptedSourceDeletionOperations()
        assertEquals(listOf(OPERATION_ID), retryable.map { it.id })
        assertEquals(OperationStatus.SOURCE_DELETE_FAILED_RETRYABLE, dao.getOperation(OPERATION_ID)!!.status)
        assertEquals(OperationItemStatus.SOURCE_DELETE_FAILED_RETRYABLE, dao.getItem(ITEM_ID)!!.status)
        assertEquals(OUTPUT_URI, dao.getItem(ITEM_ID)!!.outputUri)
    }

    @Test
    fun startupLookupIncludesOnlyInterruptedLockSourceDeletionStates() = runBlocking {
        insert(
            OperationType.LOCK,
            OperationStatus.SOURCE_DELETE_REQUESTED,
            OperationItemStatus.SOURCE_DELETE_REQUESTED
        )
        assertEquals(listOf(OPERATION_ID), dao.getInterruptedSourceDeletionOperations().map { it.id })

        database.clearAllTables()
        insert(
            OperationType.LOCK,
            OperationStatus.SOURCE_DELETE_FAILED_RETRYABLE,
            OperationItemStatus.SOURCE_DELETE_FAILED_RETRYABLE
        )
        assertEquals(listOf(OPERATION_ID), dao.getInterruptedSourceDeletionOperations().map { it.id })

        database.clearAllTables()
        insert(
            OperationType.UNLOCK,
            OperationStatus.SOURCE_DELETE_REQUESTED,
            OperationItemStatus.SOURCE_DELETE_REQUESTED
        )
        assertTrue(dao.getInterruptedSourceDeletionOperations().isEmpty())

        database.clearAllTables()
        insert(OperationType.LOCK, OperationStatus.COMPLETED, OperationItemStatus.COMPLETED)
        assertTrue(dao.getInterruptedSourceDeletionOperations().isEmpty())
    }

    @Test
    fun roomCreatesAllJournalLookupIndexes() {
        val expected = setOf(
            "index_vault_operations_status",
            "index_vault_operations_createdAtEpochMs",
            "index_vault_operation_items_operationId",
            "index_vault_operation_items_status"
        )
        val actual = database.openHelper.writableDatabase
            .query("SELECT name FROM sqlite_master WHERE type = 'index'").use { cursor ->
                buildSet {
                    while (cursor.moveToNext()) add(cursor.getString(0))
                }
            }
        assertTrue(actual.containsAll(expected))
    }

    @Test
    fun enumConvertersPersistStableNamesForRecoveryStates() = runBlocking {
        insert(OperationType.UNLOCK, OperationStatus.RECOVERY_REQUIRED, OperationItemStatus.RECOVERY_REQUIRED)
        val rawOperation = database.openHelper.writableDatabase
            .query("SELECT type, status FROM vault_operations WHERE id = ?", arrayOf(OPERATION_ID))
            .use { cursor ->
                assertTrue(cursor.moveToFirst())
                cursor.getString(0) to cursor.getString(1)
            }
        val rawItemStatus = database.openHelper.writableDatabase
            .query("SELECT status FROM vault_operation_items WHERE id = ?", arrayOf(ITEM_ID))
            .use { cursor ->
                assertTrue(cursor.moveToFirst())
                cursor.getString(0)
            }
        assertEquals("UNLOCK", rawOperation.first)
        assertEquals("RECOVERY_REQUIRED", rawOperation.second)
        assertEquals("RECOVERY_REQUIRED", rawItemStatus)
    }

    companion object {
        private const val OPERATION_ID = "room-recovery-operation"
        private const val ITEM_ID = "room-recovery-item"
        private const val OUTPUT_URI = "content://media/external/file/9001"
    }
}