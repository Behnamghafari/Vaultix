package ir.behnamghafari.vaultix.storage

import android.content.ContentResolver
import android.net.Uri
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class ContentResolverSafSourceDeleterTest {
    private val uri =
        "content://com.android.externalstorage.documents/document/primary%3ADocuments%2Ffile.pdf"
    private val resolver: ContentResolver =
        RuntimeEnvironment.getApplication().contentResolver

    private fun snapshot(
        exists: Boolean = true,
        read: Boolean = true,
        write: Boolean = true,
        delete: Boolean = true,
        directory: Boolean? = false
    ) = StorageObjectSnapshot(
        uri = uri,
        exists = exists,
        displayName = "file.pdf",
        sizeBytes = 10L,
        canRead = read,
        canWrite = write,
        canDelete = delete,
        hasPersistedReadPermission = read,
        hasPersistedWritePermission = write,
        isDirectory = directory
    )

    @Test fun invokesExactDocumentDeleteOnlyAfterEligibleInspection() {
        var called = false
        val deleter = ContentResolverSafSourceDeleter(
            resolver,
            StorageAccess { snapshot() }
        ) { _, target ->
            called = true
            assertEquals(Uri.parse(uri), target)
            true
        }

        assertEquals(SafSourceDeletionResult.DELETED, deleter.deleteExactDocument(uri))
        assertTrue(called)
    }

    @Test fun doesNotInvokeProviderWhenWriteGrantIsMissing() {
        var called = false
        val deleter = ContentResolverSafSourceDeleter(
            resolver,
            StorageAccess { snapshot(write = false) }
        ) { _, _ -> called = true; true }

        assertEquals(SafSourceDeletionResult.NOT_ELIGIBLE, deleter.deleteExactDocument(uri))
        assertFalse(called)
    }

    @Test fun doesNotInvokeProviderWhenDeleteCapabilityIsMissing() {
        var called = false
        val deleter = ContentResolverSafSourceDeleter(
            resolver,
            StorageAccess { snapshot(delete = false) }
        ) { _, _ -> called = true; true }

        assertEquals(SafSourceDeletionResult.NOT_ELIGIBLE, deleter.deleteExactDocument(uri))
        assertFalse(called)
    }

    @Test fun missingSourceIsReportedWithoutCallingProvider() {
        var called = false
        val deleter = ContentResolverSafSourceDeleter(
            resolver,
            StorageAccess { snapshot(exists = false) }
        ) { _, _ -> called = true; true }

        assertEquals(SafSourceDeletionResult.SOURCE_MISSING, deleter.deleteExactDocument(uri))
        assertFalse(called)
    }


    @Test fun doesNotInvokeProviderWhenReadGrantIsMissing() {
        var called = false
        val deleter = ContentResolverSafSourceDeleter(
            resolver,
            StorageAccess { snapshot(read = false) }
        ) { _, _ -> called = true; true }

        assertEquals(SafSourceDeletionResult.NOT_ELIGIBLE, deleter.deleteExactDocument(uri))
        assertFalse(called)
    }

    @Test fun doesNotInvokeProviderForDirectoriesOrUnknownMimeClassification() {
        var called = false
        val directoryDeleter = ContentResolverSafSourceDeleter(
            resolver,
            StorageAccess { snapshot(directory = true) }
        ) { _, _ -> called = true; true }
        assertEquals(
            SafSourceDeletionResult.NOT_ELIGIBLE,
            directoryDeleter.deleteExactDocument(uri)
        )
        assertFalse(called)

        val unknownDeleter = ContentResolverSafSourceDeleter(
            resolver,
            StorageAccess { snapshot(directory = null) }
        ) { _, _ -> called = true; true }
        assertEquals(
            SafSourceDeletionResult.NOT_ELIGIBLE,
            unknownDeleter.deleteExactDocument(uri)
        )
        assertFalse(called)
    }

    @Test fun providerRejectionIsNotReportedAsDeletion() {
        val deleter = ContentResolverSafSourceDeleter(
            resolver,
            StorageAccess { snapshot() }
        ) { _, _ -> false }

        assertEquals(SafSourceDeletionResult.PROVIDER_REJECTED, deleter.deleteExactDocument(uri))
    }

    @Test fun permissionRevocationIsReportedAndNotThrown() {
        val deleter = ContentResolverSafSourceDeleter(
            resolver,
            StorageAccess { snapshot() }
        ) { _, _ -> throw SecurityException("revoked") }

        assertEquals(SafSourceDeletionResult.PERMISSION_REVOKED, deleter.deleteExactDocument(uri))
    }

    @Test fun unsupportedProviderOperationIsReported() {
        val deleter = ContentResolverSafSourceDeleter(
            resolver,
            StorageAccess { snapshot() }
        ) { _, _ -> throw UnsupportedOperationException("unsupported") }

        assertEquals(SafSourceDeletionResult.PROVIDER_REJECTED, deleter.deleteExactDocument(uri))
    }

    @Test fun unknownProviderFailureIsReportedWithoutClaimingDeletion() {
        val deleter = ContentResolverSafSourceDeleter(
            resolver,
            StorageAccess { snapshot() }
        ) { _, _ -> throw IllegalStateException("provider error") }

        assertEquals(SafSourceDeletionResult.PROVIDER_UNAVAILABLE, deleter.deleteExactDocument(uri))
    }
}
