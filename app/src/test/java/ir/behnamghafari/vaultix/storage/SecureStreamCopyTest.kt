package ir.behnamghafari.vaultix.storage

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.OutputStream

class SecureStreamCopyTest {
    @Test
    fun copiesLargeInputExactlyAndReturnsByteCount() {
        val expected = ByteArray(180_123) { (it * 31).toByte() }
        val output = ByteArrayOutputStream()

        val copied = SecureStreamCopy.copy(ByteArrayInputStream(expected), output, bufferSize = 4096)

        assertEquals(expected.size.toLong(), copied)
        assertArrayEquals(expected, output.toByteArray())
    }

    @Test
    fun makesProgressWhenProviderReturnsZeroForBulkRead() {
        val expected = byteArrayOf(7, 8, 9, 10)
        val source = object : FilterInputStream(ByteArrayInputStream(expected)) {
            private var returnZero = true

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (returnZero) {
                    returnZero = false
                    return 0
                }
                return super.read(buffer, offset, length)
            }
        }
        val output = ByteArrayOutputStream()

        val copied = SecureStreamCopy.copy(source, output, bufferSize = 2)

        assertEquals(expected.size.toLong(), copied)
        assertArrayEquals(expected, output.toByteArray())
    }

    @Test
    fun checksCapacityBeforeWritingEachChunk() {
        val output = ByteArrayOutputStream()
        var checks = 0
        assertThrows(IllegalStateException::class.java) {
            SecureStreamCopy.copy(
                input = ByteArrayInputStream(byteArrayOf(1, 2, 3, 4)),
                output = output,
                bufferSize = 2,
                beforeWrite = { copied, next ->
                    checks++
                    assertEquals(output.size().toLong(), copied)
                    assertEquals(2, next)
                    if (checks == 2) throw IllegalStateException("capacity exhausted")
                }
            )
        }
        assertEquals(2, checks)
        assertArrayEquals(byteArrayOf(1, 2), output.toByteArray())
    }

    @Test
    fun propagatesOutputFailureWithoutTakingOwnershipOfStreams() {
        var inputClosed = false
        val input = object : ByteArrayInputStream(byteArrayOf(1, 2, 3)) {
            override fun close() {
                inputClosed = true
                super.close()
            }
        }
        val output = object : OutputStream() {
            override fun write(value: Int) {
                throw IOException("disk full")
            }
        }

        assertThrows(IOException::class.java) {
            SecureStreamCopy.copy(input, output)
        }
        org.junit.Assert.assertEquals(false, inputClosed)
    }

    @Test
    fun rejectsInvalidBufferSizeBeforeReading() {
        var read = false
        val input = object : ByteArrayInputStream(byteArrayOf(1)) {
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                read = true
                return super.read(buffer, offset, length)
            }
        }

        assertThrows(IllegalArgumentException::class.java) {
            SecureStreamCopy.copy(input, ByteArrayOutputStream(), bufferSize = 0)
        }
        org.junit.Assert.assertEquals(false, read)
    }
}
