package ir.behnamghafari.vaultix.operations

import java.util.UUID

/** Resolves caller-supplied stable UUIDs or creates fresh operation identities. */
internal object OperationIdentityPolicy {
    fun resolve(candidate: String?): String {
        if (candidate == null) return UUID.randomUUID().toString()
        require(candidate.isNotBlank()) { "Operation identity must not be blank" }
        val canonical = runCatching { UUID.fromString(candidate).toString() }.getOrNull()
        require(canonical == candidate) { "Operation identity must be a canonical UUID" }
        return candidate
    }
}
