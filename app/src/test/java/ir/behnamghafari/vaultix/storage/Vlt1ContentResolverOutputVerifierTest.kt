package ir.behnamghafari.vaultix.storage

import ir.behnamghafari.vaultix.crypto.Vlt1Container
import ir.behnamghafari.vaultix.crypto.Vlt1KeyDeriver
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

class Vlt1ContentResolverOutputVerifierTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun authenticatesValidContainerAndClosesStreamAndDeletesPrivatePlaintext() {
        val fixture = encryptedFixture()
        var deliveredStream: TrackingInputStream? = null
        val verifier = verifier(fixture.privateDirectory) { uri ->
            assertTrue(uri == OUTPUT_URI)
            TrackingInputStream(fixture.encryptedFile.readBytes()).also { deliveredStream = it }
        }

        assertTrue(verifier.verify(OUTPUT_URI, PASSWORD))
        assertTrue(deliveredStream!!.closed)
        assertTrue(fixture.privateDirectory.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun rejectsWrongPasswordAndRemovesPartialPlaintext() {
        val fixture = encryptedFixture()
        val verifier = verifier(fixture.privateDirectory) { fixture.encryptedFile.inputStream() }

        assertFalse(verifier.verify(OUTPUT_URI, "incorrect".toByteArray()))
        assertTrue(fixture.privateDirectory.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun rejectsTruncatedContainerAndClosesStream() {
        val fixture = encryptedFixture()
        val truncated = fixture.encryptedFile.readBytes().dropLast(7).toByteArray()
        var deliveredStream: TrackingInputStream? = null
        val verifier = verifier(fixture.privateDirectory) {
            TrackingInputStream(truncated).also { deliveredStream = it }
        }

        assertFalse(verifier.verify(OUTPUT_URI, PASSWORD))
        assertTrue(deliveredStream!!.closed)
        assertTrue(fixture.privateDirectory.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun providerReturningNullOrThrowingFailsClosed() {
        val fixture = encryptedFixture()
        val nullVerifier = verifier(fixture.privateDirectory) { null }
        val throwingVerifier = verifier(fixture.privateDirectory) { throw SecurityException("revoked") }

        assertFalse(nullVerifier.verify(OUTPUT_URI, PASSWORD))
        assertFalse(throwingVerifier.verify(OUTPUT_URI, PASSWORD))
        assertTrue(fixture.privateDirectory.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun invalidPrivateDirectoryDoesNotOpenProviderStream() {
        var openCalls = 0
        val verifier = verifier(File(temporaryFolder.root, "missing")) {
            openCalls++
            ByteArrayInputStream(byteArrayOf())
        }

        assertFalse(verifier.verify(OUTPUT_URI, PASSWORD))
        assertTrue(openCalls == 0)
    }

    private fun verifier(
        privateDirectory: File,
        opener: (String) -> InputStream?
    ) = Vlt1ContentResolverOutputVerifier(
        openInputStream = opener,
        container = testContainer(),
        privateTempDirectory = privateDirectory
    )

    private fun encryptedFixture(): Fixture {
        val root = temporaryFolder.newFolder()
        val privateDirectory = File(root, "private").apply { mkdir() }
        val source = File(root, "source.bin").apply { writeBytes(ByteArray(4097) { (it % 251).toByte() }) }
        val encrypted = File(root, "source.bin.vltx")
        testContainer().encrypt(source, encrypted, PASSWORD, privateDirectory)
        assertTrue(privateDirectory.listFiles().orEmpty().isEmpty())
        return Fixture(encrypted, privateDirectory)
    }

    private fun testContainer() = Vlt1Container(
        keyDeriver = Vlt1KeyDeriver { password, salt, _, _, _ ->
            MessageDigest.getInstance("SHA-256").digest(password + salt)
        }
    )

    private data class Fixture(val encryptedFile: File, val privateDirectory: File)

    private class TrackingInputStream(bytes: ByteArray) : ByteArrayInputStream(bytes) {
        var closed = false
            private set

        override fun close() {
            closed = true
            super.close()
        }
    }

    companion object {
        private const val OUTPUT_URI = "content://vaultix/output"
        private val PASSWORD = "test-password-123".toByteArray()
    }
}
