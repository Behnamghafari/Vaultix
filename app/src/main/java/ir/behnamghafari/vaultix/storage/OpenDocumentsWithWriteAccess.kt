package ir.behnamghafari.vaultix.storage

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts

/**
 * Requests persistable read and write grants from SAF providers.
 * Providers may still grant read-only access; callers must inspect the
 * actual persisted permissions and never assume write/delete was granted.
 */
class OpenMultipleDocumentsWithWriteAccess :
    ActivityResultContract<Array<String>, List<Uri>>() {
    private val delegate = ActivityResultContracts.OpenMultipleDocuments()

    override fun createIntent(context: Context, input: Array<String>): Intent =
        delegate.createIntent(context, input).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
            )
        }

    override fun parseResult(resultCode: Int, intent: Intent?): List<Uri> =
        delegate.parseResult(resultCode, intent)
}

class OpenDocumentWithWriteAccess : ActivityResultContract<Array<String>, Uri?>() {
    private val delegate = ActivityResultContracts.OpenDocument()

    override fun createIntent(context: Context, input: Array<String>): Intent =
        delegate.createIntent(context, input).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
            )
        }

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? =
        delegate.parseResult(resultCode, intent)
}
