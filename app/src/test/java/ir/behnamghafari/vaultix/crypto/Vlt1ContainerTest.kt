package ir.behnamghafari.vaultix.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.FileAlreadyExistsException
import java.security.MessageDigest
import ir.behnamghafari.vaultix.storage.StorageCapacityException

class Vlt1ContainerTest {
    @get:Rule val temp = TemporaryFolder()

    private val testKdf = Vlt1KeyDeriver { password, salt, _, _, _ ->
        MessageDigest.getInstance("SHA-256").digest(password + salt)
    }

    @Test
    fun roundTripsEmptySmallAndMultiChunkFiles() {
        val container = Vlt1Container(testKdf)
        val sizes = listOf(0, 37, Vlt1Header.DEFAULT_CHUNK_SIZE, Vlt1Header.DEFAULT_CHUNK_SIZE + 19,
            Vlt1Header.DEFAULT_CHUNK_SIZE * 2 + 11)
        sizes.forEachIndexed { index, size ->
            val source = File(temp.root, "input-$index.bin")
            val bytes = ByteArray(size) { ((it * 31 + index) and 0xFF).toByte() }
            source.writeBytes(bytes)
            val encrypted = File(temp.root, "output-$index.vltx")
            container.encrypt(source, encrypted, "test-pass".toByteArray(), temp.root, "application/octet-stream")
            assertEquals(true, encrypted.isFile)
            container.decryptToPrivateTemp(encrypted, "test-pass".toByteArray(), temp.root).use { restored ->
                assertEquals(source.name, restored.metadata.originalDisplayName)
                assertArrayEquals(bytes, restored.file.readBytes())
            }
        }
    }


    @Test
    fun encryptToVerifiedTempReturnsAuthenticatedPrivateOutputWithoutPublishing() {
        val container = Vlt1Container(testKdf)
        val sourceBytes = ByteArray(12_345) { (it * 17).toByte() }
        val source = File(temp.root, "private-source.bin").apply { writeBytes(sourceBytes) }

        val staged = container.encryptToVerifiedTemp(
            source = source,
            passwordUtf8 = "staging-pass".toByteArray(),
            verificationTempDirectory = temp.root,
            stagingDirectory = temp.root,
            mimeType = "application/octet-stream"
        )

        try {
            assertTrue(staged.file.isFile)
            assertTrue(staged.file.name.endsWith(".vltx.tmp"))
            assertTrue(source.isFile)
            container.decryptToPrivateTemp(
                staged.file,
                "staging-pass".toByteArray(),
                temp.root
            ).use { restored ->
                assertEquals(source.name, restored.metadata.originalDisplayName)
                assertArrayEquals(sourceBytes, restored.file.readBytes())
            }
        } finally {
            staged.close()
        }

        assertFalse(staged.file.exists())
        assertTrue(source.isFile)
    }

    @Test
    fun encryptToVerifiedTempPreservesProviderDisplayNameInsteadOfPrivateStagingName() {
        val container = Vlt1Container(testKdf)
        val source = File(temp.root, "vaultix-source-random.tmp").apply { writeText("original bytes") }
        val staged = container.encryptToVerifiedTemp(
            source = source,
            passwordUtf8 = "staging-pass".toByteArray(),
            verificationTempDirectory = temp.root,
            stagingDirectory = temp.root,
            mimeType = "text/plain",
            originalDisplayName = "Quarterly report.txt",
            originalModifiedTimeMillis = null
        )

        try {
            container.decryptToPrivateTemp(
                staged.file,
                "staging-pass".toByteArray(),
                temp.root
            ).use { restored ->
                assertEquals("Quarterly report.txt", restored.metadata.originalDisplayName)
                assertEquals(null, restored.metadata.originalModifiedTimeMillis)
                assertEquals("text/plain", restored.metadata.mimeType)
                assertEquals("original bytes", restored.file.readText())
            }
        } finally {
            staged.close()
        }
    }

    @Test
    fun atomicPublisherPublishesCompleteFileAndRemovesTemporaryName() {
        val verifiedTemp = File(temp.root, ".result.vltx.part").apply {
            writeBytes(ByteArray(4096) { (it * 13).toByte() })
        }
        val destination = File(temp.root, "result.vltx")
        val expected = verifiedTemp.readBytes()

        AtomicOutputPublisher.publishNoReplace(verifiedTemp, destination)

        assertTrue(destination.isFile)
        assertArrayEquals(expected, destination.readBytes())
        assertFalse(verifiedTemp.exists())
    }

    @Test
    fun atomicPublisherNeverOverwritesAnExistingDestination() {
        val verifiedTemp = File(temp.root, ".result.vltx.part").apply {
            writeText("verified ciphertext")
        }
        val destination = File(temp.root, "result.vltx").apply {
            writeText("pre-existing user file")
        }

        assertThrows(FileAlreadyExistsException::class.java) {
            AtomicOutputPublisher.publishNoReplace(verifiedTemp, destination)
        }

        assertEquals("pre-existing user file", destination.readText())
        assertEquals("verified ciphertext", verifiedTemp.readText())
    }

    @Test
    fun atomicPublisherRejectsTemporaryFileFromAnotherDirectory() {
        val otherDirectory = File(temp.root, "other").apply { mkdir() }
        val verifiedTemp = File(otherDirectory, ".result.part").apply {
            writeText("verified ciphertext")
        }
        val destination = File(temp.root, "result.vltx")

        assertThrows(IllegalArgumentException::class.java) {
            AtomicOutputPublisher.publishNoReplace(verifiedTemp, destination)
        }

        assertTrue(verifiedTemp.isFile)
        assertFalse(destination.exists())
    }

