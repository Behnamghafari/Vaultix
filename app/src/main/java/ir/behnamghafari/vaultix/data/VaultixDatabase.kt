package ir.behnamghafari.vaultix.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [
        VaultOperationEntity::class,
        VaultOperationItemEntity::class,
        BatchQueueEntity::class,
        BatchQueueItemEntity::class
    ],
    version = 2,
    exportSchema = true
)
@TypeConverters(VaultixConverters::class)
abstract class VaultixDatabase : RoomDatabase() {
    abstract fun vaultOperationDao(): VaultOperationDao
    abstract fun batchQueueDao(): BatchQueueDao

    companion object {
        @Volatile private var INSTANCE: VaultixDatabase? = null

        fun getInstance(context: Context): VaultixDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    VaultixDatabase::class.java,
                    "vaultix_operations.db"
                )
                    .addMigrations(VaultixMigrations.MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
