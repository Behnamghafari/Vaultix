package ir.behnamghafari.vaultix.storage

import java.io.File

/**
 * MediaStore publisher that journals the exact pending URI before writing any bytes.
 *
 * A deterministic staging display name makes the insert-before-journal crash window
 * discoverable. After the URI is durably journaled and the encrypted bytes authenticate,
 * the exact still-pending row is renamed to the requested user-facing name and then
 * published. A crash before journaling leaves the marker name; a crash after journaling
 * can be reconciled by the exact persisted URI, including after the rename.
 */
class JournaledMediaStorePendingOutputPublisher(
    private val gateway: PendingMediaStoreGateway
) {
    suspend fun publish(
        encryptedSource: File,
        operationItemId: String,
        displayName: String,
        mimeType: String,
        relativePath: String,
        passwordUtf8: ByteArray,
        verifier: StorageOutputVerifier,
        persistPendingUri: suspend (uri: String) -> Boolean
    ): String {
        require(encryptedSource.isFile && encryptedSource.canRead()) {
            "Encrypted source is not readable"
        }
        require(operationItemId.isNotBlank()) { "Operation item ID is required" }
        require(displayName.isNotBlank() && displayName.length <= 255 &&
            displayName.none { it == '/' || it.code == 92 || it.code == 0 }) {
            "Invalid output display name"
        }
        require(mimeType.isNotBlank() && mimeType.length <= 255) { "Invalid MIME type" }
        require(isSafeRelativePath(relativePath)) { "Invalid MediaStore relative path" }
        require(!gateway.exists(displayName, relativePath)) {
            "An item with this name already exists in the destination"
        }

        val recoveryMarker = MediaStoreRecoveryMarker.forOperationItem(operationItemId)
        require(!gateway.exists(recoveryMarker, relativePath)) {
            "A pending recovery marker already exists; recovery is required before retry"
        }

        val uri = gateway.createPending(recoveryMarker, mimeType, relativePath)
            ?: throw IllegalStateException("MediaStore did not create a pending output")
        var published = false
        try {
            check(persistPendingUri(uri)) {
                "Pending output URI could not be durably recorded; output was not written"
            }

            gateway.openOutput(uri)?.use { output ->
                encryptedSource.inputStream().use { input -> input.copyTo(output) }
                output.flush()
            } ?: throw IllegalStateException("MediaStore output stream is unavailable")

            check(verifier.verify(uri, passwordUtf8)) {
                "MediaStore output failed VLT1 authentication"
            }
            check(gateway.renamePendingOutput(uri, displayName, relativePath)) {
                "MediaStore could not safely assign the final output name"
            }
            check(gateway.publish(uri)) {
                "MediaStore could not make the verified output visible"
            }
            published = true
            return uri
        } finally {
            if (!published) runCatching { gateway.delete(uri) }
        }
    }

    private fun isSafeRelativePath(path: String): Boolean {
        if (path.isBlank() || path.startsWith('/') || path.startsWith(92.toChar())) return false
        if (path.any { it.code == 0 || it.code == 92 }) return false
        val segments = path.split('/').filter { it.isNotEmpty() }
        return segments.isNotEmpty() && segments.none { it == "." || it == ".." }
    }
}
