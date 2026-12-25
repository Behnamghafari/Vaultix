package ir.behnamghafari.vaultix.storage

import org.junit.Assert.assertEquals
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

    @Test
    fun checksBothDirectoriesEvenWhenTheyMayShareAFileSystem() {
        val root = Files.createTempDirectory("vaultix-capacity-both").toFile()
        val encrypted = File(root, "encrypted").apply { mkdir() }
        val verification = File(root, "verification").apply { mkdir() }
        val checked = mutableListOf<String>()
        try {
            StorageCapacityPolicy.requireEncryptionCapacity(
                encrypted, verification,
                encryptedBytes = 80L,
                verificationBytes = 50L,
                availableSpaceBytes = { directory ->
                    checked += directory.name
                    130L
                },
                reserveBytes = 0L
            )
            assertEquals(listOf("encrypted", "verification"), checked)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectsInsufficientSpaceOnVerificationFilesystem() {
        val root = Files.createTempDirectory("vaultix-capacity-verification").toFile()
        val encrypted = File(root, "encrypted").apply { mkdir() }
        val verification = File(root, "verification").apply { mkdir() }
        try {
            assertThrows(StorageCapacityException::class.java) {
                StorageCapacityPolicy.requireEncryptionCapacity(
                    encrypted, verification,
                    encryptedBytes = 80L,
                    verificationBytes = 50L,
                    availableSpaceBytes = { if (it == encrypted) 1_000L else 129L },
                    reserveBytes = 0L
                )
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectsCombinedRequirementOverflowBeforeCheckingDirectories() {
        val root = Files.createTempDirectory("vaultix-capacity-overflow").toFile()
        val encrypted = File(root, "encrypted").apply { mkdir() }
        val verification = File(root, "verification").apply { mkdir() }
        try {
            assertThrows(StorageCapacityException::class.java) {
                StorageCapacityPolicy.requireEncryptionCapacity(
                    encrypted, verification,
                    encryptedBytes = Long.MAX_VALUE,
                    verificationBytes = 1L,
                    availableSpaceBytes = { Long.MAX_VALUE },
                    reserveBytes = 0L
                )
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectsUnavailableVerificationDirectoryEvenWhenItNeedsNoAdditionalBytes() {
        val root = Files.createTempDirectory("vaultix-capacity-unavailable").toFile()
        val encrypted = File(root, "encrypted").apply { mkdir() }
        val verification = File(root, "verification")
        try {
            assertThrows(StorageCapacityException::class.java) {
                StorageCapacityPolicy.requireEncryptionCapacity(
                    encrypted, verification,
                    encryptedBytes = 0L,
                    verificationBytes = 0L,
                    availableSpaceBytes = { Long.MAX_VALUE },
                    reserveBytes = 0L
                )
            }
        } finally {
            root.deleteRecursively()
        }
    }
}
