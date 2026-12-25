package ir.behnamghafari.vaultix.operations

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import ir.behnamghafari.vaultix.crypto.Vlt1Container
import ir.behnamghafari.vaultix.crypto.Vlt1OutputNamePolicy
import ir.behnamghafari.vaultix.crypto.Vlt1PasswordPolicy
import ir.behnamghafari.vaultix.data.VaultOperationDao
import ir.behnamghafari.vaultix.data.VaultOperationEntity
import ir.behnamghafari.vaultix.data.VaultOperationItemEntity
import ir.behnamghafari.vaultix.data.pendingMediaStoreUriRecorder
import ir.behnamghafari.vaultix.storage.ContentResolverPendingMediaStoreGateway
import ir.behnamghafari.vaultix.storage.ContentResolverPrivateSourceStager
import ir.behnamghafari.vaultix.storage.ContentResolverSafSourceDeleter
import ir.behnamghafari.vaultix.storage.ContentResolverStorageAccess
import ir.behnamghafari.vaultix.storage.PrivateVaultOutputPublisher
import ir.behnamghafari.vaultix.storage.JournaledMediaStorePlaintextPublisher
import ir.behnamghafari.vaultix.storage.PendingMediaStoreGateway
import ir.behnamghafari.vaultix.storage.PendingMediaStoreRecovery
import ir.behnamghafari.vaultix.storage.MediaStoreInputPolicy
import ir.behnamghafari.vaultix.storage.StorageCapacityException
import ir.behnamghafari.vaultix.storage.Vlt1ContentResolverOutputVerifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class EncryptedOperationResult(
    val operationId: String,
    val itemId: String,
    val outputUri: String,
    val outputDisplayName: String,
    val sourceDeletionOutcome: VerifiedSafDeletionOutcome? = null
)

/**
 * Coordinates one non-destructive SAF-to-MediaStore encryption operation.
 *
 * The source is copied into private storage, encrypted and read-back authenticated,
 * then published through a journaled pending MediaStore row. Source deletion remains
 * disabled by default until real-device provider validation is complete. When explicitly
 * enabled, deletion is gated by the verified-output journal and exact SAF preflight.
 */
