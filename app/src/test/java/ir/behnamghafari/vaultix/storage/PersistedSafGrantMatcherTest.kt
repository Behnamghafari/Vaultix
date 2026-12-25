package ir.behnamghafari.vaultix.storage

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PersistedSafGrantMatcherTest {

    @Test
    fun exactPersistedUriMatches() {
        val uri = "content://provider/tree/root"
        assertTrue(PersistedSafGrantMatcher.matches(uri, uri))
    }

    @Test
    fun childDocumentMatchesItsPersistedTreeGrant() {
        val tree = "content://com.android.externalstorage.documents/tree/primary%3ADocuments"
        val child = "content://com.android.externalstorage.documents/tree/primary%3ADocuments/document/primary%3ADocuments%2FReports%2Ffile.pdf"

        assertTrue(PersistedSafGrantMatcher.matches(child, tree))
    }

    @Test
    fun differentTreeDoesNotMatch() {
        val tree = "content://com.android.externalstorage.documents/tree/primary%3ADocuments"
        val child = "content://com.android.externalstorage.documents/tree/primary%3ADownload/document/primary%3ADownload%2Ffile.pdf"

        assertFalse(PersistedSafGrantMatcher.matches(child, tree))
    }

    @Test
    fun plainDocumentUriDoesNotInheritTreeGrant() {
        val tree = "content://com.android.externalstorage.documents/tree/primary%3ADocuments"
        val plainDocument = "content://com.android.externalstorage.documents/document/primary%3ADocuments%2Ffile.pdf"

        assertFalse(PersistedSafGrantMatcher.matches(plainDocument, tree))
    }

    @Test
    fun differentProviderDoesNotMatchEvenWithSameTreeId() {
        val tree = "content://provider.one/tree/root"
        val child = "content://provider.two/tree/root/document/root%2Ffile"

        assertFalse(PersistedSafGrantMatcher.matches(child, tree))
    }

    @Test
    fun malformedUrisFailClosed() {
        assertFalse(PersistedSafGrantMatcher.matches("not a uri", "content://provider/tree/root"))
        assertFalse(PersistedSafGrantMatcher.matches(
            "content://provider/tree/root/document/file",
            "not a uri"
        ))
    }
}
