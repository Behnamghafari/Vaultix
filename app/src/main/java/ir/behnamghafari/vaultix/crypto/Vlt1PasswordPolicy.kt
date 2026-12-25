package ir.behnamghafari.vaultix.crypto

enum class Vlt1PasswordStrength { WEAK, FAIR, STRONG }

data class Vlt1PasswordAssessment(
    val isValid: Boolean,
    val strength: Vlt1PasswordStrength,
    val utf8Length: Int,
    val reason: String? = null
)

/**
 * UX-facing password assessment. Passwords are never trimmed or normalized:
 * the exact entered UTF-8 bytes are significant to encryption and decryption.
 */
object Vlt1PasswordPolicy {
    const val MIN_UTF8_BYTES = 8
    const val MAX_UTF8_BYTES = 1024

    fun assess(password: CharSequence): Vlt1PasswordAssessment {
        val bytes = password.toString().toByteArray(Charsets.UTF_8)
        val length = bytes.size
        bytes.fill(0)

        if (length == 0) {
            return Vlt1PasswordAssessment(false, Vlt1PasswordStrength.WEAK, 0, "Password is required")
        }
        if (length < MIN_UTF8_BYTES) {
            return Vlt1PasswordAssessment(
                false, Vlt1PasswordStrength.WEAK, length,
                "Password must contain at least $MIN_UTF8_BYTES UTF-8 bytes"
            )
        }
        if (length > MAX_UTF8_BYTES) {
            return Vlt1PasswordAssessment(
                false, Vlt1PasswordStrength.WEAK, length,
                "Password exceeds the $MAX_UTF8_BYTES-byte limit"
            )
        }

        var lower = false
        var upper = false
        var digit = false
        var symbolOrSpace = false
        password.forEach { ch ->
            when {
                ch.isLowerCase() -> lower = true
                ch.isUpperCase() -> upper = true
                ch.isDigit() -> digit = true
                else -> symbolOrSpace = true
            }
        }
        val categories = listOf(lower, upper, digit, symbolOrSpace).count { it }
        val strength = when {
            length >= 16 && categories >= 3 -> Vlt1PasswordStrength.STRONG
            length >= 12 && categories >= 2 -> Vlt1PasswordStrength.FAIR
            else -> Vlt1PasswordStrength.WEAK
        }
        return Vlt1PasswordAssessment(true, strength, length)
    }

    fun requireValid(passwordUtf8: ByteArray) {
        require(passwordUtf8.size in MIN_UTF8_BYTES..MAX_UTF8_BYTES) {
            "Password must contain between $MIN_UTF8_BYTES and $MAX_UTF8_BYTES UTF-8 bytes"
        }
    }
}
