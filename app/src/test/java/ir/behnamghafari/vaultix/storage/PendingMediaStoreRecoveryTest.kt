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

        override fun exists(displayName: String, relativePath: String) = false
        override fun createPending(displayName: String, mimeType: String, relativePath: String) = null
        override fun openOutput(uri: String): OutputStream? = null
        override fun publish(uri: String) = false
        override fun delete(uri: String): Boolean {
            deletedUri = uri
            return deleteResult
        }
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
    fun reportsProviderDeleteFailureWithoutClaimingCleanup() {
        val gateway = FakeGateway().apply {
            ownedPending = true
            deleteResult = false
        }
        val recovery = PendingMediaStoreRecovery(gateway, "ir.behnamghafari.vaultix")

        assertFalse(recovery.cleanupJournaledPendingOutput("content://media/external/file/42"))
    }
}
