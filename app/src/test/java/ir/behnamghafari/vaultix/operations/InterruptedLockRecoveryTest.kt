package ir.behnamghafari.vaultix.operations

import ir.behnamghafari.vaultix.data.VaultOperationEntity
import ir.behnamghafari.vaultix.data.VaultOperationItemEntity
import ir.behnamghafari.vaultix.storage.PendingMediaStoreGateway
import ir.behnamghafari.vaultix.storage.PendingMediaStoreRecovery
import ir.behnamghafari.vaultix.storage.PendingOutputInspection
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.OutputStream

class InterruptedLockRecoveryTest {
    private class Journal : InterruptedLockRecoveryJournal {
        var operation: VaultOperationEntity? = VaultOperationEntity(
            "op-lock", OperationType.LOCK, OperationStatus.ENCRYPTING, 1L, 2L
        )
        var items = listOf(
            VaultOperationItemEntity(
                id = "item-lock", operationId = "op-lock",
                sourceUri = "content://source/document",
                outputUri = "content://media/external/file/71",
                originalDisplayName = "document.pdf", mimeType = "application/pdf",
                expectedSizeBytes = 100L, status = OperationItemStatus.PROCESSING,
                createdAtEpochMs = 1L, updatedAtEpochMs = 2L
            )
        )
        var pendingFinished = false
        var recoveryFinished = false
        var unjournaledFinished = false
        var finishResult = true

        override suspend fun getOperation(operationId: String) = operation
        override suspend fun getItems(operationId: String) = items
        override suspend fun finishPendingLockCleanup(
            operationId: String, itemId: String, expectedOutputUri: String, now: Long
        ): Boolean {
            pendingFinished = true
            return finishResult
        }
        override suspend fun finishRecoveryRequiredLockCleanup(
            operationId: String, itemId: String, expectedOutputUri: String, now: Long
        ): Boolean {
            recoveryFinished = true
            return finishResult
        }

        override suspend fun finishUnjournaledOutputCleanup(
            operationId: String, itemId: String, now: Long
        ): Boolean {
            unjournaledFinished = true
            return finishResult
        }
    }

    private class Gateway : PendingMediaStoreGateway {
        var inspection = PendingOutputInspection.OWNED_PENDING
        var markerInspection = ir.behnamghafari.vaultix.storage.MarkerOutputInspection.UNSAFE_OR_UNKNOWN
        var markerUri: String? = null
        var deleted: String? = null
        override fun exists(displayName: String, relativePath: String) = false
        override fun createPending(displayName: String, mimeType: String, relativePath: String): String? = null
        override fun openOutput(uri: String): OutputStream? = null
        override fun publish(uri: String) = false
        override fun delete(uri: String): Boolean { deleted = uri; return true }
        override fun isPendingOwnedBy(uri: String, packageName: String) =
            inspection == PendingOutputInspection.OWNED_PENDING
        override fun inspectPendingOutput(uri: String, packageName: String) = inspection
        override fun inspectPendingOutputByMarker(displayName: String, relativePath: String, packageName: String) = markerInspection
        override fun findPendingOwnedByMarker(displayName: String, relativePath: String, packageName: String) = markerUri
    }

    @Test
    fun interruptedEncryptionDeletesOnlyExactOwnedPendingOutputAndMakesRetryable() = runBlocking {
        val journal = Journal()
        val gateway = Gateway()
        val recovery = InterruptedLockRecovery(
            journal, PendingMediaStoreRecovery(gateway, "ir.behnamghafari.vaultix"), now = { 99L }
        )
        assertEquals(
            InterruptedLockRecoveryResult.CLEANED_AND_RETRYABLE,
            recovery.cleanupPendingOutputAndPrepareRetry("op-lock")
        )
        assertEquals("content://media/external/file/71", gateway.deleted)
        assertTrue(journal.pendingFinished)
        assertFalse(journal.recoveryFinished)
    }

    @Test
    fun visibleOrUnownedOutputIsNeverDeletedOrMadeRetryable() = runBlocking {
        val journal = Journal()
        val gateway = Gateway().apply {
            inspection = PendingOutputInspection.PRESENT_BUT_NOT_OWNED_OR_VISIBLE
        }
        val recovery = InterruptedLockRecovery(journal, PendingMediaStoreRecovery(gateway, "ir.behnamghafari.vaultix"))
        assertEquals(
            InterruptedLockRecoveryResult.OUTPUT_NOT_CONFIRMED_SAFE_TO_DELETE,
            recovery.cleanupPendingOutputAndPrepareRetry("op-lock")
        )
        assertEquals(null, gateway.deleted)
        assertFalse(journal.pendingFinished)
    }

