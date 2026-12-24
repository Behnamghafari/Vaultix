package ir.behnamghafari.vaultix.crypto

/**
 * Enforces the VLT1 unsigned 32-bit record-index space.
 *
 * The final record consumes an index too. Therefore data records may use
 * 0..MAX_RECORD_INDEX-1, while the final record may use MAX_RECORD_INDEX.
 * 0xFFFFFFFF remains reserved for metadata and is never a payload nonce.
 */
internal object Vlt1RecordIndexPolicy {
    const val MAX_RECORD_INDEX = Vlt1AesGcm.MAX_PAYLOAD_RECORD_INDEX

    fun requireDataIndex(index: Long) {
        require(index in 0 until MAX_RECORD_INDEX) {
            "VLT1 data record index leaves no nonce for the final record"
        }
    }

    fun requireFinalIndex(index: Long) {
        require(index in 0L..MAX_RECORD_INDEX) {
            "VLT1 final record index is outside the payload nonce range"
        }
    }

    fun requireWireRecordIndex(index: Long) {
        require(index in 0L..MAX_RECORD_INDEX) {
            "VLT1 record index is reserved or out of range"
        }
    }
}
