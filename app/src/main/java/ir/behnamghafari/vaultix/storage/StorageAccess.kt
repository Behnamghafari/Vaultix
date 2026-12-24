package ir.behnamghafari.vaultix.storage

/**
 * A non-destructive snapshot of a user-selected storage object.
 *
 * Capability flags are advisory. A provider can revoke access between inspection and use,
 * so every operation must still handle SecurityException and provider failures.
 */
data class StorageObjectSnapshot(
    val uri: String,
    val exists: Boolean,
    val displayName: String?,
    val sizeBytes: Long?,
    val canRead: Boolean,
    val canWrite: Boolean,
    val canDelete: Boolean,
    val hasPersistedReadPermission: Boolean,
    val hasPersistedWritePermission: Boolean,
    val isDirectory: Boolean?,
    val failure: StorageInspectionFailure? = null
)

enum class StorageInspectionFailure {
    INVALID_URI,
    PERMISSION_DENIED,
    NOT_FOUND,
    PROVIDER_UNAVAILABLE,
    UNSUPPORTED
}

/** Read-only inspection contract. Implementations must never mutate or delete the target. */
fun interface StorageAccess {
    fun inspect(uri: String): StorageObjectSnapshot
}

/**
 * Must reopen the exact output URI and validate its complete contents.
 * For LOCK this means authenticating every VLT1 record and final EOF.
 * For UNLOCK this means checking the restored file against authenticated metadata/digest.
 */
fun interface StorageOutputVerifier {
    fun verify(outputUri: String): Boolean
}
