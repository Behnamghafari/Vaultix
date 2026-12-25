package ir.behnamghafari.vaultix.operations

import androidx.room.Room
import ir.behnamghafari.vaultix.data.VaultOperationDao
import ir.behnamghafari.vaultix.data.VaultOperationEntity
import ir.behnamghafari.vaultix.data.VaultOperationItemEntity
import ir.behnamghafari.vaultix.data.VaultixDatabase
import ir.behnamghafari.vaultix.storage.SafSourceDeletionResult
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class VerifiedSafSourceDeletionWorkflowTest {
    private lateinit var database: VaultixDatabase
    private lateinit var dao: VaultOperationDao
    private val source = "content://com.android.externalstorage.documents/document/primary%3ADocuments%2Fsource.pdf"
    private val output = "content://media/verified/1"

    @Before fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(), VaultixDatabase::class.java
        ).allowMainThreadQueries().build()
        dao = database.vaultOperationDao()
    }

    @After fun tearDown() { database.close() }

    private suspend fun insert(outputUri: String? = output) {
        dao.insertOperationWithItems(
            VaultOperationEntity("op", OperationType.LOCK, OperationStatus.ENCRYPTING, 1L, 1L),
            listOf(VaultOperationItemEntity(
                id = "item", operationId = "op", sourceUri = source, outputUri = outputUri,
                originalDisplayName = "source.pdf", mimeType = "application/pdf",
                expectedSizeBytes = 10L, status = OperationItemStatus.PROCESSING,
                createdAtEpochMs = 1L, updatedAtEpochMs = 1L
            ))
        )
    }

    @Test fun deletesOnlyAfterVerifiedOutputAndCompletesJournal() = runBlocking {
        insert()
        var deletedUri: String? = null
        val workflow = VerifiedSafSourceDeletionWorkflow(
            dao, SafSourceDocumentDeleter { uri ->
                deletedUri = uri
                SafSourceDeletionResult.DELETED
            }, now = { 2L }
        )
        val result = workflow.deleteAfterVerifiedPublication("op", "item", source)
        assertEquals(VerifiedSafDeletionState.COMPLETED, result.state)
        assertEquals(source, deletedUri)
        assertEquals(OperationStatus.COMPLETED, dao.getOperation("op")!!.status)
        assertEquals(OperationItemStatus.COMPLETED, dao.getItem("item")!!.status)
    }

    @Test fun rejectedDeleteKeepsSourceAndVerifiedOutputRetryable() = runBlocking {
        insert()
        val workflow = VerifiedSafSourceDeletionWorkflow(
            dao, SafSourceDocumentDeleter { SafSourceDeletionResult.PERMISSION_REVOKED },
            now = { 2L }
        )
        val result = workflow.deleteAfterVerifiedPublication("op", "item", source)
        assertEquals(VerifiedSafDeletionState.SOURCE_RETAINED_RETRYABLE, result.state)
        assertEquals(OperationStatus.SOURCE_DELETE_FAILED_RETRYABLE, dao.getOperation("op")!!.status)
        assertEquals(OperationItemStatus.SOURCE_DELETE_FAILED_RETRYABLE, dao.getItem("item")!!.status)
        assertEquals(output, dao.getItem("item")!!.outputUri)
    }

    @Test fun missingOutputUriNeverCallsDeleter() = runBlocking {
        insert(outputUri = null)
        var called = false
        val workflow = VerifiedSafSourceDeletionWorkflow(
            dao, SafSourceDocumentDeleter { called = true; SafSourceDeletionResult.DELETED },
            now = { 2L }
        )
        val result = workflow.deleteAfterVerifiedPublication("op", "item", source)
        assertEquals(VerifiedSafDeletionState.SOURCE_URI_MISMATCH, result.state)
        assertFalse(called)
        assertEquals(OperationStatus.ENCRYPTING, dao.getOperation("op")!!.status)
    }

    @Test fun mismatchedSourceUriNeverCallsDeleter() = runBlocking {
        insert()
        var called = false
        val workflow = VerifiedSafSourceDeletionWorkflow(
            dao, SafSourceDocumentDeleter { called = true; SafSourceDeletionResult.DELETED },
            now = { 2L }
        )
        val result = workflow.deleteAfterVerifiedPublication(
            "op", "item", "content://another.provider/document/other"
        )
        assertEquals(VerifiedSafDeletionState.SOURCE_URI_MISMATCH, result.state)
        assertFalse(called)
        assertEquals(OperationStatus.ENCRYPTING, dao.getOperation("op")!!.status)
    }

    @Test fun alreadyMissingSourceIsJournaledAsRemovedOnlyAfterVerifiedOutput() = runBlocking {
        insert()
        val workflow = VerifiedSafSourceDeletionWorkflow(
            dao, SafSourceDocumentDeleter { SafSourceDeletionResult.SOURCE_MISSING },
            now = { 2L }
        )
        val result = workflow.deleteAfterVerifiedPublication("op", "item", source)
        assertEquals(VerifiedSafDeletionState.SOURCE_ALREADY_MISSING, result.state)
        assertEquals(OperationStatus.COMPLETED, dao.getOperation("op")!!.status)
    }

    @Test fun retryAfterDeleteFailureDoesNotRepeatEncryptionOrVerification() = runBlocking {
        insert()
        var attempts = 0
        val workflow = VerifiedSafSourceDeletionWorkflow(
            dao, SafSourceDocumentDeleter {
                attempts++
                if (attempts == 1) SafSourceDeletionResult.PROVIDER_REJECTED
                else SafSourceDeletionResult.DELETED
            }, now = { 2L }
        )

        val first = workflow.deleteAfterVerifiedPublication("op", "item", source)
        assertEquals(VerifiedSafDeletionState.SOURCE_RETAINED_RETRYABLE, first.state)
        assertEquals(OperationStatus.SOURCE_DELETE_FAILED_RETRYABLE, dao.getOperation("op")!!.status)

        val second = workflow.deleteAfterVerifiedPublication("op", "item", source)
        assertEquals(VerifiedSafDeletionState.COMPLETED, second.state)
        assertEquals(2, attempts)
        assertEquals(OperationStatus.COMPLETED, dao.getOperation("op")!!.status)
    }

    @Test fun unlockJournalCannotEnterLockSourceDeletionWorkflow() = runBlocking {
        dao.insertOperationWithItems(
            VaultOperationEntity("op", OperationType.UNLOCK, OperationStatus.DECRYPTING, 1L, 1L),
            listOf(VaultOperationItemEntity(
                id = "item", operationId = "op", sourceUri = source, outputUri = output,
                originalDisplayName = "source.vlt", mimeType = "application/octet-stream",
                expectedSizeBytes = 10L, status = OperationItemStatus.PROCESSING,
                createdAtEpochMs = 1L, updatedAtEpochMs = 1L
            ))
        )
        var called = false
        val workflow = VerifiedSafSourceDeletionWorkflow(
            dao, SafSourceDocumentDeleter { called = true; SafSourceDeletionResult.DELETED },
            now = { 2L }
        )

        val result = workflow.deleteAfterVerifiedPublication("op", "item", source)

        assertEquals(VerifiedSafDeletionState.SOURCE_URI_MISMATCH, result.state)
        assertFalse(called)
        assertEquals(OperationStatus.DECRYPTING, dao.getOperation("op")!!.status)
    }

}
