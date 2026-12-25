package ir.behnamghafari.vaultix.storage

/**
 * Evaluates persisted SAF grants against Android's current permission snapshot.
 * A successful takePersistableUriPermission call alone is not proof that the
 * requested permission is still present for the exact document URI.
 */
object PersistedUriGrantPolicy {
    fun isReadGrantPersisted(uri: String, persistedReadUris: Set<String>): Boolean =
        uri.isNotBlank() && uri in persistedReadUris

    fun isWriteGrantPersisted(uri: String, persistedWriteUris: Set<String>): Boolean =
        uri.isNotBlank() && uri in persistedWriteUris

    fun hasReadWriteGrants(
        uri: String,
        persistedReadUris: Set<String>,
        persistedWriteUris: Set<String>
    ): Boolean = isReadGrantPersisted(uri, persistedReadUris) &&
        isWriteGrantPersisted(uri, persistedWriteUris)
}
