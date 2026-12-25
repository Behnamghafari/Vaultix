package ir.behnamghafari.vaultix.crypto

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Parser/serializer for the fixed 64-byte VLT1 header.
 *
 * This class validates structural parameters only. It does not derive keys,
 * authenticate data, or make a file safe to delete.
 */
data class Vlt1Header(
    val memoryKiB: Int,
    val iterations: Int,
    val parallelism: Int,
    val chunkSize: Int,
    val salt: ByteArray,
    val noncePrefix: ByteArray,
    val fileId: ByteArray
) {
    fun encode(): ByteArray {
        validate()
        return ByteBuffer.allocate(FIXED_SIZE)
            .order(ByteOrder.BIG_ENDIAN)
            .put(MAGIC)
            .putShort(VERSION.toShort())
            .put(KDF_ARGON2ID_V13.toByte())
            .put(CIPHER_AES_256_GCM.toByte())
            .putInt(memoryKiB)
            .putInt(iterations)
            .putInt(parallelism)
            .putInt(chunkSize)
            .put(salt)
            .put(noncePrefix)
            .put(fileId)
            .array()
    }

    fun validate() {
        require(memoryKiB in MIN_MEMORY_KIB..MAX_MEMORY_KIB) { "Invalid Argon2 memory cost" }
        require(iterations in MIN_ITERATIONS..MAX_ITERATIONS) { "Invalid Argon2 iteration count" }
        require(parallelism in MIN_PARALLELISM..MAX_PARALLELISM) { "Invalid Argon2 parallelism" }
        require(chunkSize in MIN_CHUNK_SIZE..MAX_CHUNK_SIZE) { "Invalid payload chunk size" }
        require(salt.size == SALT_SIZE) { "Invalid salt length" }
        require(noncePrefix.size == NONCE_PREFIX_SIZE) { "Invalid nonce prefix length" }
        require(fileId.size == FILE_ID_SIZE) { "Invalid file identifier length" }
    }

    override fun equals(other: Any?): Boolean =
        other is Vlt1Header &&
            memoryKiB == other.memoryKiB &&
            iterations == other.iterations &&
            parallelism == other.parallelism &&
            chunkSize == other.chunkSize &&
            salt.contentEquals(other.salt) &&
            noncePrefix.contentEquals(other.noncePrefix) &&
            fileId.contentEquals(other.fileId)

    override fun hashCode(): Int {
        var result = memoryKiB
        result = 31 * result + iterations
        result = 31 * result + parallelism
        result = 31 * result + chunkSize
        result = 31 * result + salt.contentHashCode()
        result = 31 * result + noncePrefix.contentHashCode()
        result = 31 * result + fileId.contentHashCode()
        return result
    }

    companion object {
        const val FIXED_SIZE = 64
        const val SALT_SIZE = 16
        const val NONCE_PREFIX_SIZE = 8
        const val FILE_ID_SIZE = 12
        const val MIN_MEMORY_KIB = 16_384
        const val MAX_MEMORY_KIB = 262_144
        const val MIN_ITERATIONS = 1
        const val MAX_ITERATIONS = 10
        const val MIN_PARALLELISM = 1
        const val MAX_PARALLELISM = 4
        const val MIN_CHUNK_SIZE = 64 * 1024
        const val MAX_CHUNK_SIZE = 4 * 1024 * 1024
        const val DEFAULT_MEMORY_KIB = 65_536
        const val DEFAULT_ITERATIONS = 3
        const val DEFAULT_PARALLELISM = 1
        const val DEFAULT_CHUNK_SIZE = 1024 * 1024

        private const val VERSION = 1
        private const val KDF_ARGON2ID_V13 = 1
        private const val CIPHER_AES_256_GCM = 1
        private val MAGIC = byteArrayOf(0x56, 0x4C, 0x54, 0x58, 0x0D, 0x0A, 0x1A, 0x00)

        fun decode(bytes: ByteArray): Vlt1Header {
            require(bytes.size == FIXED_SIZE) { "VLT1 fixed header must be exactly 64 bytes" }
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
            val magic = ByteArray(MAGIC.size)
            buffer.get(magic)
            require(magic.contentEquals(MAGIC)) { "Invalid VLT1 magic" }

            val version = buffer.short.toInt() and 0xFFFF
            require(version == VERSION) { "Unsupported VLT format version" }

            val kdfId = buffer.get().toInt() and 0xFF
            require(kdfId == KDF_ARGON2ID_V13) { "Unsupported KDF identifier" }

            val cipherId = buffer.get().toInt() and 0xFF
            require(cipherId == CIPHER_AES_256_GCM) { "Unsupported cipher identifier" }

            val header = Vlt1Header(
                memoryKiB = buffer.int,
                iterations = buffer.int,
                parallelism = buffer.int,
                chunkSize = buffer.int,
                salt = ByteArray(SALT_SIZE).also(buffer::get),
                noncePrefix = ByteArray(NONCE_PREFIX_SIZE).also(buffer::get),
                fileId = ByteArray(FILE_ID_SIZE).also(buffer::get)
            )
            header.validate()
            return header
        }
    }
}
