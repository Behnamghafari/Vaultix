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

    @Query("SELECT * FROM vault_operation_items WHERE operationId = :operationId ORDER BY createdAtEpochMs, id")
    abstract suspend fun getItems(operationId: String): List<VaultOperationItemEntity>

    @Query("SELECT * FROM vault_operations WHERE status != 'COMPLETED' ORDER BY createdAtEpochMs")
    abstract fun observeIncompleteOperations(): Flow<List<VaultOperationEntity>>

    @Query("SELECT * FROM vault_operation_items WHERE operationId = :operationId ORDER BY createdAtEpochMs, id")
    abstract fun observeItems(operationId: String): Flow<List<VaultOperationItemEntity>>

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

    @Query("SELECT * FROM vault_operations WHERE status = 'RECOVERY_REQUIRED' ORDER BY updatedAtEpochMs")
    abstract suspend fun getOperationsRequiringRecovery(): List<VaultOperationEntity>
}
