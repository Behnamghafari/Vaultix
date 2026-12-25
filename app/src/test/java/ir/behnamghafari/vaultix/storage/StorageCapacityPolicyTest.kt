package ir.behnamghafari.vaultix.storage

import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.nio.file.Files

class StorageCapacityPolicyTest {
    @Test
    fun acceptsExactRequiredBytesPlusReserve() {
        StorageCapacityPolicy.requireAvailable(150L, 100L, 50L)
    }

    @Test
    fun rejectsCapacityThatWouldConsumeTheReserve() {
        assertThrows(StorageCapacityException::class.java) {
            StorageCapacityPolicy.requireAvailable(149L, 100L, 50L)
        }
    }

    @Test
    fun rejectsArithmeticOverflowAsAStorageFailure() {
        assertThrows(StorageCapacityException::class.java) {
            StorageCapacityPolicy.requireAvailable(Long.MAX_VALUE, Long.MAX_VALUE, 1L)
        }
    }

    @Test
    fun requiresCombinedPeakSpaceForEncryptionOnOneFilesystem() {
        val root = Files.createTempDirectory("vaultix-capacity").toFile()
        val encrypted = File(root, "encrypted").apply { mkdir() }
        val verification = File(root, "verification").apply { mkdir() }
        try {
            assertThrows(StorageCapacityException::class.java) {
                StorageCapacityPolicy.requireEncryptionCapacity(
                    encrypted, verification,
                    encryptedBytes = 80L,
                    verificationBytes = 50L,
                    availableSpaceBytes = { 120L },
                    reserveBytes = 0L
                )
            }
        } finally {
            root.deleteRecursively()
        }
    }
}
