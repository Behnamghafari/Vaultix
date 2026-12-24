package ir.behnamghafari.vaultix.storage

import ir.behnamghafari.vaultix.operations.RecoveryEvidence

/**
 * Collects fresh storage facts for one journal item.
 *
 * A missing output is never verified. A verifier is called only after the exact output
 * object has been found and can be reopened for reading. Verification credentials are
 * copied for this call and wiped immediately afterwards; they are never retained.
 */
class StorageInspector(
    private val storageAccess: StorageAccess,
    private val outputVerifier: StorageOutputVerifier
) {
    data class Inspection(
        val source: StorageObjectSnapshot,
        val output: StorageObjectSnapshot?,
        val evidence: RecoveryEvidence
    )

    fun inspect(
        sourceUri: String,
        outputUri: String?,
        verificationPasswordUtf8: ByteArray?
    ): Inspection {
        val source = storageAccess.inspect(sourceUri)
        val output = outputUri?.let(storageAccess::inspect)
        val verified = if (
            output != null &&
            output.exists &&
            output.canRead &&
            verificationPasswordUtf8 != null
        ) {
            val scopedPassword = verificationPasswordUtf8.copyOf()
            try {
                runCatching { outputVerifier.verify(output.uri, scopedPassword) }.getOrDefault(false)
            } finally {
                scopedPassword.fill(0)
            }
        } else {
            false
        }

        return Inspection(
            source = source,
            output = output,
            evidence = RecoveryEvidence(
                sourceExists = source.exists,
                outputExists = output?.exists == true,
                outputCryptographicallyVerified = verified
            )
        )
    }
}
