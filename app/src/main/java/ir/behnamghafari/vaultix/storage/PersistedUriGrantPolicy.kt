package ir.behnamghafari.vaultix.storage

/**
 * Evaluates persisted SAF read grants using Android's current persisted-grant snapshot.
 * A successful takePersistableUriPermission call alone is not treated as proof that
 * the exact URI is still present in the persisted permission list.
 */
object PersistedUriGrantPolicy {
    fun isReadGrantPersisted(uri: String, persistedReadUris: Set<String>): Boolean {
        if (uri.isBlank()) return false
        return uri in persistedReadUris
    }
}
