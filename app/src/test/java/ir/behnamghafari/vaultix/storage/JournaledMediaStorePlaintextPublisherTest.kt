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
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream

class JournaledMediaStorePlaintextPublisherTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun journalsCopiesVerifiesExactBytesThenRenamesAndPublishes() = runBlocking {
        val source = sourceFile()
        val gateway = FakeGateway()
        var journaled = false
        var openedForRead = false

        val result = publisher(gateway) {
            openedForRead = true
            assertFalse(gateway.published)
            ByteArrayInputStream(gateway.bytes.toByteArray())
        }.publish(
            plaintextSource = source,
            operationItemId = "restore-item-91",
            displayName = "restored.txt",
            mimeType = "text/plain",
            relativePath = "Documents/Vaultix/",
            persistPendingUri = { uri ->
                assertEquals(FakeGateway.URI, uri)
                assertEquals(0, gateway.openOutputCalls)
                journaled = true
                true
            }
        )

        assertEquals(FakeGateway.URI, result)
        assertTrue(journaled)
        assertTrue(openedForRead)
        assertArrayEquals(source.readBytes(), gateway.bytes.toByteArray())
        assertEquals(MediaStoreRecoveryMarker.forOperationItem("restore-item-91"), gateway.createdName)
        assertEquals("restored.txt", gateway.renamedName)
        assertTrue(gateway.published)
        assertFalse(gateway.deleted)
    }

    @Test
    fun refusesToWriteWhenUriCannotBeJournaled() = runBlocking {
        val gateway = FakeGateway()
        assertThrows(IllegalStateException::class.java) {
            runBlocking {
                publisher(gateway) { ByteArrayInputStream(gateway.bytes.toByteArray()) }.publish(
                    sourceFile(), "restore-item-92", "restored.txt", "text/plain",
                    "Documents/Vaultix/"
                ) { false }
            }
        }
        assertEquals(0, gateway.openOutputCalls)
        assertTrue(gateway.deleted)
        assertFalse(gateway.published)
    }

    @Test
    fun mismatchedStoredBytesAreDeletedAndNeverPublished() = runBlocking {
        val gateway = FakeGateway()
        assertThrows(IllegalStateException::class.java) {
            runBlocking {
                publisher(gateway) { ByteArrayInputStream("tampered".toByteArray()) }.publish(
                    sourceFile(), "restore-item-93", "restored.txt", "text/plain",
                    "Documents/Vaultix/"
                ) { true }
            }
        }
        assertTrue(gateway.deleted)
        assertFalse(gateway.published)
        assertEquals(null, gateway.renamedName)
    }

    @Test
    fun refusesExistingDestinationNameBeforeCreatingPendingRow() = runBlocking {
        val gateway = FakeGateway().apply { existingName = "restored.txt" }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                publisher(gateway) { ByteArrayInputStream(gateway.bytes.toByteArray()) }.publish(
                    sourceFile(), "restore-item-94", "restored.txt", "text/plain",
                    "Documents/Vaultix/"
                ) { true }
            }
        }
        assertEquals(0, gateway.createCalls)
        assertFalse(gateway.published)
    }


    @Test
    fun readBackFailureDeletesPendingOutputAndNeverPublishes() = runBlocking {
        val gateway = FakeGateway()
        assertThrows(java.io.IOException::class.java) {
            runBlocking {
                publisher(gateway) { throw java.io.IOException("provider read failed") }.publish(
                    sourceFile(), "restore-item-95", "restored.txt", "text/plain",
                    "Documents/Vaultix/"
                ) { true }
            }
        }
        assertTrue(gateway.deleted)
        assertFalse(gateway.published)
        assertEquals(null, gateway.renamedName)
    }

    @Test
    fun zeroProgressReadBackStillVerifiesAndPublishes() = runBlocking {
        val gateway = FakeGateway()
        val source = sourceFile()
        val result = publisher(gateway) {
            object : ByteArrayInputStream(gateway.bytes.toByteArray()) {
                private var returnZero = true
                override fun read(target: ByteArray, offset: Int, length: Int): Int {
                    if (returnZero) { returnZero = false; return 0 }
                    return super.read(target, offset, length)
                }
            }
        }.publish(
            plaintextSource = source,
            operationItemId = "restore-item-zero-read",
            displayName = "restored-zero.txt",
            mimeType = "text/plain",
            relativePath = "Documents/Vaultix/",
            persistPendingUri = { true }
        )
        assertEquals(FakeGateway.URI, result)
        assertTrue(gateway.published)
        assertFalse(gateway.deleted)
    }

    @Test
    fun failedPublishDeletesOutputInsteadOfReportingSuccess() = runBlocking {
        val gateway = FakeGateway().apply { publishResult = false }
        assertThrows(IllegalStateException::class.java) {
            runBlocking {
                publisher(gateway) { ByteArrayInputStream(gateway.bytes.toByteArray()) }.publish(
                    sourceFile(), "restore-item-96", "restored.txt", "text/plain",
                    "Documents/Vaultix/"
                ) { true }
            }
        }
        assertTrue(gateway.deleted)
        assertFalse(gateway.published)
    }

    private fun publisher(gateway: FakeGateway, openInput: (String) -> java.io.InputStream) =
        JournaledMediaStorePlaintextPublisher(gateway, openInput)

    private fun sourceFile() = File(temporaryFolder.root, "restored-source.tmp").apply {
        writeBytes(ByteArray(4097) { (it % 251).toByte() })
    }

    private class FakeGateway : PendingMediaStoreGateway {
        val bytes = ByteArrayOutputStream()
        var published = false
        var deleted = false
        var openOutputCalls = 0
        var createCalls = 0
        var createdName: String? = null
        var renamedName: String? = null
        var existingName: String? = null
        var publishResult = true

        override fun exists(displayName: String, relativePath: String) = displayName == existingName

        override fun createPending(displayName: String, mimeType: String, relativePath: String): String {
            createCalls++
            createdName = displayName
            return URI
        }

        override fun openOutput(uri: String): OutputStream {
            openOutputCalls++
            return bytes
        }

        override fun renamePendingOutput(uri: String, displayName: String, relativePath: String): Boolean {
            renamedName = displayName
            return true
        }

        override fun publish(uri: String): Boolean {
            published = publishResult
            return publishResult
        }

        override fun delete(uri: String): Boolean {
            deleted = true
            return true
        }

        companion object {
            const val URI = "content://media/external/file/91"
        }
    }
}
