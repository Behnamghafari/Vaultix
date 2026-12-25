package ir.behnamghafari.vaultix.storage

import java.io.File
import java.io.InputStream
import ir.behnamghafari.vaultix.crypto.Vlt1Sha256

/**
 * Publishes authenticated plaintext through an app-owned pending MediaStore row.
 * The exact URI is journaled before bytes are written; publication happens only
 * after the stored bytes match the verified private plaintext by size and SHA-256.
 */
class JournaledMediaStorePlaintextPublisher(
    private val gateway: PendingMediaStoreGateway,
    private val openInput: (String) -> InputStream?
) {
    suspend fun publish(
        plaintextSource: File,
        operationItemId: String,
        displayName: String,
        mimeType: String,
        relativePath: String,
        persistPendingUri: suspend (String) -> Boolean
    ): String {
        require(plaintextSource.isFile && plaintextSource.canRead()) {
            "Verified plaintext source is not readable"
        }
        require(operationItemId.isNotBlank() && operationItemId.length <= 256) {
            "A valid operation item ID is required"
        }
        require(MediaStoreInputPolicy.isSafeDisplayName(displayName)) { "Invalid restored file name" }
        require(MediaStoreInputPolicy.isSafeMimeType(mimeType)) { "Invalid restored MIME type" }
        require(MediaStoreInputPolicy.isSafeRelativePath(relativePath)) { "Invalid destination path" }
        require(!gateway.exists(displayName, relativePath)) {
            "An item with this name already exists in the destination"
        }

        val marker = MediaStoreRecoveryMarker.forOperationItem(operationItemId)
        require(!gateway.exists(marker, relativePath)) {
            "A pending recovery marker already exists; recovery is required before retry"
        }

        var expectedDigest: ByteArray? = null
        var uri: String? = null
        var published = false
        try {
            val expected = Vlt1Sha256.compute(plaintextSource)
            expectedDigest = expected.digest
            val expectedSize = expected.sizeBytes
            uri = gateway.createPending(marker, mimeType, relativePath)
                ?: throw IllegalStateException("MediaStore did not create a pending restored output")

            check(persistPendingUri(uri)) {
                "Pending restored output URI could not be durably recorded"
            }

            gateway.openOutput(uri)?.use { output ->
                plaintextSource.inputStream().use { input -> SecureStreamCopy.copy(input, output) }
                output.flush()
            } ?: throw IllegalStateException("MediaStore output stream is unavailable")

            val storedInput = openInput(uri)
                ?: throw IllegalStateException("Stored restored output cannot be reopened")
            val actual = storedInput.use { input -> Vlt1Sha256.compute(input) }
            try {
                check(
                    actual.sizeBytes == expectedSize &&
                        java.security.MessageDigest.isEqual(expectedDigest ?: throw IllegalStateException("Expected digest was not created"), actual.digest)
                ) {
                    "Stored restored output did not match the verified plaintext"
                }
            } finally {
                actual.digest.fill(0)
            }

            check(gateway.renamePendingOutput(uri, displayName, relativePath)) {
                "MediaStore could not safely assign the restored file name"
            }
            check(gateway.publish(uri)) {
                "MediaStore could not publish the verified restored file"
            }
            published = true
            return uri
        } finally {
            expectedDigest?.fill(0)
            if (!published && uri != null) runCatching { gateway.delete(uri) }
        }
    }

}
