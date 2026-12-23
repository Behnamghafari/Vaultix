package ir.behnamghafari.vaultix.crypto

import org.junit.Assert.assertThrows
import org.junit.Test

class Argon2idKeyDeriverInputTest {
    @Test
    fun rejectsEmptyPasswordBeforeCallingNativeCode() {
        val deriver = Argon2idKeyDeriver()
        assertThrows(IllegalArgumentException::class.java) {
            deriver.derive(
                passwordUtf8 = byteArrayOf(),
                salt = ByteArray(Vlt1Header.SALT_SIZE)
            )
        }
    }

    @Test
    fun rejectsInvalidSaltBeforeCallingNativeCode() {
        val deriver = Argon2idKeyDeriver()
        assertThrows(IllegalArgumentException::class.java) {
            deriver.derive(
                passwordUtf8 = byteArrayOf(1, 2, 3),
                salt = ByteArray(8)
            )
        }
    }
}
