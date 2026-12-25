package ir.behnamghafari.vaultix.storage

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.UUID

/**
 * Removes only old temporary files created by Vaultix in its private working folders.
 *
 * The scan is deliberately shallow and allow-listed: it never traverses arbitrary
 * directories, follows symbolic links, or touches user-selected/shared-storage files.
 * A one-hour age threshold avoids racing an operation that is still active.
 */
class PrivateTempRecovery(
    private val appFilesDirectory: File,
    private val clock: () -> Long = System::currentTimeMillis
) {
    data class CleanupReport(
        val deletedFiles: Int = 0,
        val failedFiles: Int = 0,
        val failedDirectories: Int = 0
    ) {
        val hasFailures: Boolean
            get() = failedFiles > 0 || failedDirectories > 0
    }

    fun cleanupStaleFiles(
        nowMillis: Long = clock(),
        minimumAgeMillis: Long = DEFAULT_MINIMUM_AGE_MILLIS
    ): CleanupReport {
        require(minimumAgeMillis > 0L) { "Minimum temporary-file age must be positive" }
        val root = File(appFilesDirectory, ROOT_DIRECTORY)
        if (!Files.isDirectory(root.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            return CleanupReport()
        }

        val rootCanonical = runCatching { root.canonicalFile }.getOrNull()
            ?: return CleanupReport(failedDirectories = 1)
        val cutoff = if (nowMillis < Long.MIN_VALUE + minimumAgeMillis) {
            Long.MIN_VALUE
        } else {
            nowMillis - minimumAgeMillis
        }

        var deleted = 0
        var failedFiles = 0
        var failedDirectories = 0

        for ((directoryName, pattern) in ALLOWED_DIRECTORIES) {
            val directory = File(root, directoryName)
            if (!Files.exists(directory.toPath(), LinkOption.NOFOLLOW_LINKS)) continue
            if (!Files.isDirectory(directory.toPath(), LinkOption.NOFOLLOW_LINKS)) continue

            val canonicalDirectory = runCatching { directory.canonicalFile }.getOrNull()
            if (canonicalDirectory == null || canonicalDirectory.parentFile != rootCanonical) {
                failedDirectories++
                continue
            }

            val children = directory.listFiles()
            if (children == null) {
                failedDirectories++
                continue
            }

            for (file in children) {
                if (!pattern.matches(file.name)) continue
                val path = file.toPath()
                if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) continue
                val modifiedAt = file.lastModified()
                if (modifiedAt <= 0L || modifiedAt > cutoff) continue

                try {
                    if (Files.deleteIfExists(path)) deleted++ else failedFiles++
                } catch (_: Exception) {
                    failedFiles++
                }
            }
        }

        return CleanupReport(
            deletedFiles = deleted,
            failedFiles = failedFiles,
            failedDirectories = failedDirectories
        )
    }

    private data class AllowedDirectory(val name: String, val pattern: Regex)

    private companion object {
        const val ROOT_DIRECTORY = "vaultix"
        const val DEFAULT_MINIMUM_AGE_MILLIS = 60L * 60L * 1000L
        private val UUID_TEXT = "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"
        private val SOURCE_TEMP = Regex("vaultix-source-$UUID_TEXT\\.tmp")
        private val ENCRYPTED_TEMP = Regex("vaultix-$UUID_TEXT\\.vltx\\.tmp")
        private val PLAIN_TEMP = Regex("vaultix-$UUID_TEXT\\.tmp")

        val ALLOWED_DIRECTORIES = listOf(
            AllowedDirectory("vault", PLAIN_TEMP),
            AllowedDirectory("source-staging", SOURCE_TEMP),
            AllowedDirectory("encrypted-staging", ENCRYPTED_TEMP),
            AllowedDirectory("verification", PLAIN_TEMP),
            AllowedDirectory("restored-staging", PLAIN_TEMP)
        )
    }
}
