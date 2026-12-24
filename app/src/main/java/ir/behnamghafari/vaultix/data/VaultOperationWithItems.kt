package ir.behnamghafari.vaultix.data

import androidx.room.Embedded
import androidx.room.Relation

data class VaultOperationWithItems(
    @Embedded val operation: VaultOperationEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "operationId"
    )
    val items: List<VaultOperationItemEntity>
)
