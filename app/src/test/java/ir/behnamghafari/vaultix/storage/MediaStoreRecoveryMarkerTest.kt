package ir.behnamghafari.vaultix.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertFalse
import org.junit.Test

class MediaStoreRecoveryMarkerTest {
    @Test
    fun markerIsStableForTheSameJournalItem() {
        assertEquals(
            MediaStoreRecoveryMarker.forOperationItem("item-123"),
            MediaStoreRecoveryMarker.forOperationItem("item-123")
        )
    }

    @Test
    fun differentJournalItemsProduceDifferentMarkers() {
        assertNotEquals(
            MediaStoreRecoveryMarker.forOperationItem("item-123"),
            MediaStoreRecoveryMarker.forOperationItem("item-456")
        )
    }

    @Test
    fun markerIsSafeAndDoesNotExposeTheRawItemId() {
        val itemId = "private-operation-item-id"
        val marker = MediaStoreRecoveryMarker.forOperationItem(itemId)

        assertFalse(marker.contains(itemId))
        assertEquals(true, marker.matches(Regex("""\.vaultix-pending-[0-9a-f]{64}\.tmp""")))
    }

    @Test
    fun blankOrOversizedItemIdIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            MediaStoreRecoveryMarker.forOperationItem("  ")
        }
        assertThrows(IllegalArgumentException::class.java) {
            MediaStoreRecoveryMarker.forOperationItem("x".repeat(257))
        }
    }
}
