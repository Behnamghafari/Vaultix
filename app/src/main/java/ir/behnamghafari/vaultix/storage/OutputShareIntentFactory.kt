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
        require(outputUri.scheme == ContentResolver.SCHEME_CONTENT) {
            "Only published content URIs can be shared"
        }
        require(displayName.isNotBlank()) { "A display name is required" }
        require(
            mimeType.isNotBlank() &&
                mimeType == mimeType.trim() &&
                '/' in mimeType &&
                mimeType.none { it.isWhitespace() || it.isISOControl() }
        ) { "A valid MIME type is required" }

        return Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, outputUri)
            clipData = ClipData.newUri(contentResolver, displayName, outputUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
