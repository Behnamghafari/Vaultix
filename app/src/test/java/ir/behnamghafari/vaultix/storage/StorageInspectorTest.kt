package ir.behnamghafari.vaultix.storage

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageInspectorTest {

    @Test
    fun verifiesOnlyAnExistingReadableOutput() {
        var verificationCalls = 0
        val access = StorageAccess { uri ->
            when (uri) {
                "content://source" -> snapshot(uri, exists = true, canRead = true)
                "content://output" -> snapshot(uri, exists = true, canRead = true)
                else -> snapshot(uri, exists = false, canRead = false)
            }
        }
        val inspector = StorageInspector(access, StorageOutputVerifier {
            verificationCalls++
            true
        })

        val result = inspector.inspect("content://source", "content://output")

        assertTrue(result.evidence.sourceExists)
        assertTrue(result.evidence.outputExists)
        assertTrue(result.evidence.outputCryptographicallyVerified)
        assertTrue(verificationCalls == 1)
    }

    @Test
    fun neverVerifiesMissingOrUnreadableOutput() {
        var verificationCalls = 0
        val access = StorageAccess { uri ->
            snapshot(
                uri,
                exists = uri == "content://unreadable",
                canRead = false
            )
        }
        val inspector = StorageInspector(access, StorageOutputVerifier {
            verificationCalls++
            true
        })

        val missing = inspector.inspect("content://source", "content://missing")
        val unreadable = inspector.inspect("content://source", "content://unreadable")

        assertFalse(missing.evidence.outputCryptographicallyVerified)
        assertFalse(unreadable.evidence.outputCryptographicallyVerified)
        assertTrue(verificationCalls == 0)
    }

    @Test
    fun verifierFailureFailsClosed() {
        val access = StorageAccess { uri -> snapshot(uri, exists = true, canRead = true) }
        val inspector = StorageInspector(access, StorageOutputVerifier {
            throw SecurityException("grant revoked")
        })

        val result = inspector.inspect("content://source", "content://output")

        assertFalse(result.evidence.outputCryptographicallyVerified)
    }

    @Test
    fun absentOutputUriIsNotVerified() {
        val access = StorageAccess { uri -> snapshot(uri, exists = true, canRead = true) }
        val inspector = StorageInspector(access, StorageOutputVerifier { true })

        val result = inspector.inspect("content://source", null)

        assertTrue(result.output == null)
        assertFalse(result.evidence.outputExists)
        assertFalse(result.evidence.outputCryptographicallyVerified)
    }

    private fun snapshot(uri: String, exists: Boolean, canRead: Boolean) =
        StorageObjectSnapshot(
            uri = uri,
            exists = exists,
            displayName = null,
            sizeBytes = null,
            canRead = canRead,
            canWrite = false,
            canDelete = false,
            hasPersistedReadPermission = false,
            hasPersistedWritePermission = false,
            isDirectory = null
        )
}
