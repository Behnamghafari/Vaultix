package ir.behnamghafari.vaultix.data

import androidx.room.TypeConverter
import ir.behnamghafari.vaultix.operations.OperationItemStatus
import ir.behnamghafari.vaultix.operations.OperationStatus
import ir.behnamghafari.vaultix.operations.OperationType

class VaultixConverters {
    @TypeConverter fun operationTypeToString(value: OperationType): String = value.name
    @TypeConverter fun stringToOperationType(value: String): OperationType = OperationType.valueOf(value)
    @TypeConverter fun operationStatusToString(value: OperationStatus): String = value.name
    @TypeConverter fun stringToOperationStatus(value: String): OperationStatus = OperationStatus.valueOf(value)
    @TypeConverter fun itemStatusToString(value: OperationItemStatus): String = value.name
    @TypeConverter fun stringToItemStatus(value: String): OperationItemStatus = OperationItemStatus.valueOf(value)

    @TypeConverter fun batchQueueTypeToString(value: BatchQueueType): String = value.name
    @TypeConverter fun stringToBatchQueueType(value: String): BatchQueueType = BatchQueueType.valueOf(value)
    @TypeConverter fun batchQueueStatusToString(value: BatchQueueStatus): String = value.name
    @TypeConverter fun stringToBatchQueueStatus(value: String): BatchQueueStatus = BatchQueueStatus.valueOf(value)
    @TypeConverter fun batchQueueItemStatusToString(value: BatchQueueItemStatus): String = value.name
    @TypeConverter fun stringToBatchQueueItemStatus(value: String): BatchQueueItemStatus = BatchQueueItemStatus.valueOf(value)
}
