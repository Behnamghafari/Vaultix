package ir.behnamghafari.vaultix.crypto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class Vlt1OutputNamePolicyTest {
    @Test
    fun appendsEncryptedExtensionOnlyOnce() {
        assertEquals("photo.jpg.vltx", Vlt1OutputNamePolicy.encryptedName("photo.jpg"))
        assertEquals("photo.VLTX", Vlt1OutputNamePolicy.encryptedName("photo.VLTX"))
        assertEquals(255, Vlt1OutputNamePolicy.encryptedName("x".repeat(255)).length)
    }

    @Test
    fun restoredNameUsesOriginalThenFindsCollisionFreeSuffix() {
        assertEquals("report.pdf", Vlt1OutputNamePolicy.restoredName("report.pdf") { false })
        val occupied = setOf("report.pdf", "report (1).pdf", "report (2).pdf")
        assertEquals("report (3).pdf", Vlt1OutputNamePolicy.restoredName("report.pdf") { it in occupied })
    }

    @Test
    fun handlesNamesWithoutExtensionsAndHiddenFiles() {
        assertEquals("archive (1)", Vlt1OutputNamePolicy.restoredName("archive") { it == "archive" })
        assertEquals(".secret (1)", Vlt1OutputNamePolicy.restoredName(".secret") { it == ".secret" })
    }

    @Test
    fun rejectsPathTraversalAndTruncatesLongRestoredNamesSafely() {
        assertThrows(IllegalArgumentException::class.java) {
            Vlt1OutputNamePolicy.encryptedName("../secret")
        }
        assertThrows(IllegalArgumentException::class.java) {
            Vlt1OutputNamePolicy.restoredName("folder\\\\file.txt") { false }
        }
        val longName = "a".repeat(250) + ".txt"
        val restored = Vlt1OutputNamePolicy.restoredName(longName) { it == longName }
        assertEquals(255, restored.length)
        assertEquals(".txt", restored.takeLast(4))
    }
}
