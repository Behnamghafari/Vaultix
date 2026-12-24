package ir.behnamghafari.vaultix.storage

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream

class JournaledMediaStorePendingOutputPublisherTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun persistsExactUriBeforeOpeningOutputAndVerifiesBeforePublishing() = runBlocking {
        val source = sourceFile()
        val gateway = FakeGateway()
        var journaledUri: String? = null
        var verifierCalled = false

        val result = publisher(gateway).publish(
            source,
            "archive.vltx",
            "application/octet-stream",
            "Documents/Vaultix/",
            PASSWORD,
            StorageOutputVerifier { uri, _ ->
                verifierCalled = true
                assertEquals(FakeGateway.URI, uri)
                assertArrayEquals(source.readBytes(), gateway.bytes.toByteArray())
                assertFalse(gateway.published)
                true
            }
        ) { uri ->
            assertEquals(FakeGateway.URI, uri)
            assertEquals(0, gateway.openOutputCalls)
            assertTrue(gateway.bytes.size() == 0)
            journaledUri = uri
            true
        }

        assertEquals(FakeGateway.URI, result)
        assertEquals(FakeGateway.URI, journaledUri)
        assertEquals(1, gateway.openOutputCalls)
        assertTrue(verifierCalled)
        assertTrue(gateway.published)
        assertFalse(gateway.deleted)
    }

    @Test
    fun refusesToWriteWhenJournalDoesNotPersistUri() = runBlocking {
        val gateway = FakeGateway()

        assertThrows(IllegalStateException::class.java) {
            runBlocking {
                publisher(gateway).publish(
                    sourceFile(),
                    "archive.vltx",
                    "application/octet-stream",
                    "Documents/Vaultix/",
                    PASSWORD,
                    StorageOutputVerifier { _, _ -> true }
                ) { false }
            }
        }

        assertEquals(0, gateway.openOutputCalls)
        assertEquals(0, gateway.bytes.size())
        assertTrue(gateway.deleted)
        assertFalse(gateway.published)
    }

    @Test
    fun authenticationFailureDeletesJournaledPendingRowWithoutPublishing() = runBlocking {
        val gateway = FakeGateway()

        assertThrows(IllegalStateException::class.java) {
            runBlocking {
                publisher(gateway).publish(
                    sourceFile(),
                    "archive.vltx",
                    "application/octet-stream",
                    "Documents/Vaultix/",
                    PASSWORD,
                    StorageOutputVerifier { _, _ -> false }
                ) { true }
            }
        }

        assertTrue(gateway.deleted)
        assertFalse(gateway.published)
    }

    private fun publisher(gateway: FakeGateway) =
        JournaledMediaStorePendingOutputPublisher(gateway)

    private fun sourceFile(): File =
        File(temporaryFolder.root, "encrypted.vltx").apply {
            writeBytes(ByteArray(8193) { (it % 239).toByte() })
        }

    private class FakeGateway : PendingMediaStoreGateway {
        var published = false
        var deleted = false
        var openOutputCalls = 0
        val bytes = ByteArrayOutputStream()

        override fun exists(displayName: String, relativePath: String) = false

        override fun createPending(displayName: String, mimeType: String, relativePath: String): String =
            URI

        override fun openOutput(uri: String): OutputStream {
            openOutputCalls++
            return bytes
        }

        override fun publish(uri: String): Boolean {
            published = true
            return true
        }

        override fun delete(uri: String): Boolean {
            deleted = true
            return true
        }

        companion object {
            const val URI = "content://media/external/file/84"
        }
    }

    companion object {
        private val PASSWORD = "test-password".toByteArray()
    }
}
