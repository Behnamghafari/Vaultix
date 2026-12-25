package ir.behnamghafari.vaultix.storage

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class OutputShareIntentFactoryTest {

    private val resolver: ContentResolver
        get() = RuntimeEnvironment.getApplication().contentResolver

    @Test
    fun createsReadOnlyShareIntentForPublishedContentUri() {
        val uri = Uri.parse("content://media/external/file/42")

        val intent = OutputShareIntentFactory.create(
            contentResolver = resolver,
            outputUri = uri,
            displayName = "report.pdf",
            mimeType = "application/pdf"
        )

        assertEquals(Intent.ACTION_SEND, intent.action)
        assertEquals("application/pdf", intent.type)
        assertEquals(uri, intent.getParcelableExtra(Intent.EXTRA_STREAM))
        assertEquals(uri, intent.clipData?.getItemAt(0)?.uri)
        assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertTrue(intent.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION == 0)
    }

    @Test
    fun rejectsFileAndMalformedContentUris() {
        val invalidUris = listOf(
            Uri.parse("file:///data/user/0/app/report.pdf"),
            Uri.parse("content:opaque-id"),
            Uri.parse("content:///missing-authority/report.pdf")
        )

        invalidUris.forEach { uri ->
            val failure = runCatching {
                OutputShareIntentFactory.create(resolver, uri, "report.pdf", "application/pdf")
            }.exceptionOrNull()
            assertNotNull("Expected URI to be rejected: $uri", failure)
        }
    }

    @Test
    fun rejectsMalformedOrWildcardMimeTypes() {
        val invalidMimeTypes = listOf(
            "application/ pdf",
            "application/pdf/extra",
            "application",
            "*/pdf",
            "application/*",
            "application/pd f",
            "application/pdf; charset=utf-8",
            "application/\u0001pdf"
        )

        invalidMimeTypes.forEach { mimeType ->
            val failure = runCatching {
                OutputShareIntentFactory.create(
                    resolver,
                    Uri.parse("content://media/external/file/42"),
                    "report.pdf",
                    mimeType
                )
            }.exceptionOrNull()
            assertNotNull("Expected MIME type to be rejected: $mimeType", failure)
        }
    }

    @Test
    fun rejectsBlankOrControlCharacterDisplayNames() {
        val invalidNames = listOf("", "   ", "report\n.pdf", "report\u0000.pdf")

        invalidNames.forEach { displayName ->
            val failure = runCatching {
                OutputShareIntentFactory.create(
                    resolver,
                    Uri.parse("content://media/external/file/42"),
                    displayName,
                    "application/pdf"
                )
            }.exceptionOrNull()
            assertNotNull("Expected display name to be rejected", failure)
        }
    }

    @Test
    fun acceptsCommonConcreteMimeTypes() {
        val mimeTypes = listOf(
            "application/octet-stream",
            "image/jpeg",
            "audio/mpeg",
            "video/mp4",
            "application/vnd.example.document"
        )

        mimeTypes.forEach { mimeType ->
            val intent = OutputShareIntentFactory.create(
                resolver,
                Uri.parse("content://media/external/file/42"),
                "safe-output",
                mimeType
            )
            assertEquals(mimeType, intent.type)
        }
    }
}
