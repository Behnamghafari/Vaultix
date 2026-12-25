package ir.behnamghafari.vaultix.storage

import android.app.Application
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
        get() = RuntimeEnvironment.getApplication<Application>().contentResolver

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
    fun rejectsNonContentUrisAndInvalidMimeTypes() {
        val uri = Uri.parse("file:///data/user/0/app/report.pdf")

        val invalidUri = runCatching {
            OutputShareIntentFactory.create(resolver, uri, "report.pdf", "application/pdf")
        }.exceptionOrNull()
        val invalidMime = runCatching {
            OutputShareIntentFactory.create(
                resolver,
                Uri.parse("content://media/external/file/42"),
                "report.pdf",
                "application/ pdf"
            )
        }.exceptionOrNull()

        assertNotNull(invalidUri)
        assertNotNull(invalidMime)
    }
}
