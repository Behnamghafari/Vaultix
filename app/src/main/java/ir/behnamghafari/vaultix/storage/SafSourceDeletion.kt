package ir.behnamghafari.vaultix.storage

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import java.io.FileNotFoundException
import java.net.URI

/**
 * A SAF delete is eligible only when the exact document still exists, is a regular
 * document, and its persisted read/write grants plus provider delete capability remain.
 * This is a preflight only; the provider can still revoke or reject the operation.
 */
enum class SafSourceDeletionEligibility {
    ALLOWED,
    SOURCE_MISSING,
    NOT_DOCUMENT_URI,
    NOT_REGULAR_FILE,
    READ_PERMISSION_MISSING,
    WRITE_PERMISSION_MISSING,
    DELETE_UNSUPPORTED
}

object SafSourceDeletionPolicy {
    fun evaluate(snapshot: StorageObjectSnapshot): SafSourceDeletionEligibility = when {
        !snapshot.exists -> SafSourceDeletionEligibility.SOURCE_MISSING
        !SafDocumentUriPolicy.isDocumentUri(snapshot.uri) ->
            SafSourceDeletionEligibility.NOT_DOCUMENT_URI
        snapshot.isDirectory != false -> SafSourceDeletionEligibility.NOT_REGULAR_FILE
        !snapshot.hasPersistedReadPermission ->
            SafSourceDeletionEligibility.READ_PERMISSION_MISSING
        !snapshot.hasPersistedWritePermission ->
            SafSourceDeletionEligibility.WRITE_PERMISSION_MISSING
        !snapshot.canDelete -> SafSourceDeletionEligibility.DELETE_UNSUPPORTED
        else -> SafSourceDeletionEligibility.ALLOWED
    }
}

/** SAF document URI classifier; a tree URI by itself is not a deletable document URI. */
internal object SafDocumentUriPolicy {
    fun isDocumentUri(value: String): Boolean {
        val parsed = runCatching { URI(value) }.getOrNull() ?: return false
        if (!parsed.scheme.equals("content", ignoreCase = true) ||
            parsed.rawAuthority.isNullOrBlank() ||
            parsed.rawUserInfo != null ||
            parsed.rawQuery != null ||
            parsed.rawFragment != null
        ) return false
        val segments = parsed.rawPath?.split('/')?.filter { it.isNotEmpty() } ?: return false
        return (segments.size == 2 && segments[0] == "document") ||
            (segments.size == 4 && segments[0] == "tree" && segments[2] == "document")
    }
}

enum class SafSourceDeletionResult {
    DELETED,
    NOT_ELIGIBLE,
    SOURCE_MISSING,
    PERMISSION_REVOKED,
    PROVIDER_REJECTED,
    PROVIDER_UNAVAILABLE
}

/**
 * Performs an exact SAF document deletion only after a fresh capability inspection.
 * Callers must invoke this only after a separate cryptographic output-verification
 * gate has succeeded. This class deliberately does not know about encryption state.
 */
class ContentResolverSafSourceDeleter(
    private val contentResolver: ContentResolver,
    private val storageAccess: StorageAccess,
    private val deleteDocument: (ContentResolver, Uri) -> Boolean = DocumentsContract::deleteDocument
) {
    fun deleteExactDocument(uri: String): SafSourceDeletionResult {
        val snapshot = try {
            storageAccess.inspect(uri)
        } catch (_: SecurityException) {
            return SafSourceDeletionResult.PERMISSION_REVOKED
        } catch (_: RuntimeException) {
            return SafSourceDeletionResult.PROVIDER_UNAVAILABLE
        }

        when (SafSourceDeletionPolicy.evaluate(snapshot)) {
            SafSourceDeletionEligibility.SOURCE_MISSING -> return SafSourceDeletionResult.SOURCE_MISSING
            SafSourceDeletionEligibility.ALLOWED -> Unit
            else -> return SafSourceDeletionResult.NOT_ELIGIBLE
        }

        return try {
            if (deleteDocument(contentResolver, Uri.parse(uri))) {
                SafSourceDeletionResult.DELETED
            } else {
                SafSourceDeletionResult.PROVIDER_REJECTED
            }
        } catch (_: SecurityException) {
            SafSourceDeletionResult.PERMISSION_REVOKED
        } catch (_: FileNotFoundException) {
            SafSourceDeletionResult.SOURCE_MISSING
        } catch (_: UnsupportedOperationException) {
            SafSourceDeletionResult.PROVIDER_REJECTED
        } catch (_: RuntimeException) {
            SafSourceDeletionResult.PROVIDER_UNAVAILABLE
        }
    }
}
