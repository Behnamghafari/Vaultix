package ir.behnamghafari.vaultix.storage

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import java.io.FileNotFoundException
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * SAF/content:// implementation of non-destructive storage inspection.
 *
 * It never opens a URI for writing and never calls deleteDocument/delete. Write/delete
 * capability is inferred from provider document flags where available; unsupported
 * providers report the capability as false rather than being probed destructively.
 */
class ContentResolverStorageAccess(
    private val contentResolver: ContentResolver
) : StorageAccess {

    override fun inspect(uri: String): StorageObjectSnapshot {
        val parsed = runCatching { Uri.parse(uri) }.getOrNull()
            ?: return failed(uri, StorageInspectionFailure.INVALID_URI)

        if (parsed.scheme.isNullOrBlank()) {
            return failed(uri, StorageInspectionFailure.INVALID_URI)
        }

        return try {
            val persisted = contentResolver.persistedUriPermissions
            val hasReadGrant = persisted.any {
                it.isReadPermission && PersistedSafGrantMatcher.matches(uri, it.uri.toString())
            }
            val hasWriteGrant = persisted.any {
                it.isWritePermission && PersistedSafGrantMatcher.matches(uri, it.uri.toString())
            }

            var displayName: String? = null
            var sizeBytes: Long? = null
            var isDirectory: Boolean? = null
            var documentFlags: Int? = null
            var queryFound = false

            try {
                contentResolver.query(
                    parsed,
                    arrayOf(
                        OpenableColumns.DISPLAY_NAME,
                        OpenableColumns.SIZE,
                        DocumentsContract.Document.COLUMN_MIME_TYPE,
                        DocumentsContract.Document.COLUMN_FLAGS
                    ),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        queryFound = true
                        val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (nameIndex >= 0 && !cursor.isNull(nameIndex)) {
                            displayName = cursor.getString(nameIndex)
                        }
                        val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                            sizeBytes = cursor.getLong(sizeIndex).takeIf { it >= 0L }
                        }
                        val mimeIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                        if (mimeIndex >= 0 && !cursor.isNull(mimeIndex)) {
                            isDirectory = cursor.getString(mimeIndex) ==
                                DocumentsContract.Document.MIME_TYPE_DIR
                        }
                        val flagsIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_FLAGS)
                        if (flagsIndex >= 0 && !cursor.isNull(flagsIndex)) {
                            documentFlags = cursor.getInt(flagsIndex)
                        }
                    }
                }
            } catch (_: IllegalArgumentException) {
                // Non-DocumentsProvider URIs may not expose document columns.
            } catch (_: UnsupportedOperationException) {
                // Provider does not implement query metadata.
            }

            val canRead = try {
                contentResolver.openFileDescriptor(parsed, "r")?.use { true } ?: false
            } catch (_: FileNotFoundException) {
                false
            }

            val exists = queryFound || canRead
            val flags = documentFlags
            StorageObjectSnapshot(
                uri = parsed.toString(),
                exists = exists,
                displayName = displayName,
                sizeBytes = sizeBytes,
                canRead = canRead,
                canWrite = (flags?.and(DocumentsContract.Document.FLAG_SUPPORTS_WRITE) ?: 0) != 0,
                canDelete = (flags?.and(DocumentsContract.Document.FLAG_SUPPORTS_DELETE) ?: 0) != 0,
                hasPersistedReadPermission = hasReadGrant,
                hasPersistedWritePermission = hasWriteGrant,
                isDirectory = isDirectory,
                failure = if (exists) null else StorageInspectionFailure.NOT_FOUND
            )
        } catch (_: SecurityException) {
            failed(parsed.toString(), StorageInspectionFailure.PERMISSION_DENIED)
        } catch (_: FileNotFoundException) {
            failed(parsed.toString(), StorageInspectionFailure.NOT_FOUND)
        } catch (_: UnsupportedOperationException) {
            failed(parsed.toString(), StorageInspectionFailure.UNSUPPORTED)
        } catch (_: RuntimeException) {
            failed(parsed.toString(), StorageInspectionFailure.PROVIDER_UNAVAILABLE)
        }
    }

    private fun failed(uri: String, failure: StorageInspectionFailure) =
        StorageObjectSnapshot(
            uri = uri,
            exists = false,
            displayName = null,
            sizeBytes = null,
            canRead = false,
            canWrite = false,
            canDelete = false,
            hasPersistedReadPermission = false,
            hasPersistedWritePermission = false,
            isDirectory = null,
            failure = failure
        )
}

/**
 * Matches an exact persisted URI or a document URI that is a child of the
 * same persisted SAF tree. Provider authority and decoded tree ID must match.
 * A plain /document/{id} URI never inherits a /tree/{id} grant.
 */
internal object PersistedSafGrantMatcher {

    fun matches(targetUri: String, persistedUri: String): Boolean {
        if (targetUri == persistedUri) return true

        val target = parse(targetUri) ?: return false
        val persisted = parse(persistedUri) ?: return false

        if (!target.scheme.equals("content", ignoreCase = true) ||
            !persisted.scheme.equals("content", ignoreCase = true) ||
            !target.rawAuthority.equals(persisted.rawAuthority, ignoreCase = true)
        ) {
            return false
        }

        val targetSegments = pathSegments(target.rawPath) ?: return false
        val persistedSegments = pathSegments(persisted.rawPath) ?: return false

        // Child document URI: /tree/{treeId}/document/{documentId}
        if (targetSegments.size != 4 ||
            targetSegments[0] != "tree" ||
            targetSegments[2] != "document"
        ) {
            return false
        }

        // Persisted tree URI: /tree/{treeId}
        if (persistedSegments.size != 2 || persistedSegments[0] != "tree") {
            return false
        }

        val targetTreeId = decode(targetSegments[1]) ?: return false
        val persistedTreeId = decode(persistedSegments[1]) ?: return false
        return targetTreeId == persistedTreeId
    }

    private fun parse(value: String): URI? =
        runCatching { URI(value) }.getOrNull()

    private fun pathSegments(rawPath: String?): List<String>? {
        if (rawPath.isNullOrEmpty() || !rawPath.startsWith("/")) return null
        return rawPath.split('/').drop(1).takeIf { segments ->
            segments.none { it.isEmpty() }
        }
    }

    private fun decode(value: String): String? =
        runCatching {
            URLDecoder.decode(value.replace("+", "%2B"), StandardCharsets.UTF_8.name())
        }.getOrNull()
}
