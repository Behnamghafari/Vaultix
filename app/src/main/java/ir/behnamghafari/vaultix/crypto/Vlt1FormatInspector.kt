package ir.behnamghafari.vaultix.crypto

import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.InputStream

data class Vlt1ContainerSummary(
    val memoryKiB: Int,
    val iterations: Int,
    val parallelism: Int,
    val chunkSize: Int
)

/**
 * Reads and validates only the fixed public header. A summary is structural
 * information, not proof that the file is authentic or decryptable.
 * No password or KDF work is performed here.
 */
object Vlt1FormatInspector {
    private val magic = byteArrayOf(0x56, 0x4C, 0x54, 0x58, 0x0D, 0x0A, 0x1A, 0x00)

    fun inspect(file: File): Vlt1ContainerSummary? {
        require(file.isFile && file.canRead()) { "Container file is not readable" }
        return FileInputStream(file).use(::inspect)
    }

    fun inspect(input: InputStream): Vlt1ContainerSummary? {
        val headerBytes = ByteArray(Vlt1Header.FIXED_SIZE)
        try {
            val magicRead = readHeaderBytes(input, headerBytes, 0, magic.size)
            if (!magicRead) return null
            if (!matchesMagic(headerBytes)) return null

            if (!readHeaderBytes(input, headerBytes, magic.size, headerBytes.size - magic.size)) {
                throw EOFException("Truncated VLT1 fixed header")
            }

            val header = Vlt1Header.decode(headerBytes)
            return Vlt1ContainerSummary(
                memoryKiB = header.memoryKiB,
                iterations = header.iterations,
                parallelism = header.parallelism,
                chunkSize = header.chunkSize
            )
        } finally {
            // Header fields include public salts/identifiers; clear the temporary
            // parsing buffer consistently and avoid retaining an extra magic copy.
            headerBytes.fill(0)
        }
    }

    /**
     * Reads exactly [length] bytes, treating a zero-length bulk read as an
     * unusual provider response and falling back to one byte to guarantee
     * progress instead of spinning indefinitely.
     */
    private fun readHeaderBytes(
        input: InputStream,
        target: ByteArray,
        offset: Int,
        length: Int
    ): Boolean {
        var position = offset
        val end = offset + length
        while (position < end) {
            val count = input.read(target, position, end - position)
            when {
                count < 0 -> return false
                count == 0 -> {
                    val single = input.read()
                    if (single < 0) return false
                    target[position++] = single.toByte()
                }
                else -> position += count
            }
        }
        return true
    }

    private fun matchesMagic(header: ByteArray): Boolean {
        for (index in magic.indices) {
            if (header[index] != magic[index]) return false
        }
        return true
    }
}