class VaultOperationCoordinator(
    context: Context,
    private val dao: VaultOperationDao,
    private val contentResolver: ContentResolver = context.contentResolver,
    private val container: Vlt1Container = Vlt1Container(),
    private val gateway: PendingMediaStoreGateway = ContentResolverPendingMediaStoreGateway(
        contentResolver,
        context.packageName
    ),
    private val sourceDeletionEnabled: Boolean = false,
    private val sourceDeleter: SafSourceDocumentDeleter = SafSourceDocumentDeleter { uri ->
        ContentResolverSafSourceDeleter(
            contentResolver,
            ContentResolverStorageAccess(contentResolver)
        ).deleteExactDocument(uri)
    }
) {
    private val appContext = context.applicationContext
    private val sourceStager = ContentResolverPrivateSourceStager(contentResolver)
    private val publisher = PrivateVaultOutputPublisher(
        vaultDirectory = privateDirectory("vault"),
        uriForFile = { file ->
            FileProvider.getUriForFile(
                appContext,
                "${appContext.packageName}.files",
                file
            ).toString()
        }
    )
    private val plaintextPublisher = JournaledMediaStorePlaintextPublisher(gateway) { uri ->
        contentResolver.openInputStream(Uri.parse(uri))
    }
    private val sourceDeletionWorkflow = VerifiedSafSourceDeletionWorkflow(dao, sourceDeleter)
    private val outputVerifier = Vlt1ContentResolverOutputVerifier(
        contentResolver,
        container,
        File(appContext.filesDir, "vaultix/verification")
    )

    suspend fun encryptSelectedDocument(
        sourceUri: Uri,
        passwordUtf8: ByteArray,
        operationIdOverride: String? = null,
        operationItemIdOverride: String? = null
    ): EncryptedOperationResult = withContext(Dispatchers.IO) {
        require(MediaStoreInputPolicy.isValidContentUri(sourceUri.toString())) {
            "A valid content URI from the Android document picker is required"
        }
        val password = passwordUtf8.copyOf()
        try {
            Vlt1PasswordPolicy.requireValid(password)
        } catch (failure: Throwable) {
            password.fill(0)
            throw failure
        }

        val now = System.currentTimeMillis()
        val operationId = OperationIdentityPolicy.resolve(operationIdOverride)
        val itemId = OperationIdentityPolicy.resolve(operationItemIdOverride)
        val operation = VaultOperationEntity(
            id = operationId,
            type = OperationType.LOCK,
            status = OperationStatus.PENDING,
            createdAtEpochMs = now,
            updatedAtEpochMs = now
        )
        val item = VaultOperationItemEntity(
            id = itemId,
            operationId = operationId,
            sourceUri = sourceUri.toString(),
            originalDisplayName = "document",
            mimeType = null,
            expectedSizeBytes = null,
            status = OperationItemStatus.PENDING,
            createdAtEpochMs = now,
            updatedAtEpochMs = now
        )

        var stagedSource: ir.behnamghafari.vaultix.storage.StagedPrivateSource? = null
        var encryptedTemp: ir.behnamghafari.vaultix.crypto.VerifiedVlt1EncryptedFile? = null
        var pendingUriRecorded = false
        var operationStarted = false

        try {
            dao.insertOperationWithItems(operation, listOf(item))
            operationStarted = dao.beginLockOperation(operationId, itemId, System.currentTimeMillis())
            check(operationStarted) { "The encryption operation could not be started" }

            val sourceDirectory = privateDirectory("source-staging")
            stagedSource = sourceStager.stage(sourceUri, sourceDirectory)
            check(
                dao.updateProcessingItemSourceMetadata(
                    itemId = itemId,
                    displayName = stagedSource.displayName,
                    mimeType = stagedSource.mimeType,
                    sizeBytes = stagedSource.sizeBytes,
                    updatedAtEpochMs = System.currentTimeMillis()
                ) == 1
            ) { "Source metadata could not be saved to the operation journal" }

            val encryptedDirectory = privateDirectory("encrypted-staging")
            val verificationDirectory = privateDirectory("verification")
            encryptedTemp = container.encryptToVerifiedTemp(
                source = stagedSource.file,
                passwordUtf8 = password,
                verificationTempDirectory = verificationDirectory,
                stagingDirectory = encryptedDirectory,
                mimeType = stagedSource.mimeType,
                originalDisplayName = stagedSource.displayName,
                originalModifiedTimeMillis = null
            )

            val outputName = Vlt1OutputNamePolicy.encryptedName(stagedSource.displayName)
            val recordUri = dao.pendingMediaStoreUriRecorder(itemId) {
                System.currentTimeMillis()
            }
            val outputUri = publisher.publish(
                encryptedSource = encryptedTemp.file,
                operationItemId = itemId,
                displayName = outputName,
                passwordUtf8 = password,
                verifier = outputVerifier,
                persistPendingUri = { uri ->
                    recordUri(uri).also { pendingUriRecorded = it }
                }
            )

            val deletionOutcome = if (sourceDeletionEnabled) {
                sourceDeletionWorkflow.deleteAfterVerifiedPublication(
                    operationId = operationId,
                    itemId = itemId,
                    expectedSourceUri = sourceUri.toString()
                )
            } else {
                check(
                    dao.completeLockOperation(
                        operationId = operationId,
                        itemId = itemId,
                        now = System.currentTimeMillis()
                    )
                ) { "The verified encryption operation could not be completed" }
                null
            }

            EncryptedOperationResult(
                operationId = operationId,
                itemId = itemId,
                outputUri = outputUri,
                outputDisplayName = outputName,
                sourceDeletionOutcome = deletionOutcome
            )
        } catch (failure: Throwable) {
            if (operationStarted) {
                withContext(NonCancellable + Dispatchers.IO) {
                    runCatching {
                        dao.failLockOperation(
                            operationId = operationId,
                            itemId = itemId,
                            recoveryRequired = pendingUriRecorded,
                            errorCode = failure.toVaultixErrorCode(),
                            now = System.currentTimeMillis()
                        )
                    }
                }
            }
            throw failure
        } finally {
            stagedSource?.close()
            encryptedTemp?.close()
            password.fill(0)
        }
    }


    suspend fun decryptSelectedDocument(
        sourceUri: Uri,
        passwordUtf8: ByteArray,
        operationIdOverride: String? = null,
        operationItemIdOverride: String? = null
    ): DecryptedOperationResult = withContext(Dispatchers.IO) {
        require(MediaStoreInputPolicy.isValidContentUri(sourceUri.toString())) {
            "A valid content URI from the Android document picker is required"
        }
        val password = passwordUtf8.copyOf()
        try {
            Vlt1PasswordPolicy.requireValid(password)
        } catch (failure: Throwable) {
            password.fill(0)
            throw failure
        }

        val now = System.currentTimeMillis()
        val operationId = OperationIdentityPolicy.resolve(operationIdOverride)
        val itemId = OperationIdentityPolicy.resolve(operationItemIdOverride)
        val operation = VaultOperationEntity(
            id = operationId,
            type = OperationType.UNLOCK,
            status = OperationStatus.PENDING,
            createdAtEpochMs = now,
            updatedAtEpochMs = now
        )
        val item = VaultOperationItemEntity(
            id = itemId,
            operationId = operationId,
            sourceUri = sourceUri.toString(),
            originalDisplayName = "encrypted-document",
            mimeType = ENCRYPTED_MIME_TYPE,
            expectedSizeBytes = null,
            status = OperationItemStatus.PENDING,
            createdAtEpochMs = now,
            updatedAtEpochMs = now
        )

        var stagedSource: ir.behnamghafari.vaultix.storage.StagedPrivateSource? = null
        var restoredTemp: ir.behnamghafari.vaultix.crypto.VerifiedVlt1Plaintext? = null
        var pendingUriRecorded = false
        var operationStarted = false
        try {
            dao.insertOperationWithItems(operation, listOf(item))
            operationStarted = dao.beginUnlockOperation(operationId, itemId, System.currentTimeMillis())
            check(operationStarted) { "The decryption operation could not be started" }

            stagedSource = sourceStager.stage(sourceUri, privateDirectory("source-staging"))
            check(
                dao.updateProcessingItemSourceMetadata(
                    itemId = itemId,
                    displayName = stagedSource.displayName,
                    mimeType = stagedSource.mimeType,
                    sizeBytes = stagedSource.sizeBytes,
                    updatedAtEpochMs = System.currentTimeMillis()
                ) == 1
            ) { "Encrypted source metadata could not be saved to the operation journal" }

            restoredTemp = container.decryptToPrivateTemp(
                encryptedSource = stagedSource.file,
                passwordUtf8 = password,
                privateTempDirectory = privateDirectory("restored-staging")
            )

            val metadata = restoredTemp.metadata
            val relativePath = OUTPUT_RELATIVE_PATH
            val outputName = Vlt1OutputNamePolicy.restoredName(metadata.originalDisplayName) { candidate ->
                gateway.exists(candidate, relativePath)
            }
            val outputMime = metadata.mimeType ?: "application/octet-stream"
            val recordUri = dao.pendingMediaStoreUriRecorder(itemId) { System.currentTimeMillis() }
            val outputUri = plaintextPublisher.publish(
                plaintextSource = restoredTemp.file,
                operationItemId = itemId,
                displayName = outputName,
                mimeType = outputMime,
                relativePath = relativePath,
                persistPendingUri = { uri ->
                    recordUri(uri).also { pendingUriRecorded = it }
                }
            )

            check(
                dao.completeUnlockOperation(
                    operationId = operationId,
                    itemId = itemId,
                    now = System.currentTimeMillis()
                )
            ) { "The verified decryption operation could not be completed" }

            DecryptedOperationResult(
                operationId = operationId,
                itemId = itemId,
                outputUri = outputUri,
                outputDisplayName = outputName
            )
        } catch (failure: Throwable) {
            if (operationStarted) {
                withContext(NonCancellable + Dispatchers.IO) {
                    runCatching {
                        dao.failUnlockOperation(
                            operationId = operationId,
                            itemId = itemId,
                            recoveryRequired = pendingUriRecorded,
                            errorCode = failure.toVaultixErrorCode(),
                            now = System.currentTimeMillis()
                        )
                    }
                }
            }
            throw failure
        } finally {
            stagedSource?.close()
            restoredTemp?.close()
            password.fill(0)
        }
    }

    /**
     * Resumes an interrupted LOCK source-deletion checkpoint after the user re-enters
     * the password. The exact published output is authenticated again before deletion.
     * This never repeats encryption or output publication.
     */
    suspend fun recoverInterruptedSourceDeletion(
        operationId: String,
        passwordUtf8: ByteArray
    ): InterruptedSourceDeletionOutcome = withContext(Dispatchers.IO) {
        val password = passwordUtf8.copyOf()
        try {
            Vlt1PasswordPolicy.requireValid(password)
            val recovery = InterruptedSourceDeletionRecovery(
                journal = RoomInterruptedSourceDeletionJournal(dao),
                outputVerifier = outputVerifier,
                sourceDeleter = InterruptedSafSourceDeleter { uri ->
                    sourceDeleter.deleteExactDocument(uri)
                }
            )
            recovery.resume(operationId, password)
        } finally {
            password.fill(0)
        }
    }

    /**
     * Lists lock operations paused at the source-deletion checkpoint.
     * Startup may surface these for password-gated user recovery, but must never
     * resume deletion automatically because the encryption password is not persisted.
     */
    suspend fun getInterruptedSourceDeletionOperations(): List<VaultOperationEntity> =
        withContext(Dispatchers.IO) { dao.getInterruptedSourceDeletionOperations() }

    /**
     * Reconciles interrupted unlocks once at app startup. Only journaled pending
     * outputs that the provider confirms are still pending and owned by this app
     * can be deleted. Visible/unknown rows remain untouched for manual recovery.
     */
    suspend fun recoverInterruptedUnlocks(): List<Pair<String, InterruptedUnlockRecoveryResult>> =
        withContext(Dispatchers.IO) {
            val recovery = InterruptedUnlockRecovery(
                journal = RoomInterruptedUnlockRecoveryJournal(dao),
                pendingOutputRecovery = PendingMediaStoreRecovery(gateway, appContext.packageName)
            )
            val interrupted = dao.getInterruptedUnlockOperations().map { operation ->
                operation.id to recovery.cleanupPendingOutputAndPrepareRetry(operation.id)
            }
            val recoveryRequired = dao.getRecoveryRequiredUnlockOperations().map { operation ->
                operation.id to recovery.cleanupRecoveryRequiredUnlockAndPrepareRetry(operation.id)
            }
            interrupted + recoveryRequired
        }


    /**
     * Reconciles interrupted encryption operations. Only the exact journaled pending
     * encrypted output may be removed, and only after provider ownership is confirmed.
     */
    suspend fun recoverInterruptedLocks(): List<Pair<String, InterruptedLockRecoveryResult>> =
        withContext(Dispatchers.IO) {
            val recovery = InterruptedLockRecovery(
                journal = RoomInterruptedLockRecoveryJournal(dao),
                pendingOutputRecovery = PendingMediaStoreRecovery(gateway, appContext.packageName)
            )
            val interrupted = dao.getInterruptedLockOperations().map { operation ->
                operation.id to recovery.cleanupPendingOutputAndPrepareRetry(operation.id)
            }
            val recoveryRequired = dao.getRecoveryRequiredLockOperations().map { operation ->
                operation.id to recovery.cleanupRecoveryRequiredLockAndPrepareRetry(operation.id)
            }
            interrupted + recoveryRequired
        }

    private fun privateDirectory(name: String): File {
        val directory = File(appContext.filesDir, "vaultix/$name")
        check((directory.isDirectory || directory.mkdirs()) && directory.canWrite()) {
            "Vaultix private storage is unavailable"
        }
        return directory
    }

    private fun Throwable.toVaultixErrorCode(): String = when (this) {
        is StorageCapacityException -> "INSUFFICIENT_STORAGE"
        is SecurityException -> "SOURCE_PERMISSION_DENIED"
        is IllegalArgumentException -> "INVALID_INPUT"
        is java.io.IOException -> "STORAGE_IO_FAILED"
        else -> "ENCRYPTION_OR_PUBLISH_FAILED"
    }

    private companion object {
        const val ENCRYPTED_MIME_TYPE = "application/octet-stream"
        const val OUTPUT_RELATIVE_PATH = "Documents/Vaultix/"
    }
}

data class DecryptedOperationResult(
    val operationId: String,
    val itemId: String,
    val outputUri: String,
    val outputDisplayName: String
)
