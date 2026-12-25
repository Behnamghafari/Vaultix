package ir.behnamghafari.vaultix.operations

import ir.behnamghafari.vaultix.data.VaultOperationEntity
import ir.behnamghafari.vaultix.data.VaultOperationItemEntity
import ir.behnamghafari.vaultix.storage.PendingMediaStoreGateway
import ir.behnamghafari.vaultix.storage.PendingMediaStoreRecovery
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.OutputStream

class InterruptedUnlockRecoveryTest {
    private class FakeJournal : InterruptedUnlockRecoveryJournal {
        var operation: VaultOperationEntity? = VaultOperationEntity(
            id = "op-1",
            type = OperationType.UNLOCK,
            status = OperationStatus.DECRYPTING,
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 2L
        )
        var items = listOf(
            VaultOperationItemEntity(
                id = "item-1",
                operationId = "op-1",
                sourceUri = "content://source/encrypted",
                outputUri = "content://media/external/file/42",
                originalDisplayName = "secret.txt",
                mimeType = "text/plain",
                expectedSizeBytes = 10L,
                status = OperationItemStatus.PROCESSING,
                createdAtEpochMs = 1L,
                updatedAtEpochMs = 2L
            )
        )
        var finishCalled = false
        var finishRecoveryCalled = false
        var unjournaledFinished = false
        var finishResult = true
        var finishRecoveryResult = true
        var finishedUri: String? = null

        override suspend fun getOperation(operationId: String) = operation
        override suspend fun getItems(operationId: String) = items
        override suspend fun finishPendingUnlockCleanup(
            operationId: String,
            itemId: String,
            expectedOutputUri: String,
            now: Long
        ): Boolean {
            finishCalled = true
            finishedUri = expectedOutputUri
            return finishResult
        }

        override suspend fun finishRecoveryRequiredUnlockCleanup(
            operationId: String,
            itemId: String,
            expectedOutputUri: String,
            now: Long
        ): Boolean {
            finishRecoveryCalled = true
            finishedUri = expectedOutputUri
            return finishRecoveryResult
        }

        override suspend fun finishUnjournaledOutputCleanup(
            operationId: String, itemId: String, now: Long
        ): Boolean {
            unjournaledFinished = true
            return finishResult
        }
    }

    private class FakeGateway : PendingMediaStoreGateway {
        var ownedPending = true
        var inspection = ir.behnamghafari.vaultix.storage.PendingOutputInspection.OWNED_PENDING
        var markerInspection = ir.behnamghafari.vaultix.storage.MarkerOutputInspection.UNSAFE_OR_UNKNOWN
        var markerUri: String? = null
        var deletedUri: String? = null
        override fun exists(displayName: String, relativePath: String) = false
        override fun createPending(displayName: String, mimeType: String, relativePath: String): String? = null
        override fun openOutput(uri: String): OutputStream? = null
        override fun publish(uri: String) = false
        override fun delete(uri: String): Boolean {
            deletedUri = uri
            return true
        }
        override fun isPendingOwnedBy(uri: String, packageName: String) = ownedPending
        override fun inspectPendingOutput(uri: String, packageName: String) = inspection
        override fun inspectPendingOutputByMarker(displayName: String, relativePath: String, packageName: String) = markerInspection
        override fun findPendingOwnedByMarker(displayName: String, relativePath: String, packageName: String) = markerUri
    }

    @Test
    fun cleansOnlyExactOwnedPendingUriThenMakesJournalRetryable() = runBlocking {
        val journal = FakeJournal()
        val gateway = FakeGateway()
        val recovery = InterruptedUnlockRecovery(
            journal,
            PendingMediaStoreRecovery(gateway, "ir.behnamghafari.vaultix"),
            now = { 99L }
        )

        val result = recovery.cleanupPendingOutputAndPrepareRetry("op-1")

        assertEquals(InterruptedUnlockRecoveryResult.CLEANED_AND_RETRYABLE, result)
        assertEquals("content://media/external/file/42", gateway.deletedUri)
        assertTrue(journal.finishCalled)
        assertEquals("content://media/external/file/42", journal.finishedUri)
    }

    @Test
    fun visibleOrUnownedOutputIsNeverDeletedOrMarkedRetryable() = runBlocking {
        val journal = FakeJournal()
        val gateway = FakeGateway().apply {
            ownedPending = false
            inspection = ir.behnamghafari.vaultix.storage.PendingOutputInspection.PRESENT_BUT_NOT_OWNED_OR_VISIBLE
        }
        val recovery = InterruptedUnlockRecovery(
            journal,
            PendingMediaStoreRecovery(gateway, "ir.behnamghafari.vaultix")
        )

        val result = recovery.cleanupPendingOutputAndPrepareRetry("op-1")

        assertEquals(InterruptedUnlockRecoveryResult.OUTPUT_NOT_CONFIRMED_SAFE_TO_DELETE, result)
        assertFalse(journal.finishCalled)
        assertEquals(null, gateway.deletedUri)
    }

