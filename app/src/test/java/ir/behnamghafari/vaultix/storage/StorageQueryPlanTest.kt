package ir.behnamghafari.vaultix.storage

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageQueryPlanTest {

    @Test
    fun treeDocumentUriUsesDocumentMetadataQuery() {
        assertTrue(
            StorageQueryPlan.hasDocumentMetadata(
                "content://com.android.externalstorage.documents/tree/primary%3ADocuments"
            )
        )
    }

    @Test
    fun childDocumentUriUsesDocumentMetadataQuery() {
        assertTrue(
            StorageQueryPlan.hasDocumentMetadata(
                "content://com.android.externalstorage.documents/tree/primary%3ADocuments/document/primary%3ADocuments%2Freport.pdf"
            )
        )
    }

    @Test
    fun standaloneDocumentUriUsesDocumentMetadataQuery() {
        assertTrue(
            StorageQueryPlan.hasDocumentMetadata(
                "content://com.android.providers.downloads.documents/document/42"
            )
        )
    }

    @Test
    fun arbitraryContentProviderDoesNotUseDocumentMetadataQuery() {
        assertFalse(
            StorageQueryPlan.hasDocumentMetadata(
                "content://com.example.provider/files/document/report.pdf"
            )
        )
    }

    @Test
    fun fileUriDoesNotUseDocumentMetadataQuery() {
        assertFalse(
            StorageQueryPlan.hasDocumentMetadata("file:///storage/emulated/0/report.pdf")
        )
    }

    @Test
    fun malformedUriDoesNotUseDocumentMetadataQuery() {
        assertFalse(StorageQueryPlan.hasDocumentMetadata("not a uri"))
    }
}
