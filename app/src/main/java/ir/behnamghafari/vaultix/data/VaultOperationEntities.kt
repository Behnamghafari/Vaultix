package ir.behnamghafari.vaultix.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import ir.behnamghafari.vaultix.operations.OperationItemStatus
import ir.behnamghafari.vaultix.operations.OperationStatus
import ir.behnamghafari.vaultix.operations.OperationType

@Entity(tableName = "vault_operations", indices = [Index("status"), Index("createdAtEpochMs")])
data class VaultOperationEntity(
    @PrimaryKey val id: String,
    val type: OperationType,
    val status: OperationStatus,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val errorCode: String? = null
)

@Entity(
    tableName = "vault_operation_items",
    foreignKeys = [
        ForeignKey(
            entity = VaultOperationEntity::class,
            parentColumns = ["id"],
            childColumns = ["operationId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("operationId"), Index("status")]
)
data class VaultOperationItemEntity(
    @PrimaryKey val id: String,
    val operationId: String,
    val sourceUri: String,
    val outputUri: String? = null,
    val originalDisplayName: String,
    val mimeType: String?,
    val expectedSizeBytes: Long?,
    val status: OperationItemStatus,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val errorCode: String? = null
)