    @Test
    fun alreadyMissingExactJournaledOutputStillMakesOperationRetryable() = runBlocking {
        val journal = FakeJournal()
        val gateway = FakeGateway().apply {
            inspection = ir.behnamghafari.vaultix.storage.PendingOutputInspection.MISSING
        }
        val recovery = InterruptedUnlockRecovery(
            journal,
            PendingMediaStoreRecovery(gateway, "ir.behnamghafari.vaultix"),
            now = { 100L }
        )

        val result = recovery.cleanupPendingOutputAndPrepareRetry("op-1")

        assertEquals(InterruptedUnlockRecoveryResult.CLEANED_AND_RETRYABLE, result)
        assertEquals(null, gateway.deletedUri)
        assertTrue(journal.finishCalled)
        assertEquals("content://media/external/file/42", journal.finishedUri)
    }

    @Test
    fun providerQueryFailureNeverDeletesOrClearsJournal() = runBlocking {
        val journal = FakeJournal()
        val gateway = FakeGateway().apply {
            inspection = ir.behnamghafari.vaultix.storage.PendingOutputInspection.UNKNOWN
        }
        val recovery = InterruptedUnlockRecovery(
            journal,
            PendingMediaStoreRecovery(gateway, "ir.behnamghafari.vaultix")
        )

        val result = recovery.cleanupPendingOutputAndPrepareRetry("op-1")

        assertEquals(InterruptedUnlockRecoveryResult.OUTPUT_NOT_CONFIRMED_SAFE_TO_DELETE, result)
        assertEquals(null, gateway.deletedUri)
        assertFalse(journal.finishCalled)
    }

    @Test
    fun visibleOrUnownedInspectionNeverDeletesOrClearsJournal() = runBlocking {
        val journal = FakeJournal()
        val gateway = FakeGateway().apply {
            inspection = ir.behnamghafari.vaultix.storage.PendingOutputInspection.PRESENT_BUT_NOT_OWNED_OR_VISIBLE
        }
        val recovery = InterruptedUnlockRecovery(
            journal,
            PendingMediaStoreRecovery(gateway, "ir.behnamghafari.vaultix")
        )

        val result = recovery.cleanupPendingOutputAndPrepareRetry("op-1")

        assertEquals(InterruptedUnlockRecoveryResult.OUTPUT_NOT_CONFIRMED_SAFE_TO_DELETE, result)
        assertEquals(null, gateway.deletedUri)
        assertFalse(journal.finishCalled)
    }

    @Test
    fun recoveryRequiredUnlockDeletesExactOwnedPendingOutputAndBecomesRetryable() = runBlocking {
        val journal = FakeJournal().apply {
            operation = operation!!.copy(status = OperationStatus.RECOVERY_REQUIRED)
            items = items.map { it.copy(status = OperationItemStatus.RECOVERY_REQUIRED) }
        }
        val gateway = FakeGateway()
        val recovery = InterruptedUnlockRecovery(
            journal,
            PendingMediaStoreRecovery(gateway, "ir.behnamghafari.vaultix"),
            now = { 101L }
        )

        val result = recovery.cleanupRecoveryRequiredUnlockAndPrepareRetry("op-1")

        assertEquals(InterruptedUnlockRecoveryResult.CLEANED_AND_RETRYABLE, result)
        assertEquals("content://media/external/file/42", gateway.deletedUri)
        assertTrue(journal.finishRecoveryCalled)
        assertEquals("content://media/external/file/42", journal.finishedUri)
        assertFalse(journal.finishCalled)
    }

    @Test
    fun recoveryRequiredUnlockWithAlreadyMissingOutputBecomesRetryable() = runBlocking {
        val journal = FakeJournal().apply {
            operation = operation!!.copy(status = OperationStatus.RECOVERY_REQUIRED)
            items = items.map { it.copy(status = OperationItemStatus.RECOVERY_REQUIRED) }
        }
        val gateway = FakeGateway().apply {
            inspection = ir.behnamghafari.vaultix.storage.PendingOutputInspection.MISSING
        }
        val recovery = InterruptedUnlockRecovery(
            journal,
            PendingMediaStoreRecovery(gateway, "ir.behnamghafari.vaultix")
        )

        val result = recovery.cleanupRecoveryRequiredUnlockAndPrepareRetry("op-1")

        assertEquals(InterruptedUnlockRecoveryResult.CLEANED_AND_RETRYABLE, result)
        assertEquals(null, gateway.deletedUri)
        assertTrue(journal.finishRecoveryCalled)
    }

