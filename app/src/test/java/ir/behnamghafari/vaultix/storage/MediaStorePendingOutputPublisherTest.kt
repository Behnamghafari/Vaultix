package ir.behnamghafari.vaultix.storage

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

class MediaStorePendingOutputPublisherTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun copiesAndAuthenticatesBeforeMakingRowVisible() {
        val source = sourceFile()
        val gateway = FakeGateway()
        var verifierCalled = false
        val verifier = StorageOutputVerifier { uri, _ ->
            verifierCalled = true
            assertEquals(FakeGateway.URI, uri)
            assertArrayEquals(source.readBytes(), gateway.bytes.toByteArray())
            assertFalse(gateway.published)
            true
        }

        val result = publisher(gateway).publish(
            source, "archive.vltx", "application/octet-stream",
            "Documents/Vaultix/", PASSWORD, verifier
        )

        assertEquals(FakeGateway.URI, result)
        assertTrue(verifierCalled)
        assertTrue(gateway.published)
        assertFalse(gateway.deleted)
        assertEquals(1, gateway.createCalls)
    }

    @Test
    fun failedAuthenticationDeletesPendingRowAndNeverPublishes() {
        val gateway = FakeGateway()
        val error = assertThrows(IllegalArgumentException::class.java) {
            publisher(gateway).publish(
                sourceFile(), "archive.vltx", "application/octet-stream",
                "Documents/Vaultix/", PASSWORD,
                StorageOutputVerifier { _, _ -> false }
            )
        }

        assertTrue(error.message!!.contains("authentication"))
        assertTrue(gateway.deleted)
        assertFalse(gateway.published)
    }

    @Test
    fun existingNameIsRejectedBeforeCreatingAnything() {
        val gateway = FakeGateway().apply { existing = true }

        assertThrows(IllegalArgumentException::class.java) {
            publisher(gateway).publish(
                sourceFile(), "archive.vltx", "application/octet-stream",
                "Documents/Vaultix/", PASSWORD,
                StorageOutputVerifier { _, _ -> true }
            )
        }

        assertEquals(0, gateway.createCalls)
        assertFalse(gateway.deleted)
    }

    @Test
    fun failedPublishCleansUpVerifiedPendingRow() {
        val gateway = FakeGateway().apply { publishResult = false }

        assertThrows(IllegalStateException::class.java) {
            publisher(gateway).publish(
                sourceFile(), "archive.vltx", "application/octet-stream",
                "Documents/Vaultix/", PASSWORD,
                StorageOutputVerifier { _, _ -> true }
            )
        }

        assertTrue(gateway.deleted)
        assertFalse(gateway.published)
    }

    @Test
    fun invalidRelativePathIsRejectedBeforeCreatingAnything() {
        val gateway = FakeGateway()

        assertThrows(IllegalArgumentException::class.java) {
            publisher(gateway).publish(
                sourceFile(), "archive.vltx", "application/octet-stream",
                "Documents/../Pictures/", PASSWORD,
                StorageOutputVerifier { _, _ -> true }
            )
        }

        assertEquals(0, gateway.createCalls)
    }

    @Test
    fun missingOutputStreamCleansUpPendingRow() {
        val gateway = FakeGateway().apply { provideOutput = false }

        assertThrows(IllegalStateException::class.java) {
            publisher(gateway).publish(
                sourceFile(), "archive.vltx", "application/octet-stream",
                "Documents/Vaultix/", PASSWORD,
                StorageOutputVerifier { _, _ -> true }
            )
        }

        assertTrue(gateway.deleted)
        assertFalse(gateway.published)
    }

    private fun publisher(gateway: FakeGateway) = MediaStorePendingOutputPublisher(gateway)

    private fun sourceFile(): File =
        File(temporaryFolder.root, "encrypted.vltx").apply {
            writeBytes(ByteArray(8193) { (it % 239).toByte() })
        }

    private class FakeGateway : PendingMediaStoreGateway {
        var existing = false
        var publishResult = true
        var provideOutput = true
        var published = false
        var deleted = false
        var createCalls = 0
        val bytes = ByteArrayOutputStream()

        override fun exists(displayName: String, relativePath: String) = existing

        override fun createPending(displayName: String, mimeType: String, relativePath: String): String {
            createCalls++
            return URI
        }

        override fun openOutput(uri: String): OutputStream? =
            if (provideOutput) bytes else null

        override fun publish(uri: String): Boolean {
            if (publishResult) published = true
            return publishResult
        }

        override fun delete(uri: String): Boolean {
            deleted = true
            return true
        }

        companion object {
            const val URI = "content://media/external/file/42"
        }
    }

    companion object {
        private val PASSWORD = "test-password".toByteArray()
    }
}
