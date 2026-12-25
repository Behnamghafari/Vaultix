package ir.behnamghafari.vaultix.storage

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PersistedUriGrantPolicyTest {
    @Test
    fun acceptsOnlyAnExactUriPresentInPersistedReadGrantSnapshot() {
        val selected = "content://com.example.documents/document/primary%3Areport.pdf"
        val persisted = setOf(selected)

        assertTrue(PersistedUriGrantPolicy.isReadGrantPersisted(selected, persisted))
        assertFalse(
            PersistedUriGrantPolicy.isReadGrantPersisted(
                "content://com.example.documents/document/primary%3Aother.pdf",
                persisted
            )
        )
    }

    @Test
    fun rejectsBlankOrMissingUris() {
        assertFalse(PersistedUriGrantPolicy.isReadGrantPersisted("", emptySet()))
        assertFalse(
            PersistedUriGrantPolicy.isReadGrantPersisted(
                "content://com.example.documents/document/1",
                emptySet()
            )
        )
    }
}
