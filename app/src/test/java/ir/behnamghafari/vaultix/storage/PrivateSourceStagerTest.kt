package ir.behnamghafari.vaultix.storage

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files

class PrivateSourceStagerTest {
    @Test
    fun stagesSourcePrivatelyAndPreservesMetadata() {
        val directory = Files.createTempDirectory("vaultix-stage-test").toFile()
        val bytes = "private source bytes".toByteArray()
        try {
            val staged = PrivateSourceStager().stage(
                openInput = { ByteArrayInputStream(bytes) },
                stagingDirectory = directory,
                displayName = "report.pdf",
                mimeType = "application/pdf",
                expectedSizeBytes = bytes.size.toLong()
            )
            try {
                assertArrayEquals(bytes, staged.file.readBytes())
                assertEquals("report.pdf", staged.displayName)
                assertEquals("application/pdf", staged.mimeType)
                assertEquals(bytes.size.toLong(), staged.sizeBytes)
                assertTrue(staged.file.isFile)
            } finally {
                staged.close()
            }
            assertTrue(directory.listFiles().orEmpty().isEmpty())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun knownSizePreflightRejectsBeforeOpeningTheProvider() {
        val directory = Files.createTempDirectory("vaultix-stage-preflight").toFile()
        var opened = false
        try {
            val stager = PrivateSourceStager(
                availableSpaceBytes = { 100L },
                minimumFreeSpaceBytes = 20L
            )
            assertThrows(StorageCapacityException::class.java) {
                stager.stage(
                    openInput = { opened = true; ByteArrayInputStream(byteArrayOf(1, 2, 3)) },
                    stagingDirectory = directory,
                    displayName = "large.bin",
                    mimeType = null,
                    expectedSizeBytes = 81L
                )
            }
            assertFalse(opened)
            assertTrue(directory.listFiles().orEmpty().isEmpty())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun unknownSizeStreamStopsBeforeFreeSpaceReserveIsConsumedAndCleansPartialFile() {
        val directory = Files.createTempDirectory("vaultix-stage-dynamic-space").toFile()
        var checks = 0
        try {
            val stager = PrivateSourceStager(
                availableSpaceBytes = {
                    checks++
                    if (checks == 1) 100_000L else 10L
                },
                minimumFreeSpaceBytes = 10L
            )
            assertThrows(StorageCapacityException::class.java) {
                stager.stage(
                    openInput = { ByteArrayInputStream(ByteArray(70_000) { 7 }) },
                    stagingDirectory = directory,
                    displayName = "unknown-size.bin",
                    mimeType = null
                )
            }
            assertTrue(checks >= 2)
            assertTrue(directory.listFiles().orEmpty().isEmpty())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun rejectsUnexpectedSizeAndRemovesPartialStagingFile() {
        val directory = Files.createTempDirectory("vaultix-stage-size-test").toFile()
        try {
            assertThrows(IllegalArgumentException::class.java) {
                PrivateSourceStager().stage(
                    openInput = { ByteArrayInputStream(byteArrayOf(1, 2, 3)) },
                    stagingDirectory = directory,
                    displayName = "data.bin",
                    mimeType = null,
                    expectedSizeBytes = 4L
                )
            }
            assertTrue(directory.listFiles().orEmpty().isEmpty())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun rejectsUnsafeNamesBeforeOpeningProviderStream() {
        val directory = Files.createTempDirectory("vaultix-stage-name-test").toFile()
        var opened = false
        try {
            assertThrows(IllegalArgumentException::class.java) {
                PrivateSourceStager().stage(
                    openInput = { opened = true; ByteArrayInputStream(byteArrayOf(1)) },
                    stagingDirectory = directory,
                    displayName = "../secret.txt",
                    mimeType = null
                )
            }
            assertFalse(opened)
            assertTrue(directory.listFiles().orEmpty().isEmpty())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun rejectsUnavailableProviderStream() {
        val directory = Files.createTempDirectory("vaultix-stage-null-test").toFile()
        try {
            assertThrows(IllegalStateException::class.java) {
                PrivateSourceStager().stage(
                    openInput = { null },
                    stagingDirectory = directory,
                    displayName = "file.bin",
                    mimeType = null
                )
            }
            assertTrue(directory.listFiles().orEmpty().isEmpty())
        } finally {
            directory.deleteRecursively()
        }
    }
}
