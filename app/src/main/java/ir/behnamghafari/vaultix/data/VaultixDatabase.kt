package ir.behnamghafari.vaultix.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [VaultOperationEntity::class, VaultOperationItemEntity::class],
    version = 1,
    exportSchema = false
)
@TypeConverters(VaultixConverters::class)
abstract class VaultixDatabase : RoomDatabase() {
    abstract fun vaultOperationDao(): VaultOperationDao

    companion object {
        @Volatile private var INSTANCE: VaultixDatabase? = null

        fun getInstance(context: Context): VaultixDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    VaultixDatabase::class.java,
                    "vaultix_operations.db"
                ).build().also { INSTANCE = it }
            }
    }
}
