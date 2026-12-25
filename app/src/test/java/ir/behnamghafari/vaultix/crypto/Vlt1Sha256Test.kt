package ir.behnamghafari.vaultix.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

class Vlt1Sha256Test {
    @Test
    fun hashesExactBytesAndCountsWhenProviderInitiallyReturnsZero() {
        val bytes = ByteArray(150_321) { (it * 31).toByte() }
        val input = object : ByteArrayInputStream(bytes) {
            private var returnZero = true
            override fun read(target: ByteArray, offset: Int, length: Int): Int {
                if (returnZero) { returnZero = false; return 0 }
                return super.read(target, offset, length)
            }
        }
        val result = Vlt1Sha256.compute(input, bufferSize = 1024)
        assertEquals(bytes.size.toLong(), result.sizeBytes)
        assertArrayEquals(MessageDigest.getInstance("SHA-256").digest(bytes), result.digest)
        result.digest.fill(0)
    }

    @Test
    fun hashesEmptyInput() {
        val result = Vlt1Sha256.compute(ByteArrayInputStream(byteArrayOf()))
        assertEquals(0L, result.sizeBytes)
        assertArrayEquals(MessageDigest.getInstance("SHA-256").digest(byteArrayOf()), result.digest)
        result.digest.fill(0)
    }

    @Test
    fun propagatesInputFailureInsteadOfReturningPartialDigest() {
        val input = object : InputStream() {
            override fun read(): Int = throw IOException("provider failed")
            override fun read(target: ByteArray, offset: Int, length: Int): Int =
                throw IOException("provider failed")
        }
        assertThrows(IOException::class.java) { Vlt1Sha256.compute(input) }
    }

    @Test
    fun rejectsNonPositiveBufferSize() {
        assertThrows(IllegalArgumentException::class.java) {
            Vlt1Sha256.compute(ByteArrayInputStream(byteArrayOf(1)), bufferSize = 0)
        }
    }
}