    @Test
    fun recoveryRequiredUnlockLeavesVisibleOrUnknownOutputForManualRecovery() = runBlocking {
        val journal = FakeJournal().apply {
            operation = operation!!.copy(status = OperationStatus.RECOVERY_REQUIRED)
            items = items.map { it.copy(status = OperationItemStatus.RECOVERY_REQUIRED) }
        }
        val gateway = FakeGateway().apply {
            inspection = ir.behnamghafari.vaultix.storage.PendingOutputInspection.PRESENT_BUT_NOT_OWNED_OR_VISIBLE
        }
        val recovery = InterruptedUnlockRecovery(
            journal,
            PendingMediaStoreRecovery(gateway, "ir.behnamghafari.vaultix")
        )

        val result = recovery.cleanupRecoveryRequiredUnlockAndPrepareRetry("op-1")

        assertEquals(InterruptedUnlockRecoveryResult.OUTPUT_NOT_CONFIRMED_SAFE_TO_DELETE, result)
        assertEquals(null, gateway.deletedUri)
        assertFalse(journal.finishRecoveryCalled)
    }

    @Test
    fun recoveryRequiredUnlockWithoutJournaledOutputRemainsBlocked() = runBlocking {
        val journal = FakeJournal().apply {
            operation = operation!!.copy(status = OperationStatus.RECOVERY_REQUIRED)
            items = items.map { it.copy(status = OperationItemStatus.RECOVERY_REQUIRED, outputUri = null) }
        }
        val gateway = FakeGateway()
        val recovery = InterruptedUnlockRecovery(
            journal,
            PendingMediaStoreRecovery(gateway, "ir.behnamghafari.vaultix")
        )

        val result = recovery.cleanupRecoveryRequiredUnlockAndPrepareRetry("op-1")

        assertEquals(InterruptedUnlockRecoveryResult.OUTPUT_NOT_CONFIRMED_SAFE_TO_DELETE, result)
        assertEquals(null, gateway.deletedUri)
        assertFalse(journal.finishRecoveryCalled)
    }

    @Test
    fun unjournaledMissingMarkerMakesInterruptedDecryptionRetryable() = runBlocking {
        val journal = FakeJournal().apply { items = items.map { it.copy(outputUri = null) } }
        val gateway = FakeGateway().apply {
            markerInspection = ir.behnamghafari.vaultix.storage.MarkerOutputInspection.MISSING
        }
        val recovery = InterruptedUnlockRecovery(journal, PendingMediaStoreRecovery(gateway, "ir.behnamghafari.vaultix"))
        assertEquals(InterruptedUnlockRecoveryResult.CLEANED_AND_RETRYABLE,
            recovery.cleanupPendingOutputAndPrepareRetry("op-1"))
        assertTrue(journal.unjournaledFinished)
        assertEquals(null, gateway.deletedUri)
    }

    @Test
    fun unjournaledOwnedMarkerIsDeletedBeforeDecryptionRetry() = runBlocking {
        val journal = FakeJournal().apply { items = items.map { it.copy(outputUri = null) } }
        val gateway = FakeGateway().apply {
            markerInspection = ir.behnamghafari.vaultix.storage.MarkerOutputInspection.OWNED_PENDING
            markerUri = "content://media/external/file/42"
        }
        val recovery = InterruptedUnlockRecovery(journal, PendingMediaStoreRecovery(gateway, "ir.behnamghafari.vaultix"))
        assertEquals(InterruptedUnlockRecoveryResult.CLEANED_AND_RETRYABLE,
            recovery.cleanupPendingOutputAndPrepareRetry("op-1"))
        assertEquals("content://media/external/file/42", gateway.deletedUri)
        assertTrue(journal.unjournaledFinished)
    }

    @Test
    fun missingJournalOrWrongOperationDoesNotTouchStorage() = runBlocking {
        val journal = FakeJournal().apply { operation = null }
        val gateway = FakeGateway()
        val recovery = InterruptedUnlockRecovery(
            journal,
            PendingMediaStoreRecovery(gateway, "ir.behnamghafari.vaultix")
        )

        assertEquals(
            InterruptedUnlockRecoveryResult.OPERATION_NOT_FOUND,
            recovery.cleanupPendingOutputAndPrepareRetry("missing")
        )
        assertEquals(null, gateway.deletedUri)
        assertFalse(journal.finishCalled)
    }

    @Test
    fun failedJournalTransitionIsNotReportedAsRetryable() = runBlocking {
        val journal = FakeJournal().apply { finishResult = false }
        val gateway = FakeGateway()
        val recovery = InterruptedUnlockRecovery(
            journal,
            PendingMediaStoreRecovery(gateway, "ir.behnamghafari.vaultix")
        )

        assertEquals(
            InterruptedUnlockRecoveryResult.JOURNAL_CHANGED,
            recovery.cleanupPendingOutputAndPrepareRetry("op-1")
        )
        assertTrue(journal.finishCalled)
    }
}
