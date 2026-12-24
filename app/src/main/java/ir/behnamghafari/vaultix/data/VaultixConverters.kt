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
}
