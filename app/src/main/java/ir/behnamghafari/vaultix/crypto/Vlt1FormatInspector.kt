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
        var offset = 0
        while (offset < magic.size) {
            val count = input.read(headerBytes, offset, magic.size - offset)
            if (count < 0) return null
            if (count == 0) continue
            offset += count
        }
        if (!headerBytes.copyOfRange(0, magic.size).contentEquals(magic)) return null

        while (offset < headerBytes.size) {
            val count = input.read(headerBytes, offset, headerBytes.size - offset)
            if (count < 0) throw EOFException("Truncated VLT1 fixed header")
            if (count == 0) continue
            offset += count
        }
        val header = Vlt1Header.decode(headerBytes)
        return Vlt1ContainerSummary(
            memoryKiB = header.memoryKiB,
            iterations = header.iterations,
            parallelism = header.parallelism,
            chunkSize = header.chunkSize
        )
    }
}
