package ir.behnamghafari.vaultix.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.UUID

class PrivateTempRecoveryTest {
    @Test
    fun deletesOnlyOldVaultixTemporaryFilesInAllowListedDirectories() {
        val appFiles = Files.createTempDirectory("vaultix-temp-recovery").toFile()
        val root = File(appFiles, "vaultix")
        val sourceDir = File(root, "source-staging").apply { mkdirs() }
        val encryptedDir = File(root, "encrypted-staging").apply { mkdirs() }
        val verificationDir = File(root, "verification").apply { mkdirs() }
        val restoredDir = File(root, "restored-staging").apply { mkdirs() }
        val now = 10_000_000L
        val staleTime = now - 2L * 60L * 60L * 1000L
        try {
            val staleFiles = listOf(
                File(sourceDir, "vaultix-source-${UUID.randomUUID()}.tmp"),
                File(encryptedDir, "vaultix-${UUID.randomUUID()}.vltx.tmp"),
                File(verificationDir, "vaultix-${UUID.randomUUID()}.tmp"),
                File(restoredDir, "vaultix-${UUID.randomUUID()}.tmp")
            )
            staleFiles.forEach { file ->
                file.writeText("temporary")
                assertTrue(file.setLastModified(staleTime))
            }

            val recent = File(sourceDir, "vaultix-source-${UUID.randomUUID()}.tmp").apply {
                writeText("recent")
                setLastModified(now - 10L * 60L * 1000L)
            }
            val unknown = File(sourceDir, "user-document.tmp").apply {
                writeText("do not touch")
                setLastModified(staleTime)
            }
            val wrongDirectory = File(root, "other").apply { mkdirs() }
            val unrelated = File(wrongDirectory, "vaultix-${UUID.randomUUID()}.tmp").apply {
                writeText("do not touch")
                setLastModified(staleTime)
            }

            val report = PrivateTempRecovery(appFiles) { now }.cleanupStaleFiles()

            assertEquals(4, report.deletedFiles)
            assertEquals(0, report.failedFiles)
            assertEquals(0, report.failedDirectories)
            staleFiles.forEach { assertFalse(it.exists()) }
            assertTrue(recent.exists())
            assertTrue(unknown.exists())
            assertTrue(unrelated.exists())
        } finally {
            appFiles.deleteRecursively()
        }
    }

    @Test
    fun preservesFilesYoungerThanTheMinimumAgeAndFutureDatedFiles() {
        val appFiles = Files.createTempDirectory("vaultix-temp-age").toFile()
        val directory = File(File(appFiles, "vaultix"), "verification").apply { mkdirs() }
        val now = 5_000_000L
        val recent = File(directory, "vaultix-${UUID.randomUUID()}.tmp").apply {
            writeText("recent")
            setLastModified(now - 59L * 60L * 1000L)
        }
        val future = File(directory, "vaultix-${UUID.randomUUID()}.tmp").apply {
            writeText("future")
            setLastModified(now + 60_000L)
        }
        try {
            val report = PrivateTempRecovery(appFiles) { now }.cleanupStaleFiles()
            assertEquals(0, report.deletedFiles)
            assertTrue(recent.exists())
            assertTrue(future.exists())
        } finally {
            appFiles.deleteRecursively()
        }
    }

    @Test
    fun doesNotFollowSymbolicLinks() {
        val appFiles = Files.createTempDirectory("vaultix-temp-symlink").toFile()
        val root = File(appFiles, "vaultix")
        val directory = File(root, "verification").apply { mkdirs() }
        val outside = File(appFiles, "outside.tmp").apply { writeText("keep") }
        val link = File(directory, "vaultix-${UUID.randomUUID()}.tmp")
        try {
            Files.createSymbolicLink(link.toPath(), outside.toPath())
            val report = PrivateTempRecovery(appFiles) { System.currentTimeMillis() + 10_000_000L }
                .cleanupStaleFiles(minimumAgeMillis = 1L)
            assertEquals(0, report.deletedFiles)
            assertTrue(Files.isSymbolicLink(link.toPath()))
            assertTrue(outside.exists())
        } finally {
            appFiles.deleteRecursively()
        }
    }

    @Test
    fun rejectsNonPositiveMinimumAge() {
        val appFiles = Files.createTempDirectory("vaultix-temp-invalid-age").toFile()
        try {
            org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                PrivateTempRecovery(appFiles).cleanupStaleFiles(minimumAgeMillis = 0L)
            }
        } finally {
            appFiles.deleteRecursively()
        }
    }
}
