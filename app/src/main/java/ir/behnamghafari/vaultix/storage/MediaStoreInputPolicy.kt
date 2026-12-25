package ir.behnamghafari.vaultix.storage

import java.net.URI

/**
 * Shared fail-closed validation for MediaStore names, paths, MIME types and content URIs.
 * Keep these checks independent of Android framework classes so they remain JVM-testable.
 */
internal object MediaStoreInputPolicy {
    fun isSafeDisplayName(value: String): Boolean =
        value.isNotBlank() &&
            value.length <= 255 &&
            value == value.trim() &&
            value.none { it == '/' || it.code == 92 || it.code == 0 || it.isISOControl() }

    fun isSafeMimeType(value: String): Boolean =
        value.isNotBlank() &&
            value.length <= 255 &&
            value == value.trim() &&
            value.none { it.isWhitespace() || it.isISOControl() }

    fun isSafeRelativePath(value: String): Boolean {
        if (value.isBlank() || value != value.trim() ||
            value.startsWith('/') || value.startsWith(92.toChar()) ||
            value.any { it.code == 0 || it.code == 92 || it.isISOControl() }
        ) return false

        val normalized = value.removeSuffix("/")
        if (normalized.isEmpty()) return false
        val segments = normalized.split('/')
        return segments.all { segment ->
            segment.isNotEmpty() && segment != "." && segment != ".."
        }
    }

    fun isValidContentUri(value: String): Boolean {
        if (value.isBlank() || value.length > 4096) return false
        val parsed = runCatching { URI(value) }.getOrNull() ?: return false
        return parsed.scheme.equals("content", ignoreCase = true) &&
            !parsed.rawAuthority.isNullOrBlank() &&
            parsed.rawUserInfo == null &&
            parsed.port == -1 &&
            parsed.rawQuery == null &&
            parsed.rawFragment == null &&
            !parsed.rawPath.isNullOrBlank()
    }
}
