package ir.behnamghafari.vaultix.storage

import ir.behnamghafari.vaultix.operations.RecoveryEvidence

/**
 * Collects fresh storage facts for one journal item.
 *
 * A missing output is never verified. A verifier is called only after the exact output
 * object has been found and can be reopened for reading.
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

    fun inspect(sourceUri: String, outputUri: String?): Inspection {
        val source = storageAccess.inspect(sourceUri)
        val output = outputUri?.let(storageAccess::inspect)
        val verified = output != null &&
            output.exists &&
            output.canRead &&
            runCatching { outputVerifier.verify(output.uri) }.getOrDefault(false)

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
