package ir.behnamghafari.vaultix.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingMediaStoreOrphanRecoveryTest {
    private class FakeGateway : PendingMediaStoreGateway {
        var foundUri: String? = "content://media/external/file/42"
        var foundName: String? = null
        var foundPath: String? = null
        var foundPackage: String? = null
        var ownedPending = true
        var deletedUri: String? = null

        override fun exists(displayName: String, relativePath: String) = false
        override fun createPending(displayName: String, mimeType: String, relativePath: String) = null
        override fun openOutput(uri: String) = null
        override fun publish(uri: String) = false
        override fun delete(uri: String): Boolean {
            deletedUri = uri
            return true
        }
        override fun isPendingOwnedBy(uri: String, packageName: String) = ownedPending

        override fun inspectPendingOutputByMarker(
            displayName: String,
            relativePath: String,
            packageName: String
        ) = if (ownedPending) MarkerOutputInspection.OWNED_PENDING
            else MarkerOutputInspection.UNSAFE_OR_UNKNOWN
        override fun findPendingOwnedByMarker(
            displayName: String,
            relativePath: String,
            packageName: String
        ): String? {
            foundName = displayName
            foundPath = relativePath
            foundPackage = packageName
            return foundUri
        }
    }

    @Test
    fun findsAndDeletesOnlyTheDeterministicOperationMarker() {
        val gateway = FakeGateway()
        val recovery = PendingMediaStoreRecovery(gateway, "ir.behnamghafari.vaultix")
        val itemId = "operation-item-42"

        assertTrue(recovery.cleanupUnjournaledPendingOutput(itemId, "Documents/Vaultix/"))
        assertEquals(MediaStoreRecoveryMarker.forOperationItem(itemId), gateway.foundName)
        assertEquals("Documents/Vaultix/", gateway.foundPath)
        assertEquals("ir.behnamghafari.vaultix", gateway.foundPackage)
        assertEquals(gateway.foundUri, gateway.deletedUri)
    }

    @Test
    fun rejectsUnsafePathsAndOversizedIdsBeforeProviderAccess() {
        val gateway = FakeGateway()
        val recovery = PendingMediaStoreRecovery(gateway, "ir.behnamghafari.vaultix")

        assertFalse(recovery.cleanupUnjournaledPendingOutput("item-1", "../Documents/"))
        assertFalse(recovery.cleanupUnjournaledPendingOutput("x".repeat(257), "Documents/Vaultix/"))
        assertEquals(null, gateway.foundName)
        assertEquals(null, gateway.deletedUri)
    }

    @Test
    fun doesNotDeleteWhenProviderCannotFindAnOwnedPendingMarker() {
        val gateway = FakeGateway().apply { foundUri = null }
        val recovery = PendingMediaStoreRecovery(gateway, "ir.behnamghafari.vaultix")

        assertFalse(recovery.cleanupUnjournaledPendingOutput("item-1", "Documents/Vaultix/"))
        assertEquals(null, gateway.deletedUri)
    }

    @Test
    fun doesNotDeleteWhenTheFoundRowIsNoLongerPendingOrOwned() {
        val gateway = FakeGateway().apply { ownedPending = false }
        val recovery = PendingMediaStoreRecovery(gateway, "ir.behnamghafari.vaultix")

        assertFalse(recovery.cleanupUnjournaledPendingOutput("item-1", "Documents/Vaultix/"))
        assertEquals(null, gateway.deletedUri)
    }
}
