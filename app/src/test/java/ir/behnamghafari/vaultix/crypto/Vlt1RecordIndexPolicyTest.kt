package ir.behnamghafari.vaultix.crypto

import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class Vlt1RecordIndexPolicyTest {
    private val maximum = Vlt1RecordIndexPolicy.MAX_RECORD_INDEX

    @Test
    fun dataRecordsLeaveTheMaximumPayloadIndexForTheFinalRecord() {
        Vlt1RecordIndexPolicy.requireDataIndex(0L)
        Vlt1RecordIndexPolicy.requireDataIndex(maximum - 1L)

        assertThrows(IllegalArgumentException::class.java) {
            Vlt1RecordIndexPolicy.requireDataIndex(maximum)
        }
    }

    @Test
    fun finalRecordMayUseTheMaximumPayloadIndex() {
        Vlt1RecordIndexPolicy.requireFinalIndex(0L)
        Vlt1RecordIndexPolicy.requireFinalIndex(maximum)
    }

    @Test
    fun finalRecordRejectsReservedMetadataNonceAndNegativeIndexes() {
        assertThrows(IllegalArgumentException::class.java) {
            Vlt1RecordIndexPolicy.requireFinalIndex(maximum + 1L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            Vlt1RecordIndexPolicy.requireFinalIndex(-1L)
        }
    }

    @Test
    fun wireRecordIndexAcceptsMaximumButRejectsMetadataNonce() {
        Vlt1RecordIndexPolicy.requireWireRecordIndex(maximum)
        assertTrue(maximum == 0xFFFF_FFFEL)
        assertThrows(IllegalArgumentException::class.java) {
            Vlt1RecordIndexPolicy.requireWireRecordIndex(0xFFFF_FFFFL)
        }
    }
}
