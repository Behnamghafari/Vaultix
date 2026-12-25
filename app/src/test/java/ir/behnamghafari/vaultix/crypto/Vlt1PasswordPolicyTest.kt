package ir.behnamghafari.vaultix.crypto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class Vlt1PasswordPolicyTest {
    @Test
    fun rejectsMissingShortAndOversizedPasswords() {
        assertFalse(Vlt1PasswordPolicy.assess("").isValid)
        assertFalse(Vlt1PasswordPolicy.assess("short").isValid)
        assertFalse(Vlt1PasswordPolicy.assess("a".repeat(1025)).isValid)
        assertThrows(IllegalArgumentException::class.java) {
            Vlt1PasswordPolicy.requireValid(ByteArray(7))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Vlt1PasswordPolicy.requireValid(ByteArray(1025))
        }
    }

    @Test
    fun acceptsExactUtf8BoundariesAndPreservesWhitespace() {
        assertTrue(Vlt1PasswordPolicy.assess("12345678").isValid)
        assertEquals(8, Vlt1PasswordPolicy.assess(" 1234567").utf8Length)
        assertEquals(1024, Vlt1PasswordPolicy.assess("a".repeat(1024)).utf8Length)
        assertEquals(12, Vlt1PasswordPolicy.assess("رمز۱۲۳").utf8Length)
    }

    @Test
    fun classifiesPasswordStrengthWithoutChangingPassword() {
        assertEquals(Vlt1PasswordStrength.WEAK, Vlt1PasswordPolicy.assess("abcdefgh").strength)
        assertEquals(Vlt1PasswordStrength.FAIR, Vlt1PasswordPolicy.assess("Abcdefgh1234").strength)
        assertEquals(Vlt1PasswordStrength.STRONG, Vlt1PasswordPolicy.assess("Abcdefgh1234!xyz").strength)
    }
}
