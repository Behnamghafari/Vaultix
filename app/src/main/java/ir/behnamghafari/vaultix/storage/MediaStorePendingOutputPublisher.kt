package ir.behnamghafari.vaultix.storage

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import java.io.File
import java.io.OutputStream

/**
 * MediaStore transaction for publishing an already encrypted VLT1 file.
 *
 * The row remains IS_PENDING=1 while bytes are copied and authenticated. It becomes
 * visible only after the verifier has reopened the exact MediaStore URI and validated
 * the complete VLT1 container. A newly inserted row is addressed by URI, so an existing
 * row is never opened for replacement. A preflight name check rejects ordinary
 * collisions; MediaStore does not provide a portable unique-name constraint, so a
 * concurrent creator may still produce a second row with the same display name.
 *
 * This API is available only on Android 10+. SAF document providers require a separate
 * provider-specific transaction and are deliberately not routed through this class.
 */
class MediaStorePendingOutputPublisher(
    private val gateway: PendingMediaStoreGateway
) {
    fun publish(
        encryptedSource: File,
        displayName: String,
        mimeType: String,
        relativePath: String,
        passwordUtf8: ByteArray,
        verifier: StorageOutputVerifier
    ): String {
        require(encryptedSource.isFile && encryptedSource.canRead()) {
            "Encrypted source is not readable"
        }
        require(MediaStoreInputPolicy.isSafeDisplayName(displayName)) {
            "Invalid output display name"
        }
        require(MediaStoreInputPolicy.isSafeMimeType(mimeType)) { "Invalid MIME type" }
        require(MediaStoreInputPolicy.isSafeRelativePath(relativePath)) {
            "Invalid MediaStore relative path"
        }
        require(!gateway.exists(displayName, relativePath)) {
            "An item with this name already exists in the destination"
        }

        val uri = gateway.createPending(displayName, mimeType, relativePath)
            ?: throw IllegalStateException("MediaStore did not create a pending output")
        var published = false
        try {
            gateway.openOutput(uri)?.use { output ->
                encryptedSource.inputStream().use { input -> input.copyTo(output) }
                output.flush()
            } ?: throw IllegalStateException("MediaStore output stream is unavailable")

            require(verifier.verify(uri, passwordUtf8)) {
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
}

/** Small seam for deterministic transaction tests without Android framework mocks. */
enum class PendingOutputInspection {
    OWNED_PENDING,
    MISSING,
    PRESENT_BUT_NOT_OWNED_OR_VISIBLE,
    UNKNOWN
}

enum class MarkerOutputInspection {
    OWNED_PENDING,
    MISSING,
    UNSAFE_OR_UNKNOWN
}

interface PendingMediaStoreGateway {
    /**
     * Distinguishes confirmed absence from an existing unsafe row and provider/query failure.
     * Implementations must return MISSING only after a successful query with zero rows.
     */
    fun inspectPendingOutput(uri: String, packageName: String): PendingOutputInspection =
        if (isPendingOwnedBy(uri, packageName)) {
            PendingOutputInspection.OWNED_PENDING
        } else {
            PendingOutputInspection.UNKNOWN
        }
    fun exists(displayName: String, relativePath: String): Boolean
    fun createPending(displayName: String, mimeType: String, relativePath: String): String?
    fun openOutput(uri: String): OutputStream?
    fun publish(uri: String): Boolean
    fun delete(uri: String): Boolean

    /** True only when this exact URI still identifies a pending row owned by the package. */
    fun isPendingOwnedBy(uri: String, packageName: String): Boolean = false

    /**
     * Finds a pending row by its deterministic, operation-specific staging display name.
     * Implementations must also verify OWNER_PACKAGE_NAME and IS_PENDING, and reject
     * ambiguous matches.
     */
    fun inspectPendingOutputByMarker(
        displayName: String,
        relativePath: String,
        packageName: String
    ): MarkerOutputInspection = MarkerOutputInspection.UNSAFE_OR_UNKNOWN

    fun findPendingOwnedByMarker(
        displayName: String,
        relativePath: String,
        packageName: String
    ): String? = null

    /**
     * Renames this exact owned pending row after its bytes have been authenticated.
     * Implementations must keep it pending and verify the exact final name and path.
     */
    fun renamePendingOutput(
        uri: String,
        displayName: String,
        relativePath: String
    ): Boolean = false
}

/** Android MediaStore implementation. */
class ContentResolverPendingMediaStoreGateway(
    private val contentResolver: ContentResolver,
    private val packageName: String
) : PendingMediaStoreGateway {
    private val collection: Uri
        get() = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    override fun exists(displayName: String, relativePath: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val projection = arrayOf(MediaStore.MediaColumns._ID)
        val selection = "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?"
        return contentResolver.query(
            collection, projection, selection, arrayOf(displayName, relativePath), null
        )?.use { it.moveToFirst() } ?: false
    }

    override fun createPending(
        displayName: String,
        mimeType: String,
        relativePath: String
    ): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        return contentResolver.insert(collection, values)?.toString()
    }

    override fun openOutput(uri: String): OutputStream? =
        contentResolver.openOutputStream(Uri.parse(uri), "w")

    override fun publish(uri: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.IS_PENDING, 0)
        }
        return contentResolver.update(Uri.parse(uri), values, null, null) == 1
    }

    override fun delete(uri: String): Boolean =
        contentResolver.delete(Uri.parse(uri), null, null) == 1

    override fun inspectPendingOutputByMarker(displayName: String, relativePath: String, packageName: String): MarkerOutputInspection {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || packageName != this.packageName) return MarkerOutputInspection.UNSAFE_OR_UNKNOWN
        val projection = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.IS_PENDING, MediaStore.MediaColumns.OWNER_PACKAGE_NAME)
        val selection = "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?"
        return try {
            val cursor = contentResolver.query(collection, projection, selection, arrayOf(displayName, relativePath), null)
                ?: return MarkerOutputInspection.UNSAFE_OR_UNKNOWN
            cursor.use {
                if (!it.moveToFirst()) return MarkerOutputInspection.MISSING
                val id = it.getColumnIndex(MediaStore.MediaColumns._ID)
                val pending = it.getColumnIndex(MediaStore.MediaColumns.IS_PENDING)
                val owner = it.getColumnIndex(MediaStore.MediaColumns.OWNER_PACKAGE_NAME)
                if (id < 0 || pending < 0 || owner < 0) {
                    MarkerOutputInspection.UNSAFE_OR_UNKNOWN
                } else {
                    val ownedPending = it.getInt(pending) == 1 && it.getString(owner) == this.packageName
                    if (it.moveToNext()) MarkerOutputInspection.UNSAFE_OR_UNKNOWN
                    else if (ownedPending) MarkerOutputInspection.OWNED_PENDING
                    else MarkerOutputInspection.UNSAFE_OR_UNKNOWN
                }
            }
        } catch (_: SecurityException) { MarkerOutputInspection.UNSAFE_OR_UNKNOWN }
          catch (_: RuntimeException) { MarkerOutputInspection.UNSAFE_OR_UNKNOWN }
    }
    override fun findPendingOwnedByMarker(
        displayName: String,
        relativePath: String,
        packageName: String
    ): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || packageName != this.packageName) return null
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.IS_PENDING,
            MediaStore.MediaColumns.OWNER_PACKAGE_NAME
        )
        val selection = "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?"
        return runCatching {
            contentResolver.query(
                collection,
                projection,
                selection,
                arrayOf(displayName, relativePath),
                null
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val pendingIndex = cursor.getColumnIndex(MediaStore.MediaColumns.IS_PENDING)
                val ownerIndex = cursor.getColumnIndex(MediaStore.MediaColumns.OWNER_PACKAGE_NAME)
                val idIndex = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                if (pendingIndex < 0 || ownerIndex < 0 || idIndex < 0 ||
                    cursor.getInt(pendingIndex) != 1 ||
                    cursor.getString(ownerIndex) != this.packageName
                ) return@use null
                val id = cursor.getLong(idIndex)
                if (cursor.moveToNext()) return@use null
                Uri.withAppendedPath(collection, id.toString()).toString()
            }
        }.getOrNull()
    }

    override fun inspectPendingOutput(uri: String, packageName: String): PendingOutputInspection {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || packageName != this.packageName) {
            return PendingOutputInspection.UNKNOWN
        }
        val projection = arrayOf(
            MediaStore.MediaColumns.IS_PENDING,
            MediaStore.MediaColumns.OWNER_PACKAGE_NAME
        )
        return try {
            val cursor = contentResolver.query(Uri.parse(uri), projection, null, null, null)
                ?: return PendingOutputInspection.UNKNOWN
            cursor.use {
                if (!it.moveToFirst()) return PendingOutputInspection.MISSING
                val pendingIndex = it.getColumnIndex(MediaStore.MediaColumns.IS_PENDING)
                val ownerIndex = it.getColumnIndex(MediaStore.MediaColumns.OWNER_PACKAGE_NAME)
                if (pendingIndex < 0 || ownerIndex < 0) {
                    PendingOutputInspection.UNKNOWN
                } else if (it.getInt(pendingIndex) == 1 &&
                    it.getString(ownerIndex) == this.packageName
                ) {
                    if (it.moveToNext()) PendingOutputInspection.UNKNOWN
                    else PendingOutputInspection.OWNED_PENDING
                } else {
                    PendingOutputInspection.PRESENT_BUT_NOT_OWNED_OR_VISIBLE
                }
            }
        } catch (_: SecurityException) {
            PendingOutputInspection.UNKNOWN
        } catch (_: RuntimeException) {
            PendingOutputInspection.UNKNOWN
        }
    }

    override fun isPendingOwnedBy(uri: String, packageName: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || packageName != this.packageName) return false
        val projection = arrayOf(
            MediaStore.MediaColumns.IS_PENDING,
            MediaStore.MediaColumns.OWNER_PACKAGE_NAME
        )
        return runCatching {
            contentResolver.query(Uri.parse(uri), projection, null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return@use false
                val pendingIndex = cursor.getColumnIndex(MediaStore.MediaColumns.IS_PENDING)
                val ownerIndex = cursor.getColumnIndex(MediaStore.MediaColumns.OWNER_PACKAGE_NAME)
                pendingIndex >= 0 && ownerIndex >= 0 &&
                    cursor.getInt(pendingIndex) == 1 &&
                    cursor.getString(ownerIndex) == this.packageName
            } ?: false
        }.getOrDefault(false)
    }

    override fun renamePendingOutput(
        uri: String,
        displayName: String,
        relativePath: String
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        if (exists(displayName, relativePath)) return false
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
        }
        if (contentResolver.update(Uri.parse(uri), values, null, null) != 1) return false

        val projection = arrayOf(
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.IS_PENDING,
            MediaStore.MediaColumns.OWNER_PACKAGE_NAME
        )
        return runCatching {
            contentResolver.query(Uri.parse(uri), projection, null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return@use false
                val nameIndex = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val pathIndex = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                val pendingIndex = cursor.getColumnIndex(MediaStore.MediaColumns.IS_PENDING)
                val ownerIndex = cursor.getColumnIndex(MediaStore.MediaColumns.OWNER_PACKAGE_NAME)
                nameIndex >= 0 && pathIndex >= 0 && pendingIndex >= 0 && ownerIndex >= 0 &&
                    cursor.getString(nameIndex) == displayName &&
                    cursor.getString(pathIndex) == relativePath &&
                    cursor.getInt(pendingIndex) == 1 &&
                    cursor.getString(ownerIndex) == this.packageName &&
                    !cursor.moveToNext()
            } ?: false
        }.getOrDefault(false)
    }
}
