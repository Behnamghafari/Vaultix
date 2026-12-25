package ir.behnamghafari.vaultix.storage

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID

/**
 * A private, non-destructive copy of a user-selected content URI.
 *
 * The provider stream is consumed exactly once and closed. The selected source is
 * never modified. The staged file is deleted unless ownership is transferred by
 * retaining and eventually closing the returned handle.
 */
data class StagedPrivateSource(
    val file: File,
    val displayName: String,
    val mimeType: String?,
    val sizeBytes: Long
) : AutoCloseable {
    override fun close() {
        file.delete()
    }
}

class PrivateSourceStager(
    private val availableSpaceBytes: (File) -> Long = { it.usableSpace },
    private val minimumFreeSpaceBytes: Long = StorageCapacityPolicy.DEFAULT_RESERVE_BYTES
) {
    init {
        require(minimumFreeSpaceBytes >= 0L) { "Minimum free-space reserve cannot be negative" }
    }

    fun stage(
        openInput: () -> InputStream?,
        stagingDirectory: File,
        displayName: String,
        mimeType: String?,
        expectedSizeBytes: Long? = null
    ): StagedPrivateSource {
        require(stagingDirectory.isDirectory && stagingDirectory.canWrite()) {
            "Private staging directory is unavailable"
        }
        require(isSafeSourceName(displayName)) { "Source display name is unsafe" }
        require(expectedSizeBytes == null || expectedSizeBytes >= 0L) {
            "Expected source size is invalid"
        }
        require(mimeType == null || (mimeType.length <= 255 && mimeType.none {
            it.isWhitespace() || it.isISOControl()
        })) { "Source MIME type is invalid" }

        expectedSizeBytes?.let { expected ->
            StorageCapacityPolicy.requireAvailable(
                availableSpaceBytes(stagingDirectory), expected, minimumFreeSpaceBytes
            )
        }

        val input = openInput() ?: throw IllegalStateException("Selected source cannot be opened")
        val staged = File(stagingDirectory, "vaultix-source-${UUID.randomUUID()}.tmp")
        try {
            var total = 0L
            input.use { source ->
                FileOutputStream(staged).use { fileOut ->
                    total = SecureStreamCopy.copy(
                        input = source,
                        output = fileOut,
                        beforeWrite = { _, nextChunkBytes ->
                            StorageCapacityPolicy.requireAvailable(
                                availableSpaceBytes(stagingDirectory),
                                nextChunkBytes.toLong(),
                                minimumFreeSpaceBytes
                            )
                        }
                    )
                    fileOut.flush()
                    fileOut.fd.sync()
                }
            }
            require(expectedSizeBytes == null || total == expectedSizeBytes) {
                "Selected source size changed or could not be read completely"
            }
            return StagedPrivateSource(staged, displayName, mimeType, total)
        } catch (failure: Throwable) {
            staged.delete()
            throw failure
        }
    }

    private fun isSafeSourceName(value: String): Boolean =
        value.isNotBlank() && value.length <= 255 && value != "." && value != ".." &&
            value.none { it == '/' || it == '\\' || it == '\u0000' || it.isISOControl() }
}

/** Android adapter that obtains optional metadata and opens the selected content URI. */
class ContentResolverPrivateSourceStager(
    private val contentResolver: ContentResolver,
    private val stager: PrivateSourceStager = PrivateSourceStager()
) {
    fun stage(uri: Uri, stagingDirectory: File): StagedPrivateSource {
        var displayName: String? = null
        var sizeBytes: Long? = null
        runCatching {
            contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIndex >= 0 && !cursor.isNull(nameIndex)) {
                        displayName = cursor.getString(nameIndex)
                    }
                    val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                        sizeBytes = cursor.getLong(sizeIndex).takeIf { it >= 0L }
                    }
                }
            }
        }

        val name = displayName ?: uri.lastPathSegment
            ?.substringAfterLast('/')
            ?.takeIf { it.isNotBlank() }
            ?: "document"
        return stager.stage(
            openInput = { contentResolver.openInputStream(uri) },
            stagingDirectory = stagingDirectory,
            displayName = name,
            mimeType = contentResolver.getType(uri),
            expectedSizeBytes = sizeBytes
        )
    }
}