    @Test
    fun decryptsFromInputStreamAndClosesTheStream() {
        val container = Vlt1Container(testKdf)
        val source = File(temp.root, "stream-source.bin").apply {
            writeBytes(ByteArray(8193) { (it * 7).toByte() })
        }
        val encrypted = File(temp.root, "stream-source.vltx")
        container.encrypt(source, encrypted, "stream-pass".toByteArray(), temp.root)

        var closed = false
        val input = object : java.io.FileInputStream(encrypted) {
            override fun close() {
                closed = true
                super.close()
            }
        }

        container.decryptToPrivateTemp(input, "stream-pass".toByteArray(), temp.root).use { restored ->
            assertArrayEquals(source.readBytes(), restored.file.readBytes())
        }
        assertTrue(closed)
    }

    @Test
    fun keyDerivationFailureLeavesNoEncryptedStagingFile() {
        val failingKdf = Vlt1KeyDeriver { _, _, _, _, _ ->
            throw IllegalStateException("KDF allocation failed")
        }
        val container = Vlt1Container(failingKdf)
        val source = File(temp.root, "kdf-failure-source.bin").apply { writeText("private") }
        val staging = File(temp.root, "kdf-staging").apply { mkdir() }
        val verification = File(temp.root, "kdf-verification").apply { mkdir() }

        assertThrows(IllegalStateException::class.java) {
            container.encryptToVerifiedTemp(
                source = source,
                passwordUtf8 = "failure-pass".toByteArray(),
                verificationTempDirectory = verification,
                stagingDirectory = staging
            )
        }

        assertTrue(source.isFile)
        assertTrue(staging.listFiles().orEmpty().isEmpty())
        assertTrue(verification.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun encryptionRejectsInsufficientPeakScratchSpaceBeforeCreatingOutput() {
        val source = File(temp.root, "low-space-source.bin").apply { writeBytes(ByteArray(4096) { 3 }) }
        val staging = File(temp.root, "low-space-encrypted").apply { mkdir() }
        val verification = File(temp.root, "low-space-verification").apply { mkdir() }
        val container = Vlt1Container(testKdf, availableSpaceBytes = { 0L })

        assertThrows(StorageCapacityException::class.java) {
            container.encryptToVerifiedTemp(
                source = source,
                passwordUtf8 = "capacity-pass".toByteArray(),
                verificationTempDirectory = verification,
                stagingDirectory = staging
            )
        }
        assertTrue(source.isFile)
        assertTrue(staging.listFiles().orEmpty().isEmpty())
        assertTrue(verification.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun decryptionChecksAuthenticatedPlaintextSizeBeforeCreatingOutput() {
        val source = File(temp.root, "decrypt-capacity-source.bin").apply {
            writeBytes(ByteArray(4096) { (it * 5).toByte() })
        }
        val encrypted = File(temp.root, "decrypt-capacity-source.vltx")
        Vlt1Container(testKdf).encrypt(
            source, encrypted, "capacity-pass".toByteArray(), temp.root
        )
        val outputDirectory = File(temp.root, "low-space-plaintext").apply { mkdir() }
        val constrained = Vlt1Container(testKdf, availableSpaceBytes = { 0L })

        assertThrows(StorageCapacityException::class.java) {
            constrained.decryptToPrivateTemp(
                encrypted, "capacity-pass".toByteArray(), outputDirectory
            )
        }
        assertTrue(encrypted.isFile)
        assertTrue(outputDirectory.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun rejectsWrongPasswordAndPreservesEncryptedSource() {
        val container = Vlt1Container(testKdf)
        val source = File(temp.root, "secret.txt").apply { writeText("private data") }
        val encrypted = File(temp.root, "secret.vltx")
        container.encrypt(source, encrypted, "right".toByteArray(), temp.root)
        assertThrows(Exception::class.java) {
            container.decryptToPrivateTemp(encrypted, "wrong".toByteArray(), temp.root)
        }
        assertEquals(true, encrypted.exists())
    }

    @Test
    fun rejectsTruncationAndAppendedBytes() {
        val container = Vlt1Container(testKdf)
        val source = File(temp.root, "payload.bin").apply { writeBytes(ByteArray(4097) { it.toByte() }) }
        val encrypted = File(temp.root, "payload.vltx")
        container.encrypt(source, encrypted, "pass".toByteArray(), temp.root)

        val original = encrypted.readBytes()
        val truncated = File(temp.root, "truncated.vltx").apply { writeBytes(original.copyOf(original.size - 1)) }
        assertThrows(Exception::class.java) {
            container.decryptToPrivateTemp(truncated, "pass".toByteArray(), temp.root)
        }

        val appended = File(temp.root, "appended.vltx").apply { writeBytes(original + byteArrayOf(1)) }
        assertThrows(Exception::class.java) {
            container.decryptToPrivateTemp(appended, "pass".toByteArray(), temp.root)
        }
    }

    @Test
    fun rejectsModifiedPayloadAndUnsafeMetadataNames() {
        val container = Vlt1Container(testKdf)
        val source = File(temp.root, "tamper.bin").apply { writeBytes(ByteArray(5000) { 7 }) }
        val encrypted = File(temp.root, "tamper.vltx")
        container.encrypt(source, encrypted, "pass".toByteArray(), temp.root)
        val bytes = encrypted.readBytes()
        bytes[bytes.size - 20] = (bytes[bytes.size - 20].toInt() xor 0x40).toByte()
        val tampered = File(temp.root, "tampered.vltx").apply { writeBytes(bytes) }
        assertThrows(Exception::class.java) {
            container.decryptToPrivateTemp(tampered, "pass".toByteArray(), temp.root)
        }
        assertThrows(IllegalArgumentException::class.java) {
            Vlt1MetadataCodec.encode(Vlt1Metadata("../escape.txt", null, 1, null))
        }
    }
}
