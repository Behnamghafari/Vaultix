package ir.behnamghafari.vaultix.crypto

/**
 * Produces predictable file names without overwriting an existing user file.
 * This policy only chooses names; the storage publisher must still enforce
 * atomic create-new semantics at the destination.
 */
object Vlt1OutputNamePolicy {
    const val ENCRYPTED_EXTENSION = ".vltx"
    const val MAX_NAME_LENGTH = 255

    fun encryptedName(originalDisplayName: String): String {
        validateName(originalDisplayName)
        if (originalDisplayName.endsWith(ENCRYPTED_EXTENSION, ignoreCase = true)) {
            return originalDisplayName
        }
        val allowedBaseLength = MAX_NAME_LENGTH - ENCRYPTED_EXTENSION.length
        return originalDisplayName.take(allowedBaseLength) + ENCRYPTED_EXTENSION
    }

    fun restoredName(originalDisplayName: String, alreadyExists: (String) -> Boolean): String {
        validateName(originalDisplayName)
        if (!alreadyExists(originalDisplayName)) return originalDisplayName

        val dot = originalDisplayName.lastIndexOf('.')
        val hasExtension = dot > 0
        val base = if (hasExtension) originalDisplayName.substring(0, dot) else originalDisplayName
        val extension = if (hasExtension) originalDisplayName.substring(dot) else ""
        for (index in 1..9999) {
            val suffix = " ($index)"
            val baseLimit = MAX_NAME_LENGTH - suffix.length - extension.length
            require(baseLimit > 0) { "Original file extension is too long" }
            val candidate = base.take(baseLimit) + suffix + extension
            if (!alreadyExists(candidate)) return candidate
        }
        throw IllegalStateException("Unable to find an available restored file name")
    }

    private fun validateName(name: String) {
        require(name.isNotBlank() && name.length <= MAX_NAME_LENGTH) { "Invalid file name" }
        require(name != "." && name != ".." && name.none {
            it == '/' || it == '\\\\' || it.isISOControl()
        }) { "Unsafe file name" }
    }
}
