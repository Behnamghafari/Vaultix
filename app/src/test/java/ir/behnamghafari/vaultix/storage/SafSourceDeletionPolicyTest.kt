package ir.behnamghafari.vaultix.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafSourceDeletionPolicyTest {
    private val documentUri =
        "content://com.android.externalstorage.documents/document/primary%3ADocuments%2Ffile.pdf"

    @Test
    fun allowsOnlyExistingRegularDocumentWithPersistedReadWriteAndDeleteSupport() {
        assertEquals(
            SafSourceDeletionEligibility.ALLOWED,
            SafSourceDeletionPolicy.evaluate(snapshot())
        )
    }

    @Test
    fun missingSourceIsNeverEligible() {
        assertEquals(
            SafSourceDeletionEligibility.SOURCE_MISSING,
            SafSourceDeletionPolicy.evaluate(snapshot(exists = false))
        )
    }

    @Test
    fun treeUriAndArbitraryContentUriAreNotDeletableDocuments() {
        assertFalse(SafDocumentUriPolicy.isDocumentUri(
            "content://com.android.externalstorage.documents/tree/primary%3ADocuments"
        ))
        assertFalse(SafDocumentUriPolicy.isDocumentUri("content://example.provider/files/123"))
        assertEquals(
            SafSourceDeletionEligibility.NOT_DOCUMENT_URI,
            SafSourceDeletionPolicy.evaluate(snapshot(uri =
                "content://com.android.externalstorage.documents/tree/primary%3ADocuments"
            ))
        )
    }

    @Test
    fun unknownDirectoryStateFailsClosed() {
        assertEquals(
            SafSourceDeletionEligibility.NOT_REGULAR_FILE,
            SafSourceDeletionPolicy.evaluate(snapshot(isDirectory = null))
        )
    }

    @Test
    fun directoryIsNeverEligible() {
        assertEquals(
            SafSourceDeletionEligibility.NOT_REGULAR_FILE,
            SafSourceDeletionPolicy.evaluate(snapshot(isDirectory = true))
        )
    }

    @Test
    fun missingReadGrantBlocksDeletion() {
        assertEquals(
            SafSourceDeletionEligibility.READ_PERMISSION_MISSING,
            SafSourceDeletionPolicy.evaluate(snapshot(hasPersistedReadPermission = false))
        )
    }

    @Test
    fun missingWriteGrantBlocksDeletionEvenWhenProviderSupportsDelete() {
        assertEquals(
            SafSourceDeletionEligibility.WRITE_PERMISSION_MISSING,
            SafSourceDeletionPolicy.evaluate(snapshot(hasPersistedWritePermission = false))
        )
    }

    @Test
    fun providerWithoutDeleteFlagIsNotEligible() {
        assertEquals(
            SafSourceDeletionEligibility.DELETE_UNSUPPORTED,
            SafSourceDeletionPolicy.evaluate(snapshot(canDelete = false))
        )
    }

    @Test
    fun documentUriClassifierRejectsMalformedAndDecoratedUris() {
        assertFalse(SafDocumentUriPolicy.isDocumentUri("not a uri"))
        assertFalse(SafDocumentUriPolicy.isDocumentUri(
            "$documentUri?unexpected=1"
        ))
        assertTrue(SafDocumentUriPolicy.isDocumentUri(documentUri))
        assertTrue(SafDocumentUriPolicy.isDocumentUri(
            "content://com.android.externalstorage.documents/tree/primary%3ADocuments/document/primary%3ADocuments%2Ffile.pdf"
        ))
    }

    private fun snapshot(
        uri: String = documentUri,
        exists: Boolean = true,
        isDirectory: Boolean? = false,
        hasPersistedReadPermission: Boolean = true,
        hasPersistedWritePermission: Boolean = true,
        canDelete: Boolean = true
    ) = StorageObjectSnapshot(
        uri = uri,
        exists = exists,
        displayName = "file.pdf",
        sizeBytes = 10L,
        canRead = true,
        canWrite = true,
        canDelete = canDelete,
        hasPersistedReadPermission = hasPersistedReadPermission,
        hasPersistedWritePermission = hasPersistedWritePermission,
        isDirectory = isDirectory
    )
}
