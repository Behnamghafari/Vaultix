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
}
