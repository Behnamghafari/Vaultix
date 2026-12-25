package ir.behnamghafari.vaultix.crypto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class Vlt1StorageRequirementsTest {
    @Test
    fun includesHeaderMetadataAndFinalRecordForEmptyFile() {
        assertEquals(
            Vlt1Header.FIXED_SIZE.toLong() + 4L +
                Vlt1MetadataCodec.MAX_METADATA_BYTES +
                Vlt1AesGcm.RECORD_HEADER_SIZE + Vlt1AesGcm.TAG_SIZE_BYTES,
            Vlt1StorageRequirements.encryptedOutputBytes(0L)
        )
    }

    @Test
    fun countsDataRecordOverheadAtChunkBoundaries() {
        val emptyBase = Vlt1StorageRequirements.encryptedOutputBytes(0L)
        val oneChunk = Vlt1StorageRequirements.encryptedOutputBytes(
            Vlt1Header.DEFAULT_CHUNK_SIZE.toLong()
        )
        val twoChunks = Vlt1StorageRequirements.encryptedOutputBytes(
            Vlt1Header.DEFAULT_CHUNK_SIZE.toLong() + 1L
        )
        val recordOverhead = (Vlt1AesGcm.RECORD_HEADER_SIZE + Vlt1AesGcm.TAG_SIZE_BYTES).toLong()
        assertEquals(emptyBase + Vlt1Header.DEFAULT_CHUNK_SIZE + recordOverhead, oneChunk)
        assertEquals(
            emptyBase + Vlt1Header.DEFAULT_CHUNK_SIZE + 1L + 2L * recordOverhead,
            twoChunks
        )
    }

    @Test
    fun rejectsOverflowInsteadOfReturningAnUndersizedEstimate() {
        assertThrows(ArithmeticException::class.java) {
            Vlt1StorageRequirements.encryptedOutputBytes(Long.MAX_VALUE)
        }
    }
}
