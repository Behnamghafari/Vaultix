package ir.behnamghafari.vaultix.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import javax.crypto.AEADBadTagException

class Vlt1AesGcmTest {
    private val key = ByteArray(32) { (it * 3).toByte() }
    private val prefix = ByteArray(8) { (it + 10).toByte() }
    private val header = Vlt1Header(
        memoryKiB = Vlt1Header.DEFAULT_MEMORY_KIB,
        iterations = Vlt1Header.DEFAULT_ITERATIONS,
        parallelism = Vlt1Header.DEFAULT_PARALLELISM,
        chunkSize = Vlt1Header.DEFAULT_CHUNK_SIZE,
        salt = ByteArray(16),
        noncePrefix = prefix,
        fileId = ByteArray(12)
    ).encode()

    @Test
    fun encryptsAndDecryptsOneAuthenticatedRecord() {
        val metadataCiphertext = ByteArray(40) { it.toByte() }
        val recordHeader = ByteArray(Vlt1AesGcm.RECORD_HEADER_SIZE) { (it + 1).toByte() }
        val aad = Vlt1AesGcm.recordAad(header, metadataCiphertext, recordHeader)
        val nonce = Vlt1AesGcm.payloadNonce(prefix, 0)
        val plaintext = "Vaultix authenticated chunk".toByteArray()

        val ciphertext = Vlt1AesGcm.encrypt(key, nonce, aad, plaintext)
        assertArrayEquals(plaintext, Vlt1AesGcm.decrypt(key, nonce, aad, ciphertext))
    }

    @Test
    fun rejectsModifiedCiphertext() {
        val nonce = Vlt1AesGcm.payloadNonce(prefix, 3)
        val ciphertext = Vlt1AesGcm.encrypt(key, nonce, byteArrayOf(1, 2), byteArrayOf(4, 5, 6))
        ciphertext[0] = (ciphertext[0].toInt() xor 1).toByte()
        assertThrows(AEADBadTagException::class.java) {
            Vlt1AesGcm.decrypt(key, nonce, byteArrayOf(1, 2), ciphertext)
        }
    }

