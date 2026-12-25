package ir.behnamghafari.vaultix.storage

import android.content.ClipData
import android.content.ContentResolver
import android.content.Intent
import android.net.Uri

/**
 * Builds a read-only Android Sharesheet payload for a published content URI.
 * The receiving app gets a temporary URI read grant; Vaultix never exposes a file path.
 */
object OutputShareIntentFactory {

    fun create(
        contentResolver: ContentResolver,
        outputUri: Uri,
        displayName: String,
        mimeType: String
    ): Intent {
        require(
            outputUri.scheme == ContentResolver.SCHEME_CONTENT &&
                outputUri.isHierarchical &&
                !outputUri.authority.isNullOrBlank()
        ) {
            "Only published content URIs can be shared"
        }
        require(
            displayName.isNotBlank() &&
                displayName.none { it.isISOControl() }
        ) { "A safe display name is required" }
        require(isConcreteMimeType(mimeType)) { "A valid concrete MIME type is required" }

        return Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, outputUri)
            clipData = ClipData.newUri(contentResolver, displayName, outputUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun isConcreteMimeType(value: String): Boolean {
        if (value != value.trim()) return false
        val parts = value.split('/')
        if (parts.size != 2) return false
        if (parts.any { part -> part.isEmpty() || part == "*" }) return false

        return parts.all { part ->
            part.all { character ->
                character in 'a'..'z' ||
                    character in 'A'..'Z' ||
                    character in '0'..'9' ||
                    character in "!#$%&'*+-.^_`|~"
            }
        }
    }
}
