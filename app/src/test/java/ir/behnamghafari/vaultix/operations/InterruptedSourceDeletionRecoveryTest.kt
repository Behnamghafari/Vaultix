package ir.behnamghafari.vaultix.operations

import ir.behnamghafari.vaultix.data.VaultOperationEntity
import ir.behnamghafari.vaultix.data.VaultOperationItemEntity
import ir.behnamghafari.vaultix.storage.SafSourceDeletionResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InterruptedSourceDeletionRecoveryTest {
    private val sourceUri = "content://com.android.externalstorage.documents/document/primary%3ADocuments%2Fsource.txt"
    private val outputUri = "content://media/external/file/91"

    private class Journal(
        var operation: VaultOperationEntity = VaultOperationEntity(
            id = "op-lock",
            type = OperationType.LOCK,
            status = OperationStatus.SOURCE_DELETE_REQUESTED,
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 1L
        ),
        var items: List<VaultOperationItemEntity> = listOf(
            VaultOperationItemEntity(
                id = "item-lock",
                operationId = "op-lock",
                sourceUri = "content://com.android.externalstorage.documents/document/primary%3ADocuments%2Fsource.txt",
                outputUri = "content://media/external/file/91",
                originalDisplayName = "source.txt",
                mimeType = "text/plain",
                expectedSizeBytes = 12L,
                status = OperationItemStatus.SOURCE_DELETE_REQUESTED,
                createdAtEpochMs = 1L,
                updatedAtEpochMs = 1L
            )
        )
    ) : InterruptedSourceDeletionJournal {
        var requestCount = 0
        var removed = false
        var completed = false
        var failureCode: String? = null

        override suspend fun getOperation(operationId: String) = operation.takeIf { it.id == operationId }
        override suspend fun getItems(operationId: String) = items.filter { it.operationId == operationId }

        override suspend fun requestSourceDeletion(operationId: String, itemId: String, now: Long): Boolean {
            if (operation.status != OperationStatus.SOURCE_DELETE_FAILED_RETRYABLE ||
                items.singleOrNull()?.status != OperationItemStatus.SOURCE_DELETE_FAILED_RETRYABLE
            ) return false
            requestCount++
            operation = operation.copy(status = OperationStatus.SOURCE_DELETE_REQUESTED, updatedAtEpochMs = now)
            items = items.map { it.copy(status = OperationItemStatus.SOURCE_DELETE_REQUESTED, updatedAtEpochMs = now) }
            return true
        }

        override suspend fun markSourceRemoved(operationId: String, itemId: String, now: Long): Boolean {
            if (operation.status != OperationStatus.SOURCE_DELETE_REQUESTED) return false
            removed = true
            operation = operation.copy(status = OperationStatus.SOURCE_REMOVED, updatedAtEpochMs = now)
            items = items.map { it.copy(status = OperationItemStatus.SOURCE_REMOVED, updatedAtEpochMs = now) }
            return true
        }

        override suspend fun completeLockAfterSourceRemoval(operationId: String, itemId: String, now: Long): Boolean {
            if (operation.status != OperationStatus.SOURCE_REMOVED) return false
            completed = true
            operation = operation.copy(status = OperationStatus.COMPLETED, updatedAtEpochMs = now)
            items = items.map { it.copy(status = OperationItemStatus.COMPLETED, updatedAtEpochMs = now) }
            return true
        }

        override suspend fun failSourceDeletion(
            operationId: String, itemId: String, errorCode: String, now: Long
        ): Boolean {
            if (operation.status != OperationStatus.SOURCE_DELETE_REQUESTED) return false
            failureCode = errorCode
            operation = operation.copy(
                status = OperationStatus.SOURCE_DELETE_FAILED_RETRYABLE,
                updatedAtEpochMs = now,
                errorCode = errorCode
            )
            items = items.map {
                it.copy(status = OperationItemStatus.SOURCE_DELETE_FAILED_RETRYABLE, updatedAtEpochMs = now, errorCode = errorCode)
            }
            return true
        }
    }

    @Test
    fun unverifiedOutputNeverInvokesSourceDeleter() = runBlocking {
        val journal = Journal()
        var deleteCalled = false
        val recovery = InterruptedSourceDeletionRecovery(
            journal,
            outputVerifier = { _, _ -> false },
            sourceDeleter = { deleteCalled = true; SafSourceDeletionResult.DELETED }
        )
        val result = recovery.resume("op-lock", byteArrayOf(1, 2, 3))
        assertEquals(InterruptedSourceDeletionState.OUTPUT_NOT_VERIFIED, result.state)
        assertFalse(deleteCalled)
        assertFalse(journal.completed)
    }

    @Test
    fun requestedDeletionResumesOnlyAfterOutputAuthentication() = runBlocking {
        val journal = Journal()
        var verifiedUri: String? = null
        var deletedUri: String? = null
        val recovery = InterruptedSourceDeletionRecovery(
            journal,
            outputVerifier = { uri, password ->
                verifiedUri = uri
                password.contentEquals(byteArrayOf(1, 2, 3))
            },
            sourceDeleter = { uri -> deletedUri = uri; SafSourceDeletionResult.DELETED },
            now = { 42L }
        )
        val result = recovery.resume("op-lock", byteArrayOf(1, 2, 3))
        assertEquals(InterruptedSourceDeletionState.COMPLETED, result.state)
        assertEquals(outputUri, verifiedUri)
        assertEquals(sourceUri, deletedUri)
        assertTrue(journal.removed)
        assertTrue(journal.completed)
        assertEquals(0, journal.requestCount)
    }

    @Test
    fun alreadyMissingSourceCompletesOnlyWithVerifiedOutput() = runBlocking {
        val journal = Journal()
        val recovery = InterruptedSourceDeletionRecovery(
            journal,
            outputVerifier = { _, _ -> true },
            sourceDeleter = { SafSourceDeletionResult.SOURCE_MISSING }
        )
        val result = recovery.resume("op-lock", byteArrayOf(9))
        assertEquals(InterruptedSourceDeletionState.SOURCE_ALREADY_MISSING, result.state)
        assertTrue(journal.completed)
    }

    @Test
    fun retryableFailureReentersRequestedStateAndKeepsSource() = runBlocking {
        val journal = Journal().apply {
            operation = operation.copy(status = OperationStatus.SOURCE_DELETE_FAILED_RETRYABLE)
            items = items.map { it.copy(status = OperationItemStatus.SOURCE_DELETE_FAILED_RETRYABLE) }
        }
        val recovery = InterruptedSourceDeletionRecovery(
            journal,
            outputVerifier = { _, _ -> true },
            sourceDeleter = { SafSourceDeletionResult.PROVIDER_REJECTED },
            now = { 50L }
        )
        val result = recovery.resume("op-lock", byteArrayOf(7))
        assertEquals(InterruptedSourceDeletionState.SOURCE_RETAINED_RETRYABLE, result.state)
        assertEquals(1, journal.requestCount)
        assertEquals("SOURCE_DELETE_PROVIDER_REJECTED", journal.failureCode)
        assertFalse(journal.removed)
        assertFalse(journal.completed)
    }

    @Test
    fun unlockAndMalformedJournalAreRejectedBeforeVerification() = runBlocking {
        val unlockJournal = Journal().apply {
            operation = operation.copy(type = OperationType.UNLOCK)
        }
        var verifyCalled = false
        val recovery = InterruptedSourceDeletionRecovery(
            unlockJournal,
            outputVerifier = { _, _ -> verifyCalled = true; true },
            sourceDeleter = { SafSourceDeletionResult.DELETED }
        )
        assertEquals(
            InterruptedSourceDeletionState.UNSUPPORTED_OPERATION,
            recovery.resume("op-lock", byteArrayOf(1)).state
        )
        assertFalse(verifyCalled)

        val missingOutput = Journal().apply {
            items = items.map { it.copy(outputUri = null) }
        }
        val malformedRecovery = InterruptedSourceDeletionRecovery(
            missingOutput,
            outputVerifier = { _, _ -> verifyCalled = true; true },
            sourceDeleter = { SafSourceDeletionResult.DELETED }
        )
        assertEquals(
            InterruptedSourceDeletionState.JOURNAL_REJECTED,
            malformedRecovery.resume("op-lock", byteArrayOf(1)).state
        )
        assertFalse(verifyCalled)
    }
    @Test
    fun cancellationIsPropagatedInsteadOfBeingConvertedToRecoveryFailure() = runBlocking {
        var verificationCancelled = false
        val verificationRecovery = InterruptedSourceDeletionRecovery(
            Journal(),
            outputVerifier = { _, _ -> throw CancellationException("verification cancelled") },
            sourceDeleter = { SafSourceDeletionResult.DELETED }
        )
        try {
            verificationRecovery.resume("op-lock", byteArrayOf(1))
        } catch (_: CancellationException) {
            verificationCancelled = true
        }
        assertTrue(verificationCancelled)

        var deletionCancelled = false
        val deletionJournal = Journal()
        val deletionRecovery = InterruptedSourceDeletionRecovery(
            deletionJournal,
            outputVerifier = { _, _ -> true },
            sourceDeleter = { throw CancellationException("provider call cancelled") }
        )
        try {
            deletionRecovery.resume("op-lock", byteArrayOf(1))
        } catch (_: CancellationException) {
            deletionCancelled = true
        }
        assertTrue(deletionCancelled)
        assertFalse(deletionJournal.completed)
    }


    @Test
    fun wrongPasswordNeverInvokesSourceDeleterOrChangesJournal() = runBlocking {
        val journal = Journal()
        var deleteCalled = false
        val recovery = InterruptedSourceDeletionRecovery(
            journal,
            outputVerifier = { _, password -> password.contentEquals(byteArrayOf(4, 5, 6)) },
            sourceDeleter = { deleteCalled = true; SafSourceDeletionResult.DELETED }
        )
        val result = recovery.resume("op-lock", byteArrayOf(1, 2, 3))
        assertEquals(InterruptedSourceDeletionState.OUTPUT_NOT_VERIFIED, result.state)
        assertFalse(deleteCalled)
        assertFalse(journal.removed)
        assertFalse(journal.completed)
        assertEquals(OperationStatus.SOURCE_DELETE_REQUESTED, journal.operation.status)
    }

    @Test
    fun verifierIoFailureIsFailClosed() = runBlocking {
        val journal = Journal()
        var deleteCalled = false
        val recovery = InterruptedSourceDeletionRecovery(
            journal,
            outputVerifier = { _, _ -> throw java.io.IOException("output temporarily unavailable") },
            sourceDeleter = { deleteCalled = true; SafSourceDeletionResult.DELETED }
        )
        val result = recovery.resume("op-lock", byteArrayOf(1))
        assertEquals(InterruptedSourceDeletionState.OUTPUT_NOT_VERIFIED, result.state)
        assertFalse(deleteCalled)
        assertFalse(journal.completed)
    }

    @Test
    fun permissionRevocationDuringDeletionIsJournaledAsRetryable() = runBlocking {
        val journal = Journal()
        val recovery = InterruptedSourceDeletionRecovery(
            journal,
            outputVerifier = { _, _ -> true },
            sourceDeleter = { throw SecurityException("permission revoked") },
            now = { 60L }
        )
        val result = recovery.resume("op-lock", byteArrayOf(1))
        assertEquals(InterruptedSourceDeletionState.SOURCE_RETAINED_RETRYABLE, result.state)
        assertEquals(SafSourceDeletionResult.PERMISSION_REVOKED, result.deletionResult)
        assertEquals("SOURCE_DELETE_PERMISSION_REVOKED", journal.failureCode)
        assertFalse(journal.removed)
        assertFalse(journal.completed)
    }

    @Test
    fun providerRuntimeFailureIsJournaledAsRetryable() = runBlocking {
        val journal = Journal()
        val recovery = InterruptedSourceDeletionRecovery(
            journal,
            outputVerifier = { _, _ -> true },
            sourceDeleter = { throw IllegalStateException("provider unavailable") },
            now = { 61L }
        )
        val result = recovery.resume("op-lock", byteArrayOf(1))
        assertEquals(InterruptedSourceDeletionState.SOURCE_RETAINED_RETRYABLE, result.state)
        assertEquals(SafSourceDeletionResult.PROVIDER_UNAVAILABLE, result.deletionResult)
        assertEquals("SOURCE_DELETE_PROVIDER_UNAVAILABLE", journal.failureCode)
        assertFalse(journal.removed)
        assertFalse(journal.completed)
    }

    @Test
    fun inconsistentRetryJournalIsRejectedBeforeOutputVerification() = runBlocking {
        val journal = Journal().apply {
            operation = operation.copy(status = OperationStatus.SOURCE_DELETE_FAILED_RETRYABLE)
            items = items.map { it.copy(status = OperationItemStatus.SOURCE_DELETE_REQUESTED) }
        }
        var verifyCalled = false
        var deleteCalled = false
        val recovery = InterruptedSourceDeletionRecovery(
            journal,
            outputVerifier = { _, _ -> verifyCalled = true; true },
            sourceDeleter = { deleteCalled = true; SafSourceDeletionResult.DELETED }
        )
        val result = recovery.resume("op-lock", byteArrayOf(1))
        assertEquals(InterruptedSourceDeletionState.JOURNAL_REJECTED, result.state)
        assertFalse(verifyCalled)
        assertFalse(deleteCalled)
        assertFalse(journal.removed)
        assertFalse(journal.completed)
    }

}
