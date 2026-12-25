package ir.behnamghafari.vaultix.crypto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.EOFException
import java.io.FilterInputStream

class Vlt1FormatInspectorTest {
    private fun validHeader(): ByteArray = Vlt1Header(
        memoryKiB = Vlt1Header.DEFAULT_MEMORY_KIB,
        iterations = Vlt1Header.DEFAULT_ITERATIONS,
        parallelism = Vlt1Header.DEFAULT_PARALLELISM,
        chunkSize = Vlt1Header.DEFAULT_CHUNK_SIZE,
        salt = ByteArray(Vlt1Header.SALT_SIZE) { it.toByte() },
        noncePrefix = ByteArray(Vlt1Header.NONCE_PREFIX_SIZE) { (it + 1).toByte() },
        fileId = ByteArray(Vlt1Header.FILE_ID_SIZE) { (it + 2).toByte() }
    ).encode()

    @Test
    fun returnsValidatedPublicHeaderSummaryWithoutKdf() {
        val summary = Vlt1FormatInspector.inspect(ByteArrayInputStream(validHeader()))
        assertEquals(Vlt1Header.DEFAULT_MEMORY_KIB, summary?.memoryKiB)
        assertEquals(Vlt1Header.DEFAULT_ITERATIONS, summary?.iterations)
        assertEquals(Vlt1Header.DEFAULT_PARALLELISM, summary?.parallelism)
        assertEquals(Vlt1Header.DEFAULT_CHUNK_SIZE, summary?.chunkSize)
    }

    @Test
    fun returnsNullForNonVltInputAndRejectsTruncatedVltHeader() {
        assertNull(Vlt1FormatInspector.inspect(ByteArrayInputStream("not a vault".toByteArray())))
        assertThrows(EOFException::class.java) {
            Vlt1FormatInspector.inspect(ByteArrayInputStream(validHeader().copyOf(20)))
        }
    }

    @Test
    fun rejectsInvalidKdfParametersBeforeAnyPasswordWork() {
        val bytes = validHeader()
        // Argon2 memory cost starts at byte offset 12 in the fixed header.
        bytes[12] = 0
        bytes[13] = 0
        bytes[14] = 0
        bytes[15] = 1
        assertThrows(IllegalArgumentException::class.java) {
            Vlt1FormatInspector.inspect(ByteArrayInputStream(bytes))
        }
    }

    @Test
    fun makesProgressWhenProviderReturnsZeroForBulkReads() {
        val expected = validHeader()
        val input = object : FilterInputStream(ByteArrayInputStream(expected)) {
            private var zeroNextBulkRead = true

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (zeroNextBulkRead) {
                    zeroNextBulkRead = false
                    return 0
                }
                zeroNextBulkRead = true
                return super.read(buffer, offset, length)
            }
        }

        val summary = Vlt1FormatInspector.inspect(input)

        assertEquals(Vlt1Header.DEFAULT_MEMORY_KIB, summary?.memoryKiB)
        assertEquals(Vlt1Header.DEFAULT_CHUNK_SIZE, summary?.chunkSize)
    }

    @Test
    fun returnsNullWhenEofOccursBeforeMagicIsComplete() {
        assertNull(Vlt1FormatInspector.inspect(ByteArrayInputStream(byteArrayOf(0x56, 0x4C))))
    }
}
