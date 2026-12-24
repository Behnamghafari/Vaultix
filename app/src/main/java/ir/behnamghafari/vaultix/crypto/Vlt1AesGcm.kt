package ir.behnamghafari.vaultix.crypto

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Small, independently authenticated AES-256-GCM records used by VLT1.
 * Each call creates a fresh Cipher instance: GCM is never streamed as one
 * unbounded message, so memory use is limited to one bounded record.
 */
object Vlt1AesGcm {
    const val TAG_SIZE_BYTES = 16
    const val NONCE_SIZE_BYTES = 12
    const val RECORD_HEADER_SIZE = 9
    const val METADATA_NONCE_INDEX = -1 // unsigned 0xFFFFFFFF, reserved for metadata

    fun metadataNonce(noncePrefix: ByteArray): ByteArray =
        nonceFor(noncePrefix, METADATA_NONCE_INDEX)

    fun payloadNonce(noncePrefix: ByteArray, recordIndex: Int): ByteArray {
        require(recordIndex >= 0) { "Payload record index must be non-negative" }
        return nonceFor(noncePrefix, recordIndex)
    }

    private fun nonceFor(noncePrefix: ByteArray, index: Int): ByteArray {
        require(noncePrefix.size == Vlt1Header.NONCE_PREFIX_SIZE) { "Nonce prefix must be 8 bytes" }
        return ByteBuffer.allocate(NONCE_SIZE_BYTES)
            .order(ByteOrder.BIG_ENDIAN)
            .put(noncePrefix)
            .putInt(index)
            .array()
    }

    fun metadataAad(fixedHeader: ByteArray, metadataCiphertextLength: Int): ByteArray {
        require(fixedHeader.size == Vlt1Header.FIXED_SIZE)
        require(metadataCiphertextLength in TAG_SIZE_BYTES..(64 * 1024))
        return ByteBuffer.allocate(fixedHeader.size + 4)
            .order(ByteOrder.BIG_ENDIAN)
            .put(fixedHeader)
            .putInt(metadataCiphertextLength)
            .array()
    }

    fun recordAad(
        fixedHeader: ByteArray,
        metadataCiphertextIncludingTag: ByteArray,
        exactRecordHeader: ByteArray
    ): ByteArray {
        require(fixedHeader.size == Vlt1Header.FIXED_SIZE)
        require(metadataCiphertextIncludingTag.size in TAG_SIZE_BYTES..(64 * 1024))
        require(exactRecordHeader.size == RECORD_HEADER_SIZE)
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(fixedHeader + metadataCiphertextIncludingTag)
        return digest + exactRecordHeader
    }

    fun encrypt(key: ByteArray, nonce: ByteArray, aad: ByteArray, plaintext: ByteArray): ByteArray =
        crypt(Cipher.ENCRYPT_MODE, key, nonce, aad, plaintext)

    fun decrypt(key: ByteArray, nonce: ByteArray, aad: ByteArray, ciphertextAndTag: ByteArray): ByteArray =
        crypt(Cipher.DECRYPT_MODE, key, nonce, aad, ciphertextAndTag)

    private fun crypt(
        mode: Int,
        key: ByteArray,
        nonce: ByteArray,
        aad: ByteArray,
        input: ByteArray
    ): ByteArray {
        require(key.size == 32) { "VLT1 requires a 256-bit AES key" }
        require(nonce.size == NONCE_SIZE_BYTES) { "GCM nonce must be 12 bytes" }
        val maximumInputSize = if (mode == Cipher.ENCRYPT_MODE) {
            Vlt1Header.MAX_CHUNK_SIZE
        } else {
            Vlt1Header.MAX_CHUNK_SIZE + TAG_SIZE_BYTES
        }
        require(input.size <= maximumInputSize) {
            "Record exceeds the maximum bounded payload size"
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD(aad)
        return cipher.doFinal(input)
    }
}
