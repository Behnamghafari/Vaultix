package ir.behnamghafari.vaultix.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test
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
        assertEqualsBytes(plaintext, Vlt1AesGcm.decrypt(key, nonce, aad, ciphertext))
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
        assertNotEquals(
            Vlt1AesGcm.metadataNonce(prefix).toList(),
            Vlt1AesGcm.payloadNonce(prefix, 0).toList()
        )
    }

    @Test
    fun metadataAadIncludesLength() {
        val first = Vlt1AesGcm.metadataAad(header, 64)
        val second = Vlt1AesGcm.metadataAad(header, 65)
        assertNotEquals(first.toList(), second.toList())
    }

    private fun assertEqualsBytes(expected: ByteArray, actual: ByteArray) {
        assertArrayEquals(expected, actual)
    }
}
