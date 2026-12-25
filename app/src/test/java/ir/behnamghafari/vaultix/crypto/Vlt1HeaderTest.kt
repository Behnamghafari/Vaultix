package ir.behnamghafari.vaultix.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class Vlt1HeaderTest {
    private fun sample() = Vlt1Header(
        memoryKiB = Vlt1Header.DEFAULT_MEMORY_KIB,
        iterations = Vlt1Header.DEFAULT_ITERATIONS,
        parallelism = Vlt1Header.DEFAULT_PARALLELISM,
        chunkSize = Vlt1Header.DEFAULT_CHUNK_SIZE,
        salt = ByteArray(Vlt1Header.SALT_SIZE) { it.toByte() },
        noncePrefix = ByteArray(Vlt1Header.NONCE_PREFIX_SIZE) { (it + 1).toByte() },
        fileId = ByteArray(Vlt1Header.FILE_ID_SIZE) { (it + 2).toByte() }
    )

    @Test
    fun encodesExactly64BytesAndRoundTrips() {
        val encoded = sample().encode()
        assertEquals(64, encoded.size)
        assertEquals(sample(), Vlt1Header.decode(encoded))
    }

    @Test
    fun writesTheSpecifiedEightByteMagic() {
        assertArrayEquals(
            byteArrayOf(0x56, 0x4C, 0x54, 0x58, 0x0D, 0x0A, 0x1A, 0x00),
            sample().encode().copyOfRange(0, 8)
        )
    }

    @Test
    fun rejectsTruncatedHeader() {
        assertThrows(IllegalArgumentException::class.java) {
            Vlt1Header.decode(ByteArray(63))
        }
    }

    @Test
    fun rejectsUnsupportedMagic() {
        val bytes = sample().encode()
        bytes[0] = 0
        assertThrows(IllegalArgumentException::class.java) {
            Vlt1Header.decode(bytes)
        }
    }

    @Test
    fun rejectsOutOfRangeKdfMemoryBeforeAnyKdfCanRun() {
        val bytes = sample().encode()
        bytes[12] = 0
        bytes[13] = 0
        bytes[14] = 0
        bytes[15] = 1
        assertThrows(IllegalArgumentException::class.java) {
            Vlt1Header.decode(bytes)
        }
    }

    @Test
    fun rejectsInvalidChunkSize() {
        val invalid = sample().copy(chunkSize = 1)
        assertThrows(IllegalArgumentException::class.java) {
            invalid.encode()
        }
    }

    @Test
    fun rejectsUnsupportedFormatVersion() {
        val bytes = sample().encode()
        bytes[8] = 0
        bytes[9] = 2
        assertThrows(IllegalArgumentException::class.java) {
            Vlt1Header.decode(bytes)
        }
    }

    @Test
    fun rejectsUnsupportedKdfIdentifier() {
        val bytes = sample().encode()
        bytes[10] = 2
        assertThrows(IllegalArgumentException::class.java) {
            Vlt1Header.decode(bytes)
        }
    }

    @Test
    fun rejectsUnsupportedCipherIdentifier() {
        val bytes = sample().encode()
        bytes[11] = 2
        assertThrows(IllegalArgumentException::class.java) {
            Vlt1Header.decode(bytes)
        }
    }

    @Test
    fun rejectsOutOfRangeIterationsAndParallelism() {
        val invalidIterations = sample().encode().also {
            it[19] = 0
        }
        assertThrows(IllegalArgumentException::class.java) {
            Vlt1Header.decode(invalidIterations)
        }

        val invalidParallelism = sample().encode().also {
            it[23] = 5
        }
        assertThrows(IllegalArgumentException::class.java) {
            Vlt1Header.decode(invalidParallelism)
        }
    }

    @Test
    fun acceptsAllDocumentedKdfAndChunkSizeBoundaries() {
        val minimum = sample().copy(
            memoryKiB = Vlt1Header.MIN_MEMORY_KIB,
            iterations = Vlt1Header.MIN_ITERATIONS,
            parallelism = Vlt1Header.MIN_PARALLELISM,
            chunkSize = Vlt1Header.MIN_CHUNK_SIZE
        )
        val maximum = sample().copy(
            memoryKiB = Vlt1Header.MAX_MEMORY_KIB,
            iterations = Vlt1Header.MAX_ITERATIONS,
            parallelism = Vlt1Header.MAX_PARALLELISM,
            chunkSize = Vlt1Header.MAX_CHUNK_SIZE
        )

        assertEquals(minimum, Vlt1Header.decode(minimum.encode()))
        assertEquals(maximum, Vlt1Header.decode(maximum.encode()))
    }

    @Test
    fun encodesIntegerHeaderFieldsInBigEndianWireOrder() {
        val header = sample().copy(
            memoryKiB = 0x00010000,
            iterations = 0x00000003,
            parallelism = 0x00000002,
            chunkSize = 0x00010000
        )
        val encoded = header.encode()

        assertArrayEquals(byteArrayOf(0, 1, 0, 0), encoded.copyOfRange(12, 16))
        assertArrayEquals(byteArrayOf(0, 0, 0, 3), encoded.copyOfRange(16, 20))
        assertArrayEquals(byteArrayOf(0, 0, 0, 2), encoded.copyOfRange(20, 24))
        assertArrayEquals(byteArrayOf(0, 1, 0, 0), encoded.copyOfRange(24, 28))
    }
}
