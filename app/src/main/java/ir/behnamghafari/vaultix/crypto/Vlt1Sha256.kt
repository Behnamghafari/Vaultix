package ir.behnamghafari.vaultix.crypto

import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/** Streaming SHA-256 with bounded memory and guaranteed progress for unusual providers. */
internal object Vlt1Sha256 {
    data class Result(val digest: ByteArray, val sizeBytes: Long)

    fun compute(file: File, bufferSize: Int = DEFAULT_BUFFER_SIZE): Result {
        require(file.isFile && file.canRead()) { "File is not readable for hashing" }
        return file.inputStream().use { compute(it, bufferSize) }
    }

    fun compute(input: InputStream, bufferSize: Int = DEFAULT_BUFFER_SIZE): Result {
        require(bufferSize > 0) { "Digest buffer size must be positive" }
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(bufferSize)
        var total = 0L
        try {
            while (true) {
                val count = input.read(buffer)
                when {
                    count < 0 -> break
                    count == 0 -> {
                        val single = input.read()
                        if (single < 0) break
                        digest.update(single.toByte())
                        total = Math.addExact(total, 1L)
                    }
                    else -> {
                        digest.update(buffer, 0, count)
                        total = Math.addExact(total, count.toLong())
                    }
                }
            }
            return Result(digest.digest(), total)
        } finally {
            buffer.fill(0)
        }
    }

    private const val DEFAULT_BUFFER_SIZE = 64 * 1024
}
