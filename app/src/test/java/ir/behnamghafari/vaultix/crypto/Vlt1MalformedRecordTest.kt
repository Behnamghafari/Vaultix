package ir.behnamghafari.vaultix.crypto

import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

class Vlt1MalformedRecordTest {
    @get:Rule val temp = TemporaryFolder()

    private val testKdf = Vlt1KeyDeriver { password, salt, _, _, _ ->
        MessageDigest.getInstance("SHA-256").digest(password + salt)
    }

    private val password = "record-test".toByteArray()

    private fun encryptedFixture(size: Int, name: String): ByteArray {
        val source = File(temp.root, "$name.bin").apply {
            writeBytes(ByteArray(size) { (it * 29).toByte() })
        }
        val output = File(temp.root, "$name.vltx")
        Vlt1Container(testKdf).encrypt(source, output, password, temp.root)
        return output.readBytes()
    }

    private fun firstRecordOffset(bytes: ByteArray): Int {
        val metadataCipherLength = ByteBuffer.wrap(bytes, Vlt1Header.FIXED_SIZE, 4)
            .order(ByteOrder.BIG_ENDIAN)
            .int
        return Vlt1Header.FIXED_SIZE + 4 + metadataCipherLength
    }

    private fun writeInt(bytes: ByteArray, offset: Int, value: Int) {
        ByteBuffer.wrap(bytes, offset, 4).order(ByteOrder.BIG_ENDIAN).putInt(value)
    }

    private fun assertTrueNoUnverifiedPlaintextRemains() {
        val leftovers = temp.root.listFiles()
            .orEmpty()
            .filter { it.name.startsWith("vaultix-") && it.name.endsWith(".tmp") }
        org.junit.Assert.assertTrue("Unverified plaintext temp file leaked", leftovers.isEmpty())
    }

    private fun assertRejected(bytes: ByteArray, name: String) {
        val file = File(temp.root, name).apply { writeBytes(bytes) }
        assertThrows(Exception::class.java) {
            Vlt1Container(testKdf).decryptToPrivateTemp(file, password, temp.root)
        }
        assertTrueNoUnverifiedPlaintextRemains()
    }

    @Test
    fun rejectsDuplicateOrReorderedDataRecordIndexes() {
        val bytes = encryptedFixture(Vlt1Header.DEFAULT_CHUNK_SIZE * 2 + 7, "ordered")
        val first = firstRecordOffset(bytes)
        val second = first + Vlt1AesGcm.RECORD_HEADER_SIZE +
            Vlt1Header.DEFAULT_CHUNK_SIZE + Vlt1AesGcm.TAG_SIZE_BYTES

        // The second record must carry index 1, not repeat index 0.
        writeInt(bytes, second, 0)
        assertRejected(bytes, "duplicate-index.vltx")
    }

    @Test
    fun rejectsUnknownRecordFlagsBeforeAcceptingAnyPayload() {
        val bytes = encryptedFixture(Vlt1Header.DEFAULT_CHUNK_SIZE + 1, "flags")
        val first = firstRecordOffset(bytes)
        bytes[first + 8] = 0x7f
        assertRejected(bytes, "unknown-flags.vltx")
    }

    @Test
    fun rejectsFinalRecordBeforeDeclaredPayloadSizeIsReached() {
        val bytes = encryptedFixture(1, "early-final")
        val first = firstRecordOffset(bytes)
        // Turn the data header into a structurally valid-looking empty final header.
        writeInt(bytes, first + 4, 0)
        bytes[first + 8] = 1
        assertRejected(bytes, "early-final.vltx")
    }

    @Test
    fun rejectsFinalRecordWithUnexpectedIndex() {
        val bytes = encryptedFixture(0, "final-index")
        val finalRecord = firstRecordOffset(bytes)
        writeInt(bytes, finalRecord, 1)
        assertRejected(bytes, "unexpected-final-index.vltx")
    }

    @Test
    fun rejectsFinalRecordWithNonzeroPlaintextLength() {
        val bytes = encryptedFixture(0, "empty")
        val finalRecord = firstRecordOffset(bytes)
        writeInt(bytes, finalRecord + 4, 1)
        assertRejected(bytes, "invalid-final-length.vltx")
    }
}
