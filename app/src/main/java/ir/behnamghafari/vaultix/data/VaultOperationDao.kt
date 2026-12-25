package ir.behnamghafari.vaultix.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow
import ir.behnamghafari.vaultix.operations.OperationItemStatus
import ir.behnamghafari.vaultix.operations.OperationStatus

@Dao
abstract class VaultOperationDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    abstract suspend fun insertOperation(operation: VaultOperationEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    abstract suspend fun insertItems(items: List<VaultOperationItemEntity>)

    @Transaction
    open suspend fun insertOperationWithItems(
        operation: VaultOperationEntity,
        items: List<VaultOperationItemEntity>
    ) {
        require(items.isNotEmpty()) { "An operation must contain at least one item." }
        require(items.all { it.operationId == operation.id }) {
            "Every item must belong to the inserted operation."
        }
        insertOperation(operation)
        insertItems(items)
    }

    @Query("SELECT * FROM vault_operations WHERE id = :operationId LIMIT 1")
    abstract suspend fun getOperation(operationId: String): VaultOperationEntity?

    @Query("SELECT * FROM vault_operation_items WHERE id = :itemId LIMIT 1")
    abstract suspend fun getItem(itemId: String): VaultOperationItemEntity?

    @Query("SELECT * FROM vault_operation_items WHERE operationId = :operationId ORDER BY createdAtEpochMs, id")
    abstract suspend fun getItems(operationId: String): List<VaultOperationItemEntity>

    @Transaction
    @Query("SELECT * FROM vault_operations WHERE id = :operationId LIMIT 1")
    abstract suspend fun getOperationWithItems(operationId: String): VaultOperationWithItems?

    @Transaction
    @Query("""
        SELECT * FROM vault_operations
        WHERE status != 'COMPLETED'
           OR id IN (
                SELECT id FROM vault_operations
                ORDER BY createdAtEpochMs DESC
                LIMIT 20
           )
        ORDER BY createdAtEpochMs DESC
    """)
    abstract fun observeRecentOperations(): Flow<List<VaultOperationWithItems>>

    @Query("SELECT * FROM vault_operations WHERE status != 'COMPLETED' ORDER BY createdAtEpochMs")
    abstract fun observeIncompleteOperations(): Flow<List<VaultOperationEntity>>

    /** All completed encryption operations, used to populate the private in-app vault. */
    @Transaction
    @Query("""
        SELECT * FROM vault_operations
        WHERE type = 'LOCK' AND status = 'COMPLETED'
        ORDER BY createdAtEpochMs DESC
    """)
    abstract fun observeCompletedLockOperations(): Flow<List<VaultOperationWithItems>>

    @Query("SELECT * FROM vault_operation_items WHERE operationId = :operationId ORDER BY createdAtEpochMs, id")
    abstract fun observeItems(operationId: String): Flow<List<VaultOperationItemEntity>>

    /**
     * Persists the exact provider URI immediately after a pending output is created.
     * The caller must not write bytes or make the row visible until this returns 1.
     * outputUri is write-once so a retry cannot silently redirect a journal item.
     */
    @Query("""
        UPDATE vault_operation_items
        SET outputUri = :outputUri, updatedAtEpochMs = :updatedAtEpochMs, errorCode = NULL
        WHERE id = :itemId
          AND status = :expectedStatus
          AND outputUri IS NULL
    """)
    abstract suspend fun recordPendingOutputUri(
        itemId: String,
        expectedStatus: OperationItemStatus,
        outputUri: String,
        updatedAtEpochMs: Long
    ): Int

    @Query("""
        UPDATE vault_operations
        SET status = :toStatus, updatedAtEpochMs = :updatedAtEpochMs, errorCode = :errorCode
        WHERE id = :operationId AND status = :expectedStatus
    """)
    abstract suspend fun compareAndSetStatus(
        operationId: String,
        expectedStatus: OperationStatus,
        toStatus: OperationStatus,
        updatedAtEpochMs: Long,
        errorCode: String? = null
    ): Int

    @Query("""
        UPDATE vault_operation_items
        SET status = :toStatus, updatedAtEpochMs = :updatedAtEpochMs, errorCode = :errorCode
        WHERE id = :itemId AND status = :expectedStatus
    """)
    abstract suspend fun compareAndSetItemStatus(
        itemId: String,
        expectedStatus: OperationItemStatus,
        toStatus: OperationItemStatus,
        updatedAtEpochMs: Long,
        errorCode: String? = null
    ): Int

    @Query("""
        UPDATE vault_operation_items
        SET originalDisplayName = :displayName,
            mimeType = :mimeType,
            expectedSizeBytes = :sizeBytes,
            updatedAtEpochMs = :updatedAtEpochMs
        WHERE id = :itemId
          AND status = 'PROCESSING'
          AND outputUri IS NULL
    """)
    abstract suspend fun updateProcessingItemSourceMetadata(
        itemId: String, displayName: String, mimeType: String?, sizeBytes: Long, updatedAtEpochMs: Long
    ): Int

    @Transaction
    open suspend fun beginLockOperation(operationId: String, itemId: String, now: Long): Boolean {
        if (compareAndSetStatus(operationId, OperationStatus.PENDING, OperationStatus.ENCRYPTING, now) != 1) return false
        check(compareAndSetItemStatus(itemId, OperationItemStatus.PENDING, OperationItemStatus.PROCESSING, now) == 1) {
            "Lock operation item could not enter processing"
        }
        return true
    }

    @Transaction
    open suspend fun completeLockOperation(operationId: String, itemId: String, now: Long): Boolean {
        if (compareAndSetStatus(operationId, OperationStatus.ENCRYPTING, OperationStatus.OUTPUT_VERIFIED, now) != 1) return false
        check(compareAndSetItemStatus(itemId, OperationItemStatus.PROCESSING, OperationItemStatus.OUTPUT_VERIFIED, now) == 1) {
            "Lock operation item could not be marked output-verified"
        }
        check(compareAndSetStatus(operationId, OperationStatus.OUTPUT_VERIFIED, OperationStatus.COMPLETED, now) == 1) {
            "Lock operation could not be completed"
        }
        check(compareAndSetItemStatus(itemId, OperationItemStatus.OUTPUT_VERIFIED, OperationItemStatus.COMPLETED, now) == 1) {
            "Lock operation item could not be completed"
        }
        return true
    }

    @Transaction
    open suspend fun failLockOperation(
        operationId: String, itemId: String, recoveryRequired: Boolean, errorCode: String, now: Long
    ): Boolean {
        val operationTarget = if (recoveryRequired) OperationStatus.RECOVERY_REQUIRED else OperationStatus.ENCRYPTION_FAILED_RETRYABLE
        val itemTarget = if (recoveryRequired) OperationItemStatus.RECOVERY_REQUIRED else OperationItemStatus.FAILED_RETRYABLE
        if (compareAndSetStatus(operationId, OperationStatus.ENCRYPTING, operationTarget, now, errorCode) != 1) return false
        check(compareAndSetItemStatus(itemId, OperationItemStatus.PROCESSING, itemTarget, now, errorCode) == 1) {
            "Lock operation item failure state could not be persisted"
        }
        return true
    }


    @Transaction
    open suspend fun beginUnlockOperation(operationId: String, itemId: String, now: Long): Boolean {
        if (compareAndSetStatus(operationId, OperationStatus.PENDING, OperationStatus.DECRYPTING, now) != 1) return false
        check(compareAndSetItemStatus(itemId, OperationItemStatus.PENDING, OperationItemStatus.PROCESSING, now) == 1) {
            "Unlock operation item could not enter processing"
        }
        return true
    }

    @Transaction
    open suspend fun completeUnlockOperation(operationId: String, itemId: String, now: Long): Boolean {
        if (compareAndSetStatus(operationId, OperationStatus.DECRYPTING, OperationStatus.RESTORED_OUTPUT_VERIFIED, now) != 1) return false
        check(compareAndSetItemStatus(itemId, OperationItemStatus.PROCESSING, OperationItemStatus.OUTPUT_VERIFIED, now) == 1) {
            "Unlock operation item could not be marked output-verified"
        }
        check(compareAndSetStatus(operationId, OperationStatus.RESTORED_OUTPUT_VERIFIED, OperationStatus.COMPLETED, now) == 1) {
            "Unlock operation could not be completed"
        }
        check(compareAndSetItemStatus(itemId, OperationItemStatus.OUTPUT_VERIFIED, OperationItemStatus.COMPLETED, now) == 1) {
            "Unlock operation item could not be completed"
        }
        return true
    }

    @Transaction
    open suspend fun failUnlockOperation(
        operationId: String, itemId: String, recoveryRequired: Boolean, errorCode: String, now: Long
    ): Boolean {
        val operationTarget = if (recoveryRequired) OperationStatus.RECOVERY_REQUIRED else OperationStatus.DECRYPTION_FAILED_RETRYABLE
        val itemTarget = if (recoveryRequired) OperationItemStatus.RECOVERY_REQUIRED else OperationItemStatus.FAILED_RETRYABLE
        if (compareAndSetStatus(operationId, OperationStatus.DECRYPTING, operationTarget, now, errorCode) != 1) return false
        check(compareAndSetItemStatus(itemId, OperationItemStatus.PROCESSING, itemTarget, now, errorCode) == 1) {
            "Unlock operation item failure state could not be persisted"
        }
        return true
    }



    @Transaction
    open suspend fun markLockOutputVerified(operationId: String, itemId: String, now: Long): Boolean {
        val operation = getOperation(operationId) ?: return false
        val item = getItem(itemId) ?: return false
        if (operation.type != ir.behnamghafari.vaultix.operations.OperationType.LOCK ||
            operation.status != OperationStatus.ENCRYPTING ||
            item.operationId != operationId ||
            item.status != OperationItemStatus.PROCESSING ||
            item.outputUri.isNullOrBlank()
        ) return false
        if (compareAndSetStatus(operationId, OperationStatus.ENCRYPTING, OperationStatus.OUTPUT_VERIFIED, now) != 1) return false
        check(compareAndSetItemStatus(itemId, OperationItemStatus.PROCESSING, OperationItemStatus.OUTPUT_VERIFIED, now) == 1) {
            "Verified encrypted output could not be journaled for the operation item"
        }
        return true
    }

    @Transaction
    open suspend fun markUnlockOutputVerified(operationId: String, itemId: String, now: Long): Boolean {
        val operation = getOperation(operationId) ?: return false
        val item = getItem(itemId) ?: return false
        if (operation.type != ir.behnamghafari.vaultix.operations.OperationType.UNLOCK ||
            operation.status != OperationStatus.DECRYPTING ||
            item.operationId != operationId ||
            item.status != OperationItemStatus.PROCESSING ||
            item.outputUri.isNullOrBlank()
        ) return false
        if (compareAndSetStatus(operationId, OperationStatus.DECRYPTING, OperationStatus.RESTORED_OUTPUT_VERIFIED, now) != 1) return false
        check(compareAndSetItemStatus(itemId, OperationItemStatus.PROCESSING, OperationItemStatus.OUTPUT_VERIFIED, now) == 1) {
            "Verified restored output could not be journaled for the operation item"
        }
        return true
    }

    /**
     * Persists deletion intent only after the output has been verified. A failed
     * deletion can be retried from its dedicated state without repeating encryption.
     */
    @Transaction
    open suspend fun requestSourceDeletion(operationId: String, itemId: String, now: Long): Boolean {
        val operation = getOperation(operationId) ?: return false
        val item = getItem(itemId) ?: return false
        if (operation.type != ir.behnamghafari.vaultix.operations.OperationType.LOCK ||
            item.operationId != operationId
        ) return false
        if (item.outputUri.isNullOrBlank()) return false
        val expectedOperation: OperationStatus
        val expectedItem: OperationItemStatus
        when {
            operation.status == OperationStatus.OUTPUT_VERIFIED &&
                item.status == OperationItemStatus.OUTPUT_VERIFIED -> {
                expectedOperation = OperationStatus.OUTPUT_VERIFIED
                expectedItem = OperationItemStatus.OUTPUT_VERIFIED
            }
            operation.status == OperationStatus.SOURCE_DELETE_FAILED_RETRYABLE &&
                item.status == OperationItemStatus.SOURCE_DELETE_FAILED_RETRYABLE -> {
                expectedOperation = OperationStatus.SOURCE_DELETE_FAILED_RETRYABLE
                expectedItem = OperationItemStatus.SOURCE_DELETE_FAILED_RETRYABLE
            }
            else -> return false
        }
        if (compareAndSetStatus(operationId, expectedOperation, OperationStatus.SOURCE_DELETE_REQUESTED, now) != 1) return false
        check(compareAndSetItemStatus(itemId, expectedItem, OperationItemStatus.SOURCE_DELETE_REQUESTED, now) == 1) {
            "Source deletion intent could not be persisted for the operation item"
        }
        return true
    }

    @Transaction
    open suspend fun markSourceRemoved(operationId: String, itemId: String, now: Long): Boolean {
        val operation = getOperation(operationId) ?: return false
        val item = getItem(itemId) ?: return false
        if (operation.type != ir.behnamghafari.vaultix.operations.OperationType.LOCK ||
            operation.status != OperationStatus.SOURCE_DELETE_REQUESTED ||
            item.operationId != operationId ||
            item.status != OperationItemStatus.SOURCE_DELETE_REQUESTED
        ) return false
        if (compareAndSetStatus(operationId, OperationStatus.SOURCE_DELETE_REQUESTED, OperationStatus.SOURCE_REMOVED, now) != 1) return false
        check(compareAndSetItemStatus(itemId, OperationItemStatus.SOURCE_DELETE_REQUESTED, OperationItemStatus.SOURCE_REMOVED, now) == 1) {
            "Source removal could not be journaled for the operation item"
        }
        return true
    }

    @Transaction
    open suspend fun completeLockAfterSourceRemoval(operationId: String, itemId: String, now: Long): Boolean {
        val operation = getOperation(operationId) ?: return false
        val item = getItem(itemId) ?: return false
        if (operation.type != ir.behnamghafari.vaultix.operations.OperationType.LOCK ||
            operation.status != OperationStatus.SOURCE_REMOVED ||
            item.operationId != operationId ||
            item.status != OperationItemStatus.SOURCE_REMOVED
        ) return false
        if (compareAndSetStatus(operationId, OperationStatus.SOURCE_REMOVED, OperationStatus.COMPLETED, now) != 1) return false
        check(compareAndSetItemStatus(itemId, OperationItemStatus.SOURCE_REMOVED, OperationItemStatus.COMPLETED, now) == 1) {
            "Completed lock item could not be journaled"
        }
        return true
    }

    @Transaction
    open suspend fun failSourceDeletion(operationId: String, itemId: String, errorCode: String, now: Long): Boolean {
        val operation = getOperation(operationId) ?: return false
        val item = getItem(itemId) ?: return false
        if (operation.type != ir.behnamghafari.vaultix.operations.OperationType.LOCK ||
            operation.status != OperationStatus.SOURCE_DELETE_REQUESTED ||
            item.operationId != operationId ||
            item.status != OperationItemStatus.SOURCE_DELETE_REQUESTED
        ) return false
        if (compareAndSetStatus(operationId, OperationStatus.SOURCE_DELETE_REQUESTED, OperationStatus.SOURCE_DELETE_FAILED_RETRYABLE, now, errorCode) != 1) return false
        check(compareAndSetItemStatus(itemId, OperationItemStatus.SOURCE_DELETE_REQUESTED, OperationItemStatus.SOURCE_DELETE_FAILED_RETRYABLE, now, errorCode) == 1) {
            "Source deletion failure could not be journaled for the operation item"
        }
        return true
    }

    @Transaction
    open suspend fun requestEncryptedSourceDeletion(operationId: String, itemId: String, now: Long): Boolean {
        val operation = getOperation(operationId) ?: return false
        val item = getItem(itemId) ?: return false
        if (operation.type != ir.behnamghafari.vaultix.operations.OperationType.UNLOCK ||
            item.operationId != operationId
        ) return false
        if (item.outputUri.isNullOrBlank()) return false
        val expectedOperation: OperationStatus
        val expectedItem: OperationItemStatus
        when {
            operation.status == OperationStatus.RESTORED_OUTPUT_VERIFIED &&
                item.status == OperationItemStatus.OUTPUT_VERIFIED -> {
                expectedOperation = OperationStatus.RESTORED_OUTPUT_VERIFIED
                expectedItem = OperationItemStatus.OUTPUT_VERIFIED
            }
            operation.status == OperationStatus.ENCRYPTED_SOURCE_DELETE_FAILED_RETRYABLE &&
                item.status == OperationItemStatus.ENCRYPTED_SOURCE_DELETE_FAILED_RETRYABLE -> {
                expectedOperation = OperationStatus.ENCRYPTED_SOURCE_DELETE_FAILED_RETRYABLE
                expectedItem = OperationItemStatus.ENCRYPTED_SOURCE_DELETE_FAILED_RETRYABLE
            }
            else -> return false
        }
        if (compareAndSetStatus(operationId, expectedOperation, OperationStatus.ENCRYPTED_SOURCE_DELETE_REQUESTED, now) != 1) return false
        check(compareAndSetItemStatus(itemId, expectedItem, OperationItemStatus.ENCRYPTED_SOURCE_DELETE_REQUESTED, now) == 1) {
            "Encrypted source deletion intent could not be persisted for the operation item"
        }
        return true
    }

    @Transaction
    open suspend fun markEncryptedSourceRemoved(operationId: String, itemId: String, now: Long): Boolean {
        val operation = getOperation(operationId) ?: return false
        val item = getItem(itemId) ?: return false
        if (operation.type != ir.behnamghafari.vaultix.operations.OperationType.UNLOCK ||
            operation.status != OperationStatus.ENCRYPTED_SOURCE_DELETE_REQUESTED ||
            item.operationId != operationId ||
            item.status != OperationItemStatus.ENCRYPTED_SOURCE_DELETE_REQUESTED
        ) return false
        if (compareAndSetStatus(operationId, OperationStatus.ENCRYPTED_SOURCE_DELETE_REQUESTED, OperationStatus.ENCRYPTED_SOURCE_REMOVED, now) != 1) return false
        check(compareAndSetItemStatus(itemId, OperationItemStatus.ENCRYPTED_SOURCE_DELETE_REQUESTED, OperationItemStatus.ENCRYPTED_SOURCE_REMOVED, now) == 1) {
            "Encrypted source removal could not be journaled for the operation item"
        }
        return true
    }

    @Transaction
    open suspend fun completeUnlockAfterSourceRemoval(operationId: String, itemId: String, now: Long): Boolean {
        val operation = getOperation(operationId) ?: return false
        val item = getItem(itemId) ?: return false
        if (operation.type != ir.behnamghafari.vaultix.operations.OperationType.UNLOCK ||
            operation.status != OperationStatus.ENCRYPTED_SOURCE_REMOVED ||
            item.operationId != operationId ||
            item.status != OperationItemStatus.ENCRYPTED_SOURCE_REMOVED
        ) return false
        if (compareAndSetStatus(operationId, OperationStatus.ENCRYPTED_SOURCE_REMOVED, OperationStatus.COMPLETED, now) != 1) return false
        check(compareAndSetItemStatus(itemId, OperationItemStatus.ENCRYPTED_SOURCE_REMOVED, OperationItemStatus.COMPLETED, now) == 1) {
            "Completed unlock item could not be journaled"
        }
        return true
    }

    @Transaction
    open suspend fun failEncryptedSourceDeletion(operationId: String, itemId: String, errorCode: String, now: Long): Boolean {
        val operation = getOperation(operationId) ?: return false
        val item = getItem(itemId) ?: return false
        if (operation.type != ir.behnamghafari.vaultix.operations.OperationType.UNLOCK ||
            operation.status != OperationStatus.ENCRYPTED_SOURCE_DELETE_REQUESTED ||
            item.operationId != operationId ||
            item.status != OperationItemStatus.ENCRYPTED_SOURCE_DELETE_REQUESTED
        ) return false
        if (compareAndSetStatus(operationId, OperationStatus.ENCRYPTED_SOURCE_DELETE_REQUESTED, OperationStatus.ENCRYPTED_SOURCE_DELETE_FAILED_RETRYABLE, now, errorCode) != 1) return false
        check(compareAndSetItemStatus(itemId, OperationItemStatus.ENCRYPTED_SOURCE_DELETE_REQUESTED, OperationItemStatus.ENCRYPTED_SOURCE_DELETE_FAILED_RETRYABLE, now, errorCode) == 1) {
            "Encrypted source deletion failure could not be journaled for the operation item"
        }
        return true
    }

    /**
     * Finalizes recovery only after the storage layer has confirmed that the exact
     * journaled output was safely removed (or already absent). Clearing outputUri and
     * making the operation retryable are one Room transaction.
     */
    @Transaction
    open suspend fun finishPendingUnlockCleanup(
        operationId: String,
        itemId: String,
        expectedOutputUri: String,
        now: Long
    ): Boolean {
        val operation = getOperation(operationId) ?: return false
        val item = getItem(itemId) ?: return false
        if (operation.type != ir.behnamghafari.vaultix.operations.OperationType.UNLOCK ||
            operation.status != OperationStatus.DECRYPTING ||
            item.operationId != operationId ||
            item.status != OperationItemStatus.PROCESSING ||
            item.outputUri != expectedOutputUri
        ) return false

        val itemUpdated = clearPendingUnlockOutputUri(
            itemId = itemId,
            expectedOutputUri = expectedOutputUri,
            now = now
        )
        if (itemUpdated != 1) return false
        val operationUpdated = compareAndSetStatus(
            operationId = operationId,
            expectedStatus = OperationStatus.DECRYPTING,
            toStatus = OperationStatus.DECRYPTION_FAILED_RETRYABLE,
            updatedAtEpochMs = now,
            errorCode = "INTERRUPTED_PENDING_OUTPUT_CLEANED"
        )
        check(operationUpdated == 1) { "Unlock operation recovery state changed unexpectedly" }
        val itemStatusUpdated = compareAndSetItemStatus(
            itemId = itemId,
            expectedStatus = OperationItemStatus.PROCESSING,
            toStatus = OperationItemStatus.FAILED_RETRYABLE,
            updatedAtEpochMs = now,
            errorCode = "INTERRUPTED_PENDING_OUTPUT_CLEANED"
        )
        check(itemStatusUpdated == 1) { "Unlock item recovery state changed unexpectedly" }
        return true
    }

    /**
     * RECOVERY_REQUIRED unlocks are retryable only after the exact journaled output
     * has been confirmed absent or safely removed. State and URI changes are atomic.
     */
    @Transaction
    open suspend fun finishRecoveryRequiredUnlockCleanup(
        operationId: String,
        itemId: String,
        expectedOutputUri: String,
        now: Long
    ): Boolean {
        val operation = getOperation(operationId) ?: return false
        val item = getItem(itemId) ?: return false
        if (operation.type != ir.behnamghafari.vaultix.operations.OperationType.UNLOCK ||
            operation.status != OperationStatus.RECOVERY_REQUIRED ||
            item.operationId != operationId ||
            item.status != OperationItemStatus.RECOVERY_REQUIRED ||
            item.outputUri != expectedOutputUri
        ) return false

        if (clearRecoveryRequiredUnlockOutputUri(itemId, expectedOutputUri, now) != 1) return false
        check(compareAndSetStatus(
            operationId, OperationStatus.RECOVERY_REQUIRED,
            OperationStatus.DECRYPTION_FAILED_RETRYABLE, now,
            "RECOVERY_REQUIRED_OUTPUT_RECONCILED"
        ) == 1) { "Recovery-required unlock state changed unexpectedly" }
        check(compareAndSetItemStatus(
            itemId, OperationItemStatus.RECOVERY_REQUIRED,
            OperationItemStatus.FAILED_RETRYABLE, now,
            "RECOVERY_REQUIRED_OUTPUT_RECONCILED"
        ) == 1) { "Recovery-required unlock item state changed unexpectedly" }
        return true
    }

    @Query("""
        UPDATE vault_operation_items
        SET outputUri = NULL, updatedAtEpochMs = :now, errorCode = NULL
        WHERE id = :itemId AND outputUri = :expectedOutputUri
          AND status = 'RECOVERY_REQUIRED'
    """)
    abstract suspend fun clearRecoveryRequiredUnlockOutputUri(
        itemId: String,
        expectedOutputUri: String,
        now: Long
    ): Int

    @Query("""
        UPDATE vault_operation_items
        SET outputUri = NULL, updatedAtEpochMs = :now, errorCode = NULL
        WHERE id = :itemId AND outputUri = :expectedOutputUri
          AND status = 'PROCESSING'
    """)
    abstract suspend fun clearPendingUnlockOutputUri(
        itemId: String,
        expectedOutputUri: String,
        now: Long
    ): Int

    @Query("""
        SELECT * FROM vault_operations
        WHERE type = 'UNLOCK' AND status = 'DECRYPTING'
        ORDER BY updatedAtEpochMs
    """)
    abstract suspend fun getInterruptedUnlockOperations(): List<VaultOperationEntity>

    @Query("""
        SELECT * FROM vault_operations
        WHERE type = 'UNLOCK' AND status = 'RECOVERY_REQUIRED'
        ORDER BY updatedAtEpochMs
    """)
    abstract suspend fun getRecoveryRequiredUnlockOperations(): List<VaultOperationEntity>


    @Transaction
    open suspend fun finishPendingLockCleanup(
        operationId: String, itemId: String, expectedOutputUri: String, now: Long
    ): Boolean {
        val operation = getOperation(operationId) ?: return false
        val item = getItem(itemId) ?: return false
        if (operation.type != ir.behnamghafari.vaultix.operations.OperationType.LOCK ||
            operation.status != OperationStatus.ENCRYPTING ||
            item.operationId != operationId ||
            item.status != OperationItemStatus.PROCESSING ||
            item.outputUri != expectedOutputUri
        ) return false
        if (clearPendingLockOutputUri(itemId, expectedOutputUri, now) != 1) return false
        check(compareAndSetStatus(
            operationId, OperationStatus.ENCRYPTING,
            OperationStatus.ENCRYPTION_FAILED_RETRYABLE, now,
            "INTERRUPTED_PENDING_OUTPUT_CLEANED"
        ) == 1) { "Lock operation recovery state changed unexpectedly" }
        check(compareAndSetItemStatus(
            itemId, OperationItemStatus.PROCESSING,
            OperationItemStatus.FAILED_RETRYABLE, now,
            "INTERRUPTED_PENDING_OUTPUT_CLEANED"
        ) == 1) { "Lock item recovery state changed unexpectedly" }
        return true
    }

    @Transaction
    open suspend fun finishRecoveryRequiredLockCleanup(
        operationId: String, itemId: String, expectedOutputUri: String, now: Long
    ): Boolean {
        val operation = getOperation(operationId) ?: return false
        val item = getItem(itemId) ?: return false
        if (operation.type != ir.behnamghafari.vaultix.operations.OperationType.LOCK ||
            operation.status != OperationStatus.RECOVERY_REQUIRED ||
            item.operationId != operationId ||
            item.status != OperationItemStatus.RECOVERY_REQUIRED ||
            item.outputUri != expectedOutputUri
        ) return false
        if (clearRecoveryRequiredLockOutputUri(itemId, expectedOutputUri, now) != 1) return false
        check(compareAndSetStatus(
            operationId, OperationStatus.RECOVERY_REQUIRED,
            OperationStatus.ENCRYPTION_FAILED_RETRYABLE, now,
            "RECOVERY_REQUIRED_OUTPUT_RECONCILED"
        ) == 1) { "Recovery-required lock state changed unexpectedly" }
        check(compareAndSetItemStatus(
            itemId, OperationItemStatus.RECOVERY_REQUIRED,
            OperationItemStatus.FAILED_RETRYABLE, now,
            "RECOVERY_REQUIRED_OUTPUT_RECONCILED"
        ) == 1) { "Recovery-required lock item state changed unexpectedly" }
        return true
    }

    @Query("""
        UPDATE vault_operation_items
        SET outputUri = NULL, updatedAtEpochMs = :now, errorCode = NULL
        WHERE id = :itemId AND outputUri = :expectedOutputUri AND status = 'PROCESSING'
    """)
    abstract suspend fun clearPendingLockOutputUri(itemId: String, expectedOutputUri: String, now: Long): Int

    @Query("""
        UPDATE vault_operation_items
        SET outputUri = NULL, updatedAtEpochMs = :now, errorCode = NULL
        WHERE id = :itemId AND outputUri = :expectedOutputUri AND status = 'RECOVERY_REQUIRED'
    """)
    abstract suspend fun clearRecoveryRequiredLockOutputUri(itemId: String, expectedOutputUri: String, now: Long): Int

    @Query("""
        SELECT * FROM vault_operations
        WHERE type = 'LOCK' AND status = 'ENCRYPTING'
        ORDER BY updatedAtEpochMs
    """)
    abstract suspend fun getInterruptedLockOperations(): List<VaultOperationEntity>

    @Query("""
        SELECT * FROM vault_operations
        WHERE type = 'LOCK' AND status = 'RECOVERY_REQUIRED'
        ORDER BY updatedAtEpochMs
    """)
    abstract suspend fun getRecoveryRequiredLockOperations(): List<VaultOperationEntity>

    /**
     * Makes an operation retryable only after marker recovery confirms the unjournaled
     * output is absent or safely deleted. The item must still have a null output URI.
     */
    @Transaction
    open suspend fun finishUnjournaledOutputCleanup(operationId: String, itemId: String, now: Long): Boolean {
        val operation = getOperation(operationId) ?: return false
        val item = getItem(itemId) ?: return false
        if (item.operationId != operationId || item.outputUri != null) return false

        val expectedOperation: OperationStatus
        val expectedItem: OperationItemStatus
        val targetOperation: OperationStatus
        when (operation.type) {
            ir.behnamghafari.vaultix.operations.OperationType.LOCK -> {
                expectedOperation = operation.status
                expectedItem = item.status
                if (!((expectedOperation == OperationStatus.ENCRYPTING && expectedItem == OperationItemStatus.PROCESSING) ||
                    (expectedOperation == OperationStatus.RECOVERY_REQUIRED && expectedItem == OperationItemStatus.RECOVERY_REQUIRED))
                ) return false
                targetOperation = OperationStatus.ENCRYPTION_FAILED_RETRYABLE
            }
            ir.behnamghafari.vaultix.operations.OperationType.UNLOCK -> {
                expectedOperation = operation.status
                expectedItem = item.status
                if (!((expectedOperation == OperationStatus.DECRYPTING && expectedItem == OperationItemStatus.PROCESSING) ||
                    (expectedOperation == OperationStatus.RECOVERY_REQUIRED && expectedItem == OperationItemStatus.RECOVERY_REQUIRED))
                ) return false
                targetOperation = OperationStatus.DECRYPTION_FAILED_RETRYABLE
            }
        }

        run {
            check(compareAndSetStatus(
                operationId, expectedOperation, targetOperation, now,
                "INTERRUPTED_UNJOURNALED_OUTPUT_RECONCILED"
            ) == 1) { "Unjournaled output operation state changed unexpectedly" }
            check(markUnjournaledItemRetryable(
                itemId, expectedItem, now, "INTERRUPTED_UNJOURNALED_OUTPUT_RECONCILED"
            ) == 1) { "Unjournaled output item state changed unexpectedly" }
        }
        return true
    }

    @Query("""
        UPDATE vault_operation_items
        SET status = 'FAILED_RETRYABLE', updatedAtEpochMs = :now, errorCode = :errorCode
        WHERE id = :itemId AND status = :expectedStatus AND outputUri IS NULL
    """)
    abstract suspend fun markUnjournaledItemRetryable(
        itemId: String, expectedStatus: OperationItemStatus, now: Long, errorCode: String
    ): Int

    @Query("""
        SELECT * FROM vault_operations
        WHERE type = 'LOCK'
          AND status IN ('SOURCE_DELETE_REQUESTED', 'SOURCE_DELETE_FAILED_RETRYABLE')
        ORDER BY updatedAtEpochMs
    """)
    abstract suspend fun getInterruptedSourceDeletionOperations(): List<VaultOperationEntity>

    @Query("SELECT * FROM vault_operations WHERE status = 'RECOVERY_REQUIRED' ORDER BY updatedAtEpochMs")
    abstract suspend fun getOperationsRequiringRecovery(): List<VaultOperationEntity>
}
