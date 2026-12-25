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
        assertFalse(PersistedUriGrantPolicy.isReadGrantPersisted(
            "content://com.example.documents/document/primary%3Aother.pdf", persisted
        ))
    }

    @Test
    fun writeGrantMustBePresentForTheExactUri() {
        val selected = "content://com.example.documents/document/primary%3Areport.pdf"
        assertTrue(PersistedUriGrantPolicy.isWriteGrantPersisted(selected, setOf(selected)))
        assertFalse(PersistedUriGrantPolicy.isWriteGrantPersisted(selected, emptySet()))
        assertFalse(PersistedUriGrantPolicy.isWriteGrantPersisted("", setOf(selected)))
    }

    @Test
    fun readWriteRequirementNeedsBothIndependentGrants() {
        val selected = "content://com.example.documents/document/primary%3Areport.pdf"
        assertTrue(PersistedUriGrantPolicy.hasReadWriteGrants(selected, setOf(selected), setOf(selected)))
        assertFalse(PersistedUriGrantPolicy.hasReadWriteGrants(selected, setOf(selected), emptySet()))
        assertFalse(PersistedUriGrantPolicy.hasReadWriteGrants(selected, emptySet(), setOf(selected)))
    }

    @Test
    fun rejectsBlankOrMissingUris() {
        assertFalse(PersistedUriGrantPolicy.isReadGrantPersisted("", emptySet()))
        assertFalse(PersistedUriGrantPolicy.isWriteGrantPersisted("", emptySet()))
        assertFalse(PersistedUriGrantPolicy.isReadGrantPersisted(
            "content://com.example.documents/document/1", emptySet()
        ))
    }
}
