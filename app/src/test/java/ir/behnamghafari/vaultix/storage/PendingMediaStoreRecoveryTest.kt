package ir.behnamghafari.vaultix.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.OutputStream

class PendingMediaStoreRecoveryTest {
    private class FakeGateway : PendingMediaStoreGateway {
        var ownedPending = false
        var deleteResult = true
        var deletedUri: String? = null
        var inspectedUri: String? = null
        var inspectedPackage: String? = null
        var markerInspection = MarkerOutputInspection.UNSAFE_OR_UNKNOWN
        var markerUri: String? = null

        override fun exists(displayName: String, relativePath: String) = false
        override fun createPending(displayName: String, mimeType: String, relativePath: String) = null
        override fun openOutput(uri: String): OutputStream? = null
        override fun publish(uri: String) = false
        override fun delete(uri: String): Boolean {
            deletedUri = uri
            return deleteResult
        }
        override fun inspectPendingOutput(uri: String, packageName: String): PendingOutputInspection {
            inspectedUri = uri
            inspectedPackage = packageName
            return if (ownedPending) PendingOutputInspection.OWNED_PENDING
            else PendingOutputInspection.UNKNOWN
        }
        override fun inspectPendingOutputByMarker(displayName: String, relativePath: String, packageName: String) = markerInspection
        override fun findPendingOwnedByMarker(displayName: String, relativePath: String, packageName: String) = markerUri
        override fun isPendingOwnedBy(uri: String, packageName: String): Boolean {
            inspectedUri = uri
            inspectedPackage = packageName
            return ownedPending
        }
    }

    @Test
    fun deletesOnlyExactJournaledUriAfterProviderConfirmsPendingOwnership() {
        val gateway = FakeGateway().apply { ownedPending = true }
        val recovery = PendingMediaStoreRecovery(gateway, "ir.behnamghafari.vaultix")

        assertTrue(recovery.cleanupJournaledPendingOutput("content://media/external/file/42"))
        assertEquals("content://media/external/file/42", gateway.inspectedUri)
        assertEquals("ir.behnamghafari.vaultix", gateway.inspectedPackage)
        assertEquals("content://media/external/file/42", gateway.deletedUri)
    }

    @Test
    fun neverDeletesVisibleOrUnownedOutput() {
        val gateway = FakeGateway().apply { ownedPending = false }
        val recovery = PendingMediaStoreRecovery(gateway, "ir.behnamghafari.vaultix")

        assertFalse(recovery.cleanupJournaledPendingOutput("content://media/external/file/42"))
        assertEquals(null, gateway.deletedUri)
    }

    @Test
    fun rejectsMissingMalformedAndNonContentUrisBeforeProviderAccess() {
        val gateway = FakeGateway().apply { ownedPending = true }
        val recovery = PendingMediaStoreRecovery(gateway, "ir.behnamghafari.vaultix")

        assertFalse(recovery.cleanupJournaledPendingOutput(null))
        assertFalse(recovery.cleanupJournaledPendingOutput("not-a-uri"))
        assertFalse(recovery.cleanupJournaledPendingOutput("file:///data/output.vltx"))
        assertEquals(null, gateway.inspectedUri)
        assertEquals(null, gateway.deletedUri)
    }

    @Test
    fun unjournaledMarkerConfirmedMissingIsSafeToReconcile() {
        val gateway = FakeGateway().apply { markerInspection = MarkerOutputInspection.MISSING }
        val recovery = PendingMediaStoreRecovery(gateway, "ir.behnamghafari.vaultix")
        assertEquals(
            JournaledOutputCleanupResult.ALREADY_MISSING,
            recovery.reconcileUnjournaledPendingOutput("item-1", "Documents/Vaultix/")
        )
        assertEquals(null, gateway.deletedUri)
    }

    @Test
    fun unjournaledMarkerDeletesOnlyExactOwnedPendingUri() {
        val gateway = FakeGateway().apply {
            markerInspection = MarkerOutputInspection.OWNED_PENDING
            markerUri = "content://media/external/file/91"
            ownedPending = true
        }
        val recovery = PendingMediaStoreRecovery(gateway, "ir.behnamghafari.vaultix")
        assertEquals(
            JournaledOutputCleanupResult.DELETED,
            recovery.reconcileUnjournaledPendingOutput("item-1", "Documents/Vaultix/")
        )
        assertEquals("content://media/external/file/91", gateway.deletedUri)
    }

    @Test
    fun unjournaledMarkerQueryFailureOrUnsafeRowNeverDeletes() {
        val gateway = FakeGateway().apply { markerInspection = MarkerOutputInspection.UNSAFE_OR_UNKNOWN }
        val recovery = PendingMediaStoreRecovery(gateway, "ir.behnamghafari.vaultix")
        assertEquals(
            JournaledOutputCleanupResult.UNSAFE_OR_UNKNOWN,
            recovery.reconcileUnjournaledPendingOutput("item-1", "Documents/Vaultix/")
        )
        assertEquals(null, gateway.deletedUri)
    }

    @Test
    fun reportsProviderDeleteFailureWithoutClaimingCleanup() {
        val gateway = FakeGateway().apply {
            ownedPending = true
            deleteResult = false
        }
        val recovery = PendingMediaStoreRecovery(gateway, "ir.behnamghafari.vaultix")

        assertFalse(recovery.cleanupJournaledPendingOutput("content://media/external/file/42"))
    }
}
