package ir.behnamghafari.vaultix.storage

import java.io.File

/**
 * MediaStore publisher that journals the exact pending URI before writing any bytes.
 *
 * The callback must durably persist [uri] (normally through VaultOperationDao) and
 * return true only when exactly one journal row was updated. A false result aborts
 * publication and the pending row is cleaned up. The URI is immutable for the
 * operation; retries must reconcile the journaled URI rather than create a replacement.
 *
 * There is an unavoidable process-death window between MediaStore insertion and the
 * callback's durable write. A pending row created in that window is unjournaled and
 * must be handled by a separately designed, ownership-verified orphan reconciliation
 * process. This class does not claim to close that window.
 */
class JournaledMediaStorePendingOutputPublisher(
    private val gateway: PendingMediaStoreGateway
) {
    suspend fun publish(
        encryptedSource: File,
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
        require(displayName.isNotBlank() && displayName.length <= 255 &&
            displayName.none { it == '/' || it.code == 92 || it.code == 0 }) {
            "Invalid output display name"
        }
        require(mimeType.isNotBlank() && mimeType.length <= 255) { "Invalid MIME type" }
        require(isSafeRelativePath(relativePath)) { "Invalid MediaStore relative path" }
        require(!gateway.exists(displayName, relativePath)) {
            "An item with this name already exists in the destination"
        }

        val uri = gateway.createPending(displayName, mimeType, relativePath)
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
