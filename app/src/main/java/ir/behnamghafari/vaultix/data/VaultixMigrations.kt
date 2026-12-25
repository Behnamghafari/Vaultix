package ir.behnamghafari.vaultix.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

object VaultixMigrations {
    /**
     * Adds the durable multi-file queue without touching the existing operation journal.
     * Existing history and recovery rows are preserved exactly.
     */
    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("""
                CREATE TABLE IF NOT EXISTS batch_queues (
                    id TEXT NOT NULL,
                    type TEXT NOT NULL,
                    status TEXT NOT NULL,
                    createdAtEpochMs INTEGER NOT NULL,
                    updatedAtEpochMs INTEGER NOT NULL,
                    PRIMARY KEY(id)
                )
            """.trimIndent())
            db.execSQL("""
                CREATE INDEX IF NOT EXISTS index_batch_queues_status
                ON batch_queues(status)
            """.trimIndent())
            db.execSQL("""
                CREATE INDEX IF NOT EXISTS index_batch_queues_updatedAtEpochMs
                ON batch_queues(updatedAtEpochMs)
            """.trimIndent())
            db.execSQL("""
                CREATE TABLE IF NOT EXISTS batch_queue_items (
                    id TEXT NOT NULL,
                    batchId TEXT NOT NULL,
                    position INTEGER NOT NULL,
                    sourceUri TEXT NOT NULL,
                    displayName TEXT NOT NULL,
                    persistedReadPermission INTEGER NOT NULL,
                    status TEXT NOT NULL,
                    operationId TEXT,
                    operationItemId TEXT,
                    createdAtEpochMs INTEGER NOT NULL,
                    updatedAtEpochMs INTEGER NOT NULL,
                    errorCode TEXT,
                    PRIMARY KEY(id),
                    FOREIGN KEY(batchId) REFERENCES batch_queues(id) ON UPDATE NO ACTION ON DELETE CASCADE
                )
            """.trimIndent())
            db.execSQL("""
                CREATE INDEX IF NOT EXISTS index_batch_queue_items_batchId
                ON batch_queue_items(batchId)
            """.trimIndent())
            db.execSQL("""
                CREATE UNIQUE INDEX IF NOT EXISTS index_batch_queue_items_batchId_position
                ON batch_queue_items(batchId, position)
            """.trimIndent())
            db.execSQL("""
                CREATE UNIQUE INDEX IF NOT EXISTS index_batch_queue_items_operationId
                ON batch_queue_items(operationId)
            """.trimIndent())
        }
    }

    /**
     * Adds the separately tracked persisted write grant. Existing queued items
     * remain explicitly read-only until their source is reselected.
     */
    val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("""
                ALTER TABLE batch_queue_items
                ADD COLUMN persistedWritePermission INTEGER NOT NULL DEFAULT 0
            """.trimIndent())
        }
    }

}