    @Test
    fun reservesTheAllOnesNonceIndexForMetadata() {
        assertThrows(IllegalArgumentException::class.java) {
            Vlt1AesGcm.payloadNonce(prefix, -1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            Vlt1AesGcm.payloadNonce(prefix, -2)
        }
        assertNotEquals(
            Vlt1AesGcm.metadataNonce(prefix).toList(),
            Vlt1AesGcm.payloadNonce(prefix, 0).toList()
        )
    }

    @Test
    fun payloadNonceSupportsUpperHalfOfUnsignedWireIndexRange() {
        val maximum = Vlt1AesGcm.MAX_PAYLOAD_RECORD_INDEX
        val expected = prefix + byteArrayOf(-1, -1, -1, -2)
        assertArrayEquals(expected, Vlt1AesGcm.payloadNonce(prefix, maximum))
        assertThrows(IllegalArgumentException::class.java) {
            Vlt1AesGcm.payloadNonce(prefix, maximum + 1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            Vlt1AesGcm.payloadNonce(prefix, -1L)
        }
    }

    @Test
    fun payloadNonceEncodesNonNegativeIndexAsBigEndian() {
        val expected = prefix + ByteBuffer.allocate(4)
            .order(ByteOrder.BIG_ENDIAN)
            .putInt(0x01020304)
            .array()
        assertArrayEquals(expected, Vlt1AesGcm.payloadNonce(prefix, 0x01020304L))
        assertArrayEquals(
            prefix + byteArrayOf(-1, -1, -1, -1),
            Vlt1AesGcm.metadataNonce(prefix)
        )
    }

    @Test
    fun recordAadBindsDigestAndExactRecordHeader() {
        val metadataCiphertext = ByteArray(40) { (it * 7).toByte() }
        val recordHeader = ByteArray(Vlt1AesGcm.RECORD_HEADER_SIZE) { (it * 5).toByte() }
        val expectedDigest = MessageDigest.getInstance("SHA-256")
            .digest(header + metadataCiphertext)
        val aad = Vlt1AesGcm.recordAad(header, metadataCiphertext, recordHeader)

        assertArrayEquals(expectedDigest, aad.copyOfRange(0, expectedDigest.size))
        assertArrayEquals(recordHeader, aad.copyOfRange(expectedDigest.size, aad.size))

        val modifiedRecordHeader = recordHeader.clone().also {
            it[0] = (it[0].toInt() xor 1).toByte()
        }
        assertNotEquals(
            aad.toList(),
            Vlt1AesGcm.recordAad(header, metadataCiphertext, modifiedRecordHeader).toList()
        )
    }

    @Test
    fun metadataAadIncludesLength() {
        val first = Vlt1AesGcm.metadataAad(header, 64)
        val second = Vlt1AesGcm.metadataAad(header, 65)
        assertNotEquals(first.toList(), second.toList())
        assertEquals(64, ByteBuffer.wrap(first, header.size, 4).getInt())
    }

    @Test
    fun encryptionAndDecryptionEnforceTheirOwnBoundedInputSizes() {
        val nonce = Vlt1AesGcm.payloadNonce(prefix, 0)
        val oversizedPlaintext = ByteArray(Vlt1Header.MAX_CHUNK_SIZE + 1)
        assertThrows(IllegalArgumentException::class.java) {
            Vlt1AesGcm.encrypt(key, nonce, byteArrayOf(), oversizedPlaintext)
        }

        val oversizedCiphertext = ByteArray(
            Vlt1Header.MAX_CHUNK_SIZE + Vlt1AesGcm.TAG_SIZE_BYTES + 1
        )
        assertThrows(IllegalArgumentException::class.java) {
            Vlt1AesGcm.decrypt(key, nonce, byteArrayOf(), oversizedCiphertext)
        }
    }

    @Test
    fun recordAadChangesWhenFixedHeaderChanges() {
        val metadataCiphertext = ByteArray(48) { (it * 11).toByte() }
        val recordHeader = ByteArray(Vlt1AesGcm.RECORD_HEADER_SIZE) { it.toByte() }
        val original = Vlt1AesGcm.recordAad(header, metadataCiphertext, recordHeader)
        val changedHeader = header.clone().also {
            it[28] = (it[28].toInt() xor 0x01).toByte()
        }

        val changed = Vlt1AesGcm.recordAad(changedHeader, metadataCiphertext, recordHeader)
        assertNotEquals(original.toList(), changed.toList())
    }

    @Test
    fun recordAadChangesWhenMetadataCiphertextChanges() {
        val metadataCiphertext = ByteArray(48) { (it * 13).toByte() }
        val recordHeader = ByteArray(Vlt1AesGcm.RECORD_HEADER_SIZE) { (it + 3).toByte() }
        val original = Vlt1AesGcm.recordAad(header, metadataCiphertext, recordHeader)
        val changedMetadata = metadataCiphertext.clone().also {
            it[it.lastIndex] = (it.last().toInt() xor 0x20).toByte()
        }

        val changed = Vlt1AesGcm.recordAad(header, changedMetadata, recordHeader)
        assertNotEquals(original.toList(), changed.toList())
    }

    @Test
    fun authenticatedRecordRejectsChangesToAnyAadInput() {
        val metadataCiphertext = ByteArray(48) { (it * 9).toByte() }
        val recordHeader = ByteArray(Vlt1AesGcm.RECORD_HEADER_SIZE) { (it * 2).toByte() }
        val nonce = Vlt1AesGcm.payloadNonce(prefix, 7)
        val plaintext = "authenticated payload".toByteArray()
        val aad = Vlt1AesGcm.recordAad(header, metadataCiphertext, recordHeader)
        val ciphertext = Vlt1AesGcm.encrypt(key, nonce, aad, plaintext)

        val changedHeader = header.clone().also { it[30] = (it[30].toInt() xor 1).toByte() }
        val changedMetadata = metadataCiphertext.clone().also { it[0] = (it[0].toInt() xor 1).toByte() }
        val changedRecordHeader = recordHeader.clone().also { it[0] = (it[0].toInt() xor 1).toByte() }

        listOf(
            Vlt1AesGcm.recordAad(changedHeader, metadataCiphertext, recordHeader),
            Vlt1AesGcm.recordAad(header, changedMetadata, recordHeader),
            Vlt1AesGcm.recordAad(header, metadataCiphertext, changedRecordHeader)
        ).forEach { changedAad ->
            assertThrows(AEADBadTagException::class.java) {
                Vlt1AesGcm.decrypt(key, nonce, changedAad, ciphertext)
            }
        }
    }
}
