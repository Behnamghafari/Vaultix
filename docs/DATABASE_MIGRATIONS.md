# Vaultix database schema and migration policy

Vaultix stores operation history, recovery journal metadata, and durable batch-selection
metadata in the private Room database `vaultix_operations.db`. It must never store
passwords, derived keys, or plaintext file contents.

## Current schema

- Room schema version: **2**
- Room version: **2.6.1**
- Export location: `app/schemas/`
- Schema export is enabled in `VaultixDatabase` and configured through KAPT.
- Version 2 adds `batch_queues` and `batch_queue_items`; the existing operation
  journal tables are preserved unchanged.

The exported JSON schema files are part of the source of truth for future database
upgrades. After a successful Room compilation, review and commit the generated
`app/schemas/<version>.json` file whenever the schema changes.

## Batch queue privacy and recovery

- Queue rows contain the selected content URI, display name, order, permission state,
  progress state, and correlation IDs for the operation journal.
- Queue rows never contain a password, password hash, derived key, or plaintext data.
- A queue item is eligible for automatic continuation only while Android still grants
  persisted read access to its source URI.
- After process death, an interrupted batch must pause and request the password again.
  The password is never persisted to enable background resumption.
- The batch queue is separate from `vault_operations` and
  `vault_operation_items`. The latter remain the authoritative journal for an
  individual file's encryption/decryption and safe output recovery.

## Required upgrade procedure

1. Never change the Room version without a corresponding migration from every
   supported prior version.
2. Add an explicit `Migration(oldVersion, newVersion)` and preserve existing
   operation and item journal rows.
3. Never use `fallbackToDestructiveMigration()` or delete the database to recover
   from a schema mismatch. Losing the journal can make interrupted output recovery
   unsafe.
4. Add a migration test that starts with the previous exported schema, inserts
   representative operation and item rows, migrates, and verifies that all values,
   enum strings, foreign keys, and indexes remain valid.
5. Run `PRAGMA foreign_key_check` after migration tests and assert that it returns
   no violations.
6. Commit the new exported schema JSON alongside the entity, migration, and test
   changes.
