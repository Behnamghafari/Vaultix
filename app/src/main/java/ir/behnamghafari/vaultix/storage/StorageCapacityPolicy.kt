package ir.behnamghafari.vaultix.storage

import java.io.File
import java.io.IOException
import java.nio.file.Files

class StorageCapacityException(message: String) : IOException(message)

object StorageCapacityPolicy {
    const val DEFAULT_RESERVE_BYTES = 64L * 1024L * 1024L

    fun requireAvailable(
        availableBytes: Long,
        requiredBytes: Long,
        reserveBytes: Long = DEFAULT_RESERVE_BYTES
    ) {
        require(requiredBytes >= 0L && reserveBytes >= 0L) {
            "Storage requirements cannot be negative"
        }
        val totalRequired = try {
            Math.addExact(requiredBytes, reserveBytes)
        } catch (_: ArithmeticException) {
            throw StorageCapacityException("The requested operation exceeds supported storage capacity")
        }
        if (availableBytes < totalRequired) {
            throw StorageCapacityException(
                "Not enough free internal storage. Required: $totalRequired bytes; available: $availableBytes bytes"
            )
        }
    }

    fun requireDirectoryCapacity(
        directory: File,
        requiredBytes: Long,
        availableSpaceBytes: (File) -> Long = { it.usableSpace },
        reserveBytes: Long = DEFAULT_RESERVE_BYTES
    ) {
        if (!directory.isDirectory || !directory.canWrite()) {
            throw StorageCapacityException("Vaultix private storage directory is unavailable")
        }
        requireAvailable(availableSpaceBytes(directory), requiredBytes, reserveBytes)
    }

    fun requireEncryptionCapacity(
        encryptedDirectory: File,
        verificationDirectory: File,
        encryptedBytes: Long,
        verificationBytes: Long,
        availableSpaceBytes: (File) -> Long = { it.usableSpace },
        reserveBytes: Long = DEFAULT_RESERVE_BYTES
    ) {
        require(encryptedBytes >= 0L && verificationBytes >= 0L)
        val combined = try {
            Math.addExact(encryptedBytes, verificationBytes)
        } catch (_: ArithmeticException) {
            throw StorageCapacityException("The requested operation exceeds supported storage capacity")
        }
        val sameStore = runCatching {
            val a = Files.getFileStore(encryptedDirectory.toPath())
            val b = Files.getFileStore(verificationDirectory.toPath())
            a.name() == b.name() && a.type() == b.type()
        }.getOrDefault(false)

        if (sameStore) {
            requireDirectoryCapacity(encryptedDirectory, combined, availableSpaceBytes, reserveBytes)
        } else {
            // Conservative when filesystem identity cannot be established.
            requireDirectoryCapacity(encryptedDirectory, combined, availableSpaceBytes, reserveBytes)
            requireDirectoryCapacity(verificationDirectory, combined, availableSpaceBytes, reserveBytes)
        }
    }
}
