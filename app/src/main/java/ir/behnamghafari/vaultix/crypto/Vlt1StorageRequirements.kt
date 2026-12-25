package ir.behnamghafari.vaultix.crypto

/** Upper bounds for temporary VLT1 storage, including metadata and record overhead. */
internal object Vlt1StorageRequirements {
    fun encryptedOutputBytes(
        plaintextBytes: Long,
        chunkSize: Int = Vlt1Header.DEFAULT_CHUNK_SIZE
    ): Long {
        require(plaintextBytes >= 0L) { "Plaintext size cannot be negative" }
        require(chunkSize in Vlt1Header.MIN_CHUNK_SIZE..Vlt1Header.MAX_CHUNK_SIZE) {
            "Invalid VLT1 chunk size"
        }
        val dataRecords = if (plaintextBytes == 0L) 0L
        else ((plaintextBytes - 1L) / chunkSize.toLong()) + 1L
        val recordOverhead = Math.multiplyExact(
            dataRecords,
            (Vlt1AesGcm.RECORD_HEADER_SIZE + Vlt1AesGcm.TAG_SIZE_BYTES).toLong()
        )
        var total = Vlt1Header.FIXED_SIZE.toLong()
        total = Math.addExact(total, 4L)
        total = Math.addExact(total, Vlt1MetadataCodec.MAX_METADATA_BYTES.toLong())
        total = Math.addExact(total, plaintextBytes)
        total = Math.addExact(total, recordOverhead)
        total = Math.addExact(
            total,
            (Vlt1AesGcm.RECORD_HEADER_SIZE + Vlt1AesGcm.TAG_SIZE_BYTES).toLong()
        )
        return total
    }
}
