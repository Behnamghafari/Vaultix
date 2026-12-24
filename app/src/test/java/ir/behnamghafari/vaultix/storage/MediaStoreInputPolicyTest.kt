package ir.behnamghafari.vaultix.storage

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaStoreInputPolicyTest {
    @Test
    fun acceptsOrdinaryMediaStoreNamesMimeTypesAndRelativePaths() {
        assertTrue(MediaStoreInputPolicy.isSafeDisplayName("archive.vltx"))
        assertTrue(MediaStoreInputPolicy.isSafeMimeType("application/octet-stream"))
        assertTrue(MediaStoreInputPolicy.isSafeRelativePath("Documents/Vaultix/"))
    }

    @Test
    fun rejectsUnsafeDisplayNames() {
        listOf("", " ", "../archive.vltx", "folder/archive.vltx", "archive\\name.vltx",
            " archive.vltx", "archive.vltx\n").forEach {
            assertFalse("Expected rejection for [$it]", MediaStoreInputPolicy.isSafeDisplayName(it))
        }
    }

    @Test
    fun rejectsUnsafeMimeTypes() {
        listOf("", " ", " application/octet-stream", "application /octet-stream",
            "application/octet-stream\n").forEach {
            assertFalse("Expected rejection for [$it]", MediaStoreInputPolicy.isSafeMimeType(it))
        }
    }

    @Test
    fun rejectsTraversalAndAmbiguousRelativePaths() {
        listOf("", "/", "../Documents/", "Documents/../Vaultix/", "Documents//Vaultix/",
            "Documents/./Vaultix/", " Documents/Vaultix/", "Documents\\Vaultix/").forEach {
            assertFalse("Expected rejection for [$it]", MediaStoreInputPolicy.isSafeRelativePath(it))
        }
    }

    @Test
    fun validatesContentUrisWithoutAcceptingDecoratedOrForeignUris() {
        assertTrue(MediaStoreInputPolicy.isValidContentUri("content://media/external/file/42"))
        assertFalse(MediaStoreInputPolicy.isValidContentUri("file:///data/output.vltx"))
        assertFalse(MediaStoreInputPolicy.isValidContentUri("content:///missing-authority/42"))
        assertFalse(MediaStoreInputPolicy.isValidContentUri("content://media/external/file/42?query=1"))
        assertFalse(MediaStoreInputPolicy.isValidContentUri("content://media/external/file/42#fragment"))
        assertFalse(MediaStoreInputPolicy.isValidContentUri("content://user@media/external/file/42"))
        assertFalse(MediaStoreInputPolicy.isValidContentUri("content://media"))
    }
}
