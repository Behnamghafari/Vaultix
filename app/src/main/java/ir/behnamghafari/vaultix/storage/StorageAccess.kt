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
 * Authenticates a VLT1 encrypted output by reopening the exact URI and validating
 * its metadata, every record, final authenticator, and EOF.
 *
 * The password buffer is a short-lived copy owned by the caller. Implementations
 * must not retain it and should use it only synchronously during this call.
 * This verifier contract is for encrypted VLT1 outputs, not restored plaintext files.
 */
fun interface StorageOutputVerifier {
    fun verify(outputUri: String, passwordUtf8: ByteArray): Boolean
}
