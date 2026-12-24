package ir.behnamghafari.vaultix.crypto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.nio.charset.StandardCharsets

class Vlt1MetadataCodecTest {
    @Test
    fun canonicalMetadataRoundTripsWithStrictTypes() {
        val metadata = Vlt1Metadata("report.txt", "text/plain", 42L, 1234L)
        val encoded = Vlt1MetadataCodec.encode(metadata)

        assertEquals(metadata, Vlt1MetadataCodec.decode(encoded))
    }

    @Test
    fun rejectsDuplicateJsonKeys() {
        val json = """{"metadataVersion":1,"originalDisplayName":"x.txt","mimeType":null,"originalSizeBytes":1,"originalSizeBytes":2,"originalModifiedTimeMillis":null}"""
        assertThrows(IllegalArgumentException::class.java) {
            Vlt1MetadataCodec.decode(json.toByteArray(StandardCharsets.UTF_8))
        }
    }

    @Test
    fun rejectsStringAndDecimalValuesForIntegerFields() {
        val stringNumber = """{"metadataVersion":1,"originalDisplayName":"x.txt","mimeType":null,"originalSizeBytes":"42","originalModifiedTimeMillis":null}"""
        val decimalNumber = """{"metadataVersion":1,"originalDisplayName":"x.txt","mimeType":null,"originalSizeBytes":42.0,"originalModifiedTimeMillis":null}"""

        assertThrows(IllegalArgumentException::class.java) {
            Vlt1MetadataCodec.decode(stringNumber.toByteArray(StandardCharsets.UTF_8))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Vlt1MetadataCodec.decode(decimalNumber.toByteArray(StandardCharsets.UTF_8))
        }
    }

    @Test
    fun rejectsWrongMetadataFieldTypes() {
        val wrongMimeType = """{"metadataVersion":1,"originalDisplayName":"x.txt","mimeType":7,"originalSizeBytes":42,"originalModifiedTimeMillis":null}"""
        val wrongName = """{"metadataVersion":1,"originalDisplayName":7,"mimeType":null,"originalSizeBytes":42,"originalModifiedTimeMillis":null}"""

        assertThrows(IllegalArgumentException::class.java) {
            Vlt1MetadataCodec.decode(wrongMimeType.toByteArray(StandardCharsets.UTF_8))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Vlt1MetadataCodec.decode(wrongName.toByteArray(StandardCharsets.UTF_8))
        }
    }

    @Test
    fun rejectsNonCanonicalWhitespaceAndKeyOrder() {
        val json = """{ "metadataVersion":1,"originalDisplayName":"x.txt","mimeType":null,"originalSizeBytes":42,"originalModifiedTimeMillis":null }"""
        assertThrows(IllegalArgumentException::class.java) {
            Vlt1MetadataCodec.decode(json.toByteArray(StandardCharsets.UTF_8))
        }
    }

    @Test
    fun rejectsControlCharactersInDisplayNameAndMimeType() {
        assertThrows(IllegalArgumentException::class.java) {
            Vlt1MetadataCodec.encode(Vlt1Metadata("bad\nname.txt", null, 1, null))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Vlt1MetadataCodec.encode(Vlt1Metadata("good.txt", "text/plain\nInjected: yes", 1, null))
        }
    }
}
