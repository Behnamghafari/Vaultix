package ir.behnamghafari.vaultix.data

import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import kotlinx.coroutines.runBlocking
import ir.behnamghafari.vaultix.operations.OperationItemStatus
import ir.behnamghafari.vaultix.operations.OperationStatus
import ir.behnamghafari.vaultix.operations.OperationType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * Recreates the exact pre-queue Room schema so the production 1 -> 2 migration
 * is exercised against a real version-1 database with existing journal rows.
 */
@Database(
    entities = [VaultOperationEntity::class, VaultOperationItemEntity::class],
    version = 1,
    exportSchema = false
)
@TypeConverters(VaultixConverters::class)
abstract class VaultixV1MigrationTestDatabase : RoomDatabase()

@RunWith(RobolectricTestRunner::class)
class VaultixMigrationTest {
    @Test
    fun migrationOneToTwoPreservesExistingJournalAndCreatesQueueTables() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val databaseName = "vaultix_migration_1_2_test.db"
        context.deleteDatabase(databaseName)

        val versionOne = Room.databaseBuilder(
            context,
            VaultixV1MigrationTestDatabase::class.java,
            databaseName
        ).allowMainThreadQueries().build()

        try {
            versionOne.openHelper.writableDatabase.execSQL(
                """
                INSERT INTO vault_operations
                (id, type, status, createdAtEpochMs, updatedAtEpochMs, errorCode)
                VALUES ('legacy-operation', 'LOCK', 'COMPLETED', 100, 200, NULL)
                """.trimIndent()
            )
            versionOne.openHelper.writableDatabase.execSQL(
                """
                INSERT INTO vault_operation_items
                (id, operationId, sourceUri, outputUri, originalDisplayName, mimeType,
                 expectedSizeBytes, status, createdAtEpochMs, updatedAtEpochMs, errorCode)
                VALUES ('legacy-item', 'legacy-operation', 'content://source/legacy',
                 'content://media/legacy', 'legacy.bin', 'application/octet-stream',
                 512, 'COMPLETED', 100, 200, NULL)
                """.trimIndent()
            )
        } finally {
            versionOne.close()
        }

        val migrated = Room.databaseBuilder(
            context,
            VaultixDatabase::class.java,
            databaseName
        )
            .addMigrations(
                VaultixMigrations.MIGRATION_1_2,
                VaultixMigrations.MIGRATION_2_3
            )
            .allowMainThreadQueries()
            .build()

        try {
            val operation = migrated.vaultOperationDao().getOperation("legacy-operation")
            val item = migrated.vaultOperationDao().getItem("legacy-item")
            assertNotNull(operation)
            assertNotNull(item)
            assertEquals(OperationType.LOCK, operation!!.type)
            assertEquals(OperationStatus.COMPLETED, operation.status)
            assertEquals("content://media/legacy", item!!.outputUri)
            assertEquals(OperationItemStatus.COMPLETED, item.status)
            assertEquals("legacy.bin", item.originalDisplayName)

            val queue = BatchQueueEntity(
                id = "migrated-batch",
                type = BatchQueueType.UNLOCK,
                status = BatchQueueStatus.READY,
                createdAtEpochMs = 300,
                updatedAtEpochMs = 300
            )
            migrated.batchQueueDao().insertBatchWithItems(
                queue,
                listOf(
                    BatchQueueItemEntity(
                        id = "migrated-queue-item",
                        batchId = queue.id,
                        position = 0,
                        sourceUri = "content://source/queued",
                        displayName = "queued.vltx",
                        persistedReadPermission = true,
                        status = BatchQueueItemStatus.QUEUED,
                        createdAtEpochMs = 300,
                        updatedAtEpochMs = 300
                    )
                )
            )
            assertEquals(
                BatchQueueStatus.READY,
                migrated.batchQueueDao().getBatch(queue.id)!!.status
            )

            val foreignKeyViolations = migrated.openHelper.writableDatabase
                .query("PRAGMA foreign_key_check").use { it.count }
            assertEquals(0, foreignKeyViolations)
            assertTrue(migrated.openHelper.writableDatabase
                .query("SELECT name FROM sqlite_master WHERE type='table' AND name IN ('batch_queues','batch_queue_items')")
                .use { it.count == 2 })
        } finally {
            migrated.close()
            context.deleteDatabase(databaseName)
        }
    }
}
