package ir.behnamghafari.vaultix.storage

import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/**
 * Stable, non-sensitive MediaStore staging name derived from a durable operation-item ID.
 *
 * The item ID already exists in the Room journal before publication begins. Deriving the
 * marker from it lets startup recovery find a row created just before process death, even
 * when its content URI was never persisted. The raw ID is not exposed in shared storage.
 */
internal object MediaStoreRecoveryMarker {
    fun forOperationItem(itemId: String): String {
        require(itemId.isNotBlank() && itemId.length <= 256) {
            "A valid operation item ID is required"
        }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(itemId.toByteArray(StandardCharsets.UTF_8))
        val token = digest.joinToString("") { byte ->
            "%02x".format(byte.toInt() and 0xff)
        }
        return ".vaultix-pending-$token.tmp"
    }
}