    @Test
    fun alreadyMissingJournaledOutputCanBecomeRetryable() = runBlocking {
        val journal = Journal()
        val gateway = Gateway().apply { inspection = PendingOutputInspection.MISSING }
        val recovery = InterruptedLockRecovery(journal, PendingMediaStoreRecovery(gateway, "ir.behnamghafari.vaultix"))
        assertEquals(
            InterruptedLockRecoveryResult.CLEANED_AND_RETRYABLE,
            recovery.cleanupPendingOutputAndPrepareRetry("op-lock")
        )
        assertEquals(null, gateway.deleted)
        assertTrue(journal.pendingFinished)
    }

    @Test
    fun recoveryRequiredEncryptionIsReconciledConservatively() = runBlocking {
        val journal = Journal().apply {
            operation = operation!!.copy(status = OperationStatus.RECOVERY_REQUIRED)
            items = items.map { it.copy(status = OperationItemStatus.RECOVERY_REQUIRED) }
        }
        val gateway = Gateway()
        val recovery = InterruptedLockRecovery(journal, PendingMediaStoreRecovery(gateway, "ir.behnamghafari.vaultix"))
        assertEquals(
            InterruptedLockRecoveryResult.CLEANED_AND_RETRYABLE,
            recovery.cleanupRecoveryRequiredLockAndPrepareRetry("op-lock")
        )
        assertEquals("content://media/external/file/71", gateway.deleted)
        assertTrue(journal.recoveryFinished)
        assertFalse(journal.pendingFinished)
    }

    @Test
    fun unjournaledMissingMarkerMakesInterruptedEncryptionRetryable() = runBlocking {
        val journal = Journal().apply { items = items.map { it.copy(outputUri = null) } }
        val gateway = Gateway().apply {
            markerInspection = ir.behnamghafari.vaultix.storage.MarkerOutputInspection.MISSING
        }
        val recovery = InterruptedLockRecovery(journal, PendingMediaStoreRecovery(gateway, "ir.behnamghafari.vaultix"))
        assertEquals(InterruptedLockRecoveryResult.CLEANED_AND_RETRYABLE,
            recovery.cleanupPendingOutputAndPrepareRetry("op-lock"))
        assertTrue(journal.unjournaledFinished)
        assertEquals(null, gateway.deleted)
    }

    @Test
    fun unjournaledOwnedMarkerIsDeletedBeforeRetryTransition() = runBlocking {
        val journal = Journal().apply { items = items.map { it.copy(outputUri = null) } }
        val gateway = Gateway().apply {
            markerInspection = ir.behnamghafari.vaultix.storage.MarkerOutputInspection.OWNED_PENDING
            markerUri = "content://media/external/file/71"
        }
        val recovery = InterruptedLockRecovery(journal, PendingMediaStoreRecovery(gateway, "ir.behnamghafari.vaultix"))
        assertEquals(InterruptedLockRecoveryResult.CLEANED_AND_RETRYABLE,
            recovery.cleanupPendingOutputAndPrepareRetry("op-lock"))
        assertEquals("content://media/external/file/71", gateway.deleted)
        assertTrue(journal.unjournaledFinished)
    }

    @Test
    fun missingJournalUriAndUnknownProviderStateRemainBlocked() = runBlocking {
        val noUri = Journal().apply {
            items = items.map { it.copy(outputUri = null) }
        }
        val gateway = Gateway()
        val recovery = InterruptedLockRecovery(noUri, PendingMediaStoreRecovery(gateway, "ir.behnamghafari.vaultix"))
        assertEquals(
            InterruptedLockRecoveryResult.OUTPUT_NOT_CONFIRMED_SAFE_TO_DELETE,
            recovery.cleanupPendingOutputAndPrepareRetry("op-lock")
        )
        assertEquals(null, gateway.deleted)
        assertFalse(noUri.pendingFinished)

        val unknownGateway = Gateway().apply { inspection = PendingOutputInspection.UNKNOWN }
        val unknownRecovery = InterruptedLockRecovery(
            Journal(), PendingMediaStoreRecovery(unknownGateway, "ir.behnamghafari.vaultix")
        )
        assertEquals(
            InterruptedLockRecoveryResult.OUTPUT_NOT_CONFIRMED_SAFE_TO_DELETE,
            unknownRecovery.cleanupPendingOutputAndPrepareRetry("op-lock")
        )
        assertEquals(null, unknownGateway.deleted)
    }
}
