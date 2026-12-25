package ir.behnamghafari.vaultix.data

import androidx.room.Room
import ir.behnamghafari.vaultix.operations.OperationItemStatus
import ir.behnamghafari.vaultix.operations.OperationStatus
import ir.behnamghafari.vaultix.operations.OperationType
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class VaultOperationDeletionDaoTest {
    private lateinit var database: VaultixDatabase
    private lateinit var dao: VaultOperationDao

    @Before fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(), VaultixDatabase::class.java
        ).allowMainThreadQueries().build()
        dao = database.vaultOperationDao()
    }

    @After fun tearDown() { database.close() }

    private suspend fun insert(type: OperationType, status: OperationStatus, itemStatus: OperationItemStatus) {
        dao.insertOperationWithItems(
            VaultOperationEntity("op", type, status, 1L, 1L),
            listOf(VaultOperationItemEntity(
                id = "item", operationId = "op", sourceUri = "content://source/document/1",
                outputUri = "content://media/verified/1", originalDisplayName = "file.bin",
                mimeType = "application/octet-stream", expectedSizeBytes = 10L,
                status = itemStatus, createdAtEpochMs = 1L, updatedAtEpochMs = 1L
            ))
        )
    }


    @Test fun lockOutputVerificationMustBeJournaledBeforeDeletionRequest() = runBlocking {
        insert(OperationType.LOCK, OperationStatus.ENCRYPTING, OperationItemStatus.PROCESSING)
        assertTrue(dao.markLockOutputVerified("op", "item", 2L))
        assertEquals(OperationStatus.OUTPUT_VERIFIED, dao.getOperation("op")!!.status)
        assertEquals(OperationItemStatus.OUTPUT_VERIFIED, dao.getItem("item")!!.status)
        assertTrue(dao.requestSourceDeletion("op", "item", 3L))
    }

    @Test fun unlockOutputVerificationMustBeJournaledBeforeDeletionRequest() = runBlocking {
        insert(OperationType.UNLOCK, OperationStatus.DECRYPTING, OperationItemStatus.PROCESSING)
        assertTrue(dao.markUnlockOutputVerified("op", "item", 2L))
        assertEquals(OperationStatus.RESTORED_OUTPUT_VERIFIED, dao.getOperation("op")!!.status)
        assertEquals(OperationItemStatus.OUTPUT_VERIFIED, dao.getItem("item")!!.status)
        assertTrue(dao.requestEncryptedSourceDeletion("op", "item", 3L))
    }

    @Test fun outputCannotBeMarkedVerifiedWithoutJournaledOutputUri() = runBlocking {
        dao.insertOperationWithItems(
            VaultOperationEntity("op", OperationType.LOCK, OperationStatus.ENCRYPTING, 1L, 1L),
            listOf(VaultOperationItemEntity(
                id = "item", operationId = "op", sourceUri = "content://source/document/1",
                outputUri = null, originalDisplayName = "file.bin",
                mimeType = "application/octet-stream", expectedSizeBytes = 10L,
                status = OperationItemStatus.PROCESSING, createdAtEpochMs = 1L, updatedAtEpochMs = 1L
            ))
        )
        assertFalse(dao.markLockOutputVerified("op", "item", 2L))
        assertEquals(OperationStatus.ENCRYPTING, dao.getOperation("op")!!.status)
        assertEquals(OperationItemStatus.PROCESSING, dao.getItem("item")!!.status)
    }

    @Test fun lockDeletionIntentCanOnlyStartAfterVerifiedOutputAndUpdatesBothRows() = runBlocking {
        insert(OperationType.LOCK, OperationStatus.OUTPUT_VERIFIED, OperationItemStatus.OUTPUT_VERIFIED)
        assertTrue(dao.requestSourceDeletion("op", "item", 2L))
        assertEquals(OperationStatus.SOURCE_DELETE_REQUESTED, dao.getOperation("op")!!.status)
        assertEquals(OperationItemStatus.SOURCE_DELETE_REQUESTED, dao.getItem("item")!!.status)
    }

    @Test fun lockDeletionIntentCannotStartWhileEncryptionIsInProgress() = runBlocking {
        insert(OperationType.LOCK, OperationStatus.ENCRYPTING, OperationItemStatus.PROCESSING)
        assertFalse(dao.requestSourceDeletion("op", "item", 2L))
        assertEquals(OperationStatus.ENCRYPTING, dao.getOperation("op")!!.status)
        assertEquals(OperationItemStatus.PROCESSING, dao.getItem("item")!!.status)
    }

    @Test fun lockDeletionFailureIsRetryableWithoutRepeatingEncryption() = runBlocking {
        insert(OperationType.LOCK, OperationStatus.OUTPUT_VERIFIED, OperationItemStatus.OUTPUT_VERIFIED)
        assertTrue(dao.requestSourceDeletion("op", "item", 2L))
        assertTrue(dao.failSourceDeletion("op", "item", "SOURCE_DELETE_FAILED", 3L))
        assertEquals(OperationStatus.SOURCE_DELETE_FAILED_RETRYABLE, dao.getOperation("op")!!.status)
        assertEquals(OperationItemStatus.SOURCE_DELETE_FAILED_RETRYABLE, dao.getItem("item")!!.status)
        assertTrue(dao.requestSourceDeletion("op", "item", 4L))
        assertEquals(OperationStatus.SOURCE_DELETE_REQUESTED, dao.getOperation("op")!!.status)
    }

    @Test fun lockCompletesOnlyAfterSourceRemovalWasJournaled() = runBlocking {
        insert(OperationType.LOCK, OperationStatus.OUTPUT_VERIFIED, OperationItemStatus.OUTPUT_VERIFIED)
        assertFalse(dao.completeLockAfterSourceRemoval("op", "item", 2L))
        assertTrue(dao.requestSourceDeletion("op", "item", 3L))
        assertTrue(dao.markSourceRemoved("op", "item", 4L))
        assertTrue(dao.completeLockAfterSourceRemoval("op", "item", 5L))
        assertEquals(OperationStatus.COMPLETED, dao.getOperation("op")!!.status)
        assertEquals(OperationItemStatus.COMPLETED, dao.getItem("item")!!.status)
    }

    @Test fun unlockDeletionIntentAndCompletionUseSeparateEncryptedSourceStates() = runBlocking {
        insert(OperationType.UNLOCK, OperationStatus.RESTORED_OUTPUT_VERIFIED, OperationItemStatus.OUTPUT_VERIFIED)
        assertTrue(dao.requestEncryptedSourceDeletion("op", "item", 2L))
        assertEquals(OperationStatus.ENCRYPTED_SOURCE_DELETE_REQUESTED, dao.getOperation("op")!!.status)
        assertTrue(dao.markEncryptedSourceRemoved("op", "item", 3L))
        assertTrue(dao.completeUnlockAfterSourceRemoval("op", "item", 4L))
        assertEquals(OperationStatus.COMPLETED, dao.getOperation("op")!!.status)
        assertEquals(OperationItemStatus.COMPLETED, dao.getItem("item")!!.status)
    }

    @Test fun unlockDeletionFailureCanRetryWithoutDecryptingAgain() = runBlocking {
        insert(OperationType.UNLOCK, OperationStatus.RESTORED_OUTPUT_VERIFIED, OperationItemStatus.OUTPUT_VERIFIED)
        assertTrue(dao.requestEncryptedSourceDeletion("op", "item", 2L))
        assertTrue(dao.failEncryptedSourceDeletion("op", "item", "ENCRYPTED_SOURCE_DELETE_FAILED", 3L))
        assertEquals(OperationStatus.ENCRYPTED_SOURCE_DELETE_FAILED_RETRYABLE, dao.getOperation("op")!!.status)
        assertEquals(OperationItemStatus.ENCRYPTED_SOURCE_DELETE_FAILED_RETRYABLE, dao.getItem("item")!!.status)
        assertTrue(dao.requestEncryptedSourceDeletion("op", "item", 4L))
    }

    @Test fun lockTransitionsRejectUnlockRows() = runBlocking {
        insert(OperationType.UNLOCK, OperationStatus.RESTORED_OUTPUT_VERIFIED, OperationItemStatus.OUTPUT_VERIFIED)
        assertFalse(dao.requestSourceDeletion("op", "item", 2L))
        assertEquals(OperationStatus.RESTORED_OUTPUT_VERIFIED, dao.getOperation("op")!!.status)
    }

    @Test fun historyKeepsEveryIncompleteOperationBeyondTheRecentTwenty() = runBlocking {
        repeat(21) { index ->
            val timestamp = 10L + index
            dao.insertOperationWithItems(
                VaultOperationEntity("completed-$index", OperationType.LOCK, OperationStatus.COMPLETED, timestamp, timestamp),
                listOf(VaultOperationItemEntity(
                    id = "completed-item-$index", operationId = "completed-$index",
                    sourceUri = "content://source/$index", outputUri = "content://media/$index",
                    originalDisplayName = "completed-$index.bin", mimeType = "application/octet-stream",
                    expectedSizeBytes = 1L, status = OperationItemStatus.COMPLETED,
                    createdAtEpochMs = timestamp, updatedAtEpochMs = timestamp
                ))
            )
        }
        dao.insertOperationWithItems(
            VaultOperationEntity("old-source-recovery", OperationType.LOCK, OperationStatus.SOURCE_DELETE_REQUESTED, 1L, 1L),
            listOf(VaultOperationItemEntity(
                id = "old-source-recovery-item", operationId = "old-source-recovery",
                sourceUri = "content://source/old", outputUri = "content://media/old",
                originalDisplayName = "old-source.bin", mimeType = "application/octet-stream",
                expectedSizeBytes = 1L, status = OperationItemStatus.SOURCE_DELETE_REQUESTED,
                createdAtEpochMs = 1L, updatedAtEpochMs = 1L
            ))
        )
        dao.insertOperationWithItems(
            VaultOperationEntity("old-manual-review", OperationType.UNLOCK, OperationStatus.RECOVERY_REQUIRED, 2L, 2L),
            listOf(VaultOperationItemEntity(
                id = "old-manual-review-item", operationId = "old-manual-review",
                sourceUri = "content://source/review", outputUri = "content://media/review",
                originalDisplayName = "review.vltx", mimeType = "application/octet-stream",
                expectedSizeBytes = 1L, status = OperationItemStatus.RECOVERY_REQUIRED,
                createdAtEpochMs = 2L, updatedAtEpochMs = 2L
            ))
        )
        val history = dao.observeRecentOperations().first()
        val ids = history.map { it.operation.id }.toSet()
        assertEquals(22, history.size)
        assertTrue(ids.contains("old-source-recovery"))
        assertTrue(ids.contains("old-manual-review"))
        assertTrue(ids.contains("completed-20"))
        assertFalse(ids.contains("completed-0"))
    }

}
