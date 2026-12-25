package ir.behnamghafari.vaultix.storage

import ir.behnamghafari.vaultix.crypto.Vlt1Sha256
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID

/**
 * Atomically stores an authenticated VLT1 container inside Vaultix's private files directory.
 * The journal receives the exact FileProvider URI before any bytes are written. A completed
 * file is never exposed through shared storage or ordinary file-manager browsing.
 */
class PrivateVaultOutputPublisher(
    private val vaultDirectory: File,
    private val uriForFile: (File) -> String
) {
    suspend fun publish(
        encryptedSource: File,
        operationItemId: String,
        displayName: String,
        passwordUtf8: ByteArray,
        verifier: StorageOutputVerifier,
        persistPendingUri: suspend (String) -> Boolean
    ): String {
        require(encryptedSource.isFile && encryptedSource.canRead()) {
            "Encrypted source is not readable"
        }
        require(operationItemId.isNotBlank() && operationItemId.length <= 256) {
            "A valid operation item ID is required"
        }
        require(MediaStoreInputPolicy.isSafeDisplayName(displayName)) {
            "Invalid encrypted file name"
        }
        require(Files.isDirectory(vaultDirectory.toPath(), LinkOption.NOFOLLOW_LINKS) &&
            vaultDirectory.canWrite()) {
            "Private vault storage is unavailable"
        }

        val root = vaultDirectory.canonicalFile
        val finalName = uniqueName(displayName, root)
        val target = File(root, finalName)
        require(target.canonicalFile.parentFile == root && !Files.exists(
            target.toPath(), LinkOption.NOFOLLOW_LINKS
        )) { "Private vault destination is not available" }

        val uri = uriForFile(target)
        check(uri.startsWith("content://")) { "A private content URI is required" }
        check(persistPendingUri(uri)) {
            "Private vault output URI could not be durably recorded"
        }

        val staging = File(root, "vaultix-${UUID.randomUUID()}.tmp")
        var movedIntoVault = false
        try {
            check(staging.createNewFile()) { "Private vault staging file could not be created" }
            FileOutputStream(staging).use { output ->
                encryptedSource.inputStream().use { input ->
                    SecureStreamCopy.copy(input, output)
                }
                output.flush()
                output.fd.sync()
            }

            val sourceDigest = Vlt1Sha256.compute(encryptedSource)
            val stagedDigest = Vlt1Sha256.compute(staging)
            try {
                check(sourceDigest.sizeBytes == stagedDigest.sizeBytes &&
                    MessageDigest.isEqual(sourceDigest.digest, stagedDigest.digest)) {
                    "Private vault copy did not match the verified encrypted source"
                }
            } finally {
                sourceDigest.digest.fill(0)
                stagedDigest.digest.fill(0)
            }

            Files.move(staging.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            movedIntoVault = true
            check(verifier.verify(uri, passwordUtf8)) {
                "Private vault output failed VLT1 authentication"
            }
            return uri
        } catch (failure: Throwable) {
            // A failed in-process verification is safe to remove. A process death after
            // the atomic move is handled as a journaled recovery case, never guessed at.
            if (movedIntoVault) runCatching { Files.deleteIfExists(target.toPath()) }
            throw failure
        } finally {
            runCatching { Files.deleteIfExists(staging.toPath()) }
        }
    }

    private fun uniqueName(displayName: String, root: File): String {
        if (!File(root, displayName).exists()) return displayName
        val dot = displayName.lastIndexOf('.')
        val base = if (dot > 0) displayName.substring(0, dot) else displayName
        val extension = if (dot > 0) displayName.substring(dot) else ""
        for (index in 1..9999) {
            val suffix = " ($index)"
            val baseLimit = 255 - suffix.length - extension.length
            require(baseLimit > 0) { "Encrypted file extension is too long" }
            val candidate = base.take(baseLimit) + suffix + extension
            if (!File(root, candidate).exists()) return candidate
        }
        throw IllegalStateException("Unable to find an available private vault file name")
    }
}
