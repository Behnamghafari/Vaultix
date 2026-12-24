package ir.behnamghafari.vaultix.storage

import android.content.ContentResolver
import android.net.Uri
import ir.behnamghafari.vaultix.crypto.Vlt1Container
import java.io.File

/**
 * Reopens a SAF/content URI and authenticates the complete VLT1 container.
 *
 * The container owns and closes the stream. Any verified plaintext is created only
 * in the supplied private app directory and is deleted before this method returns.
 */
class Vlt1ContentResolverOutputVerifier(
    private val contentResolver: ContentResolver,
    private val container: Vlt1Container,
    private val privateTempDirectory: File
) : StorageOutputVerifier {

    override fun verify(outputUri: String, passwordUtf8: ByteArray): Boolean {
        if (!privateTempDirectory.isDirectory || !privateTempDirectory.canWrite()) return false

        val parsedUri = runCatching { Uri.parse(outputUri) }.getOrNull() ?: return false
        val input = try {
            contentResolver.openInputStream(parsedUri) ?: return false
        } catch (_: Exception) {
            return false
        }

        return try {
            val verified = container.decryptToPrivateTemp(
                encryptedInput = input,
                passwordUtf8 = passwordUtf8,
                privateTempDirectory = privateTempDirectory
            )
            try {
                true
            } finally {
                verified.close()
            }
        } catch (_: Exception) {
            // Authentication, provider, I/O, and malformed-container failures all fail closed.
            false
        }
    }
}
