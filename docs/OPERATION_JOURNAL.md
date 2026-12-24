# Durable operation journal

Vaultix records every multi-file lock/unlock operation in Room before performing file I/O.
The journal is a durable intent log; it is not proof that a filesystem action succeeded.
Recovery must inspect the actual source and destination and cryptographically verify any
candidate output before deciding which state transition is safe.

## Lock sequence

`PENDING -> ENCRYPTING -> OUTPUT_VERIFIED -> SOURCE_DELETE_REQUESTED -> SOURCE_REMOVED -> COMPLETED`

The source must never be deleted before the encrypted output has been reopened and verified.
If source deletion is denied or its result is uncertain, preserve both copies and mark the
operation for retry or recovery.

## Unlock sequence

`PENDING -> DECRYPTING -> RESTORED_OUTPUT_VERIFIED -> ENCRYPTED_SOURCE_DELETE_REQUESTED -> ENCRYPTED_SOURCE_REMOVED -> COMPLETED`

The encrypted source must never be deleted before the restored output has been fully written
and verified. If deletion is denied or uncertain, preserve both copies.

## Persistence rules

- An operation and all of its items are inserted in one Room transaction.
- Each item has its own status; a batch can contain successful and failed items independently.
- State changes use compare-and-set SQL updates so stale workers cannot silently overwrite a
  newer state.
- Only transitions defined by `OperationStateMachine` are legal.
- `RECOVERY_REQUIRED` is terminal in this first slice. A future reconciliation coordinator
  must inspect real files and verify their contents before reopening the state.
- Persist URI strings, not filesystem paths. SAF and MediaStore grants must be revalidated when
  work resumes; a persisted URI does not guarantee that permission still exists.
- Passwords, derived keys, plaintext buffers, and decrypted temporary content must never be
  stored in Room.

This layer defines durable metadata and legal state transitions only. It does not yet execute
encryption, delete files, schedule WorkManager jobs, or claim crash recovery is complete.
