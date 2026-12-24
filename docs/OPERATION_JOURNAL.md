# Durable operation journal

Vaultix records every multi-file lock/unlock operation in Room before performing file I/O.
The journal is a durable intent log; it is not proof that a filesystem action succeeded.
Recovery must inspect the actual source and destination and cryptographically verify any
candidate output before deciding which state transition is safe.

## Lock sequence

`PENDING -> ENCRYPTING -> OUTPUT_VERIFIED -> SOURCE_DELETE_REQUESTED -> SOURCE_REMOVED -> COMPLETED`

The source must never be deleted before the encrypted output has been reopened and verified.
An encryption failure can retry encryption. A known source-delete failure can retry only the
delete step, and only after checking that the verified encrypted output still exists. If the
result of deletion is uncertain, use `RECOVERY_REQUIRED`; never blindly encrypt or delete again.

## Unlock sequence

`PENDING -> DECRYPTING -> RESTORED_OUTPUT_VERIFIED -> ENCRYPTED_SOURCE_DELETE_REQUESTED -> ENCRYPTED_SOURCE_REMOVED -> COMPLETED`

The encrypted source must never be deleted before the restored output has been fully written
and verified. A decryption failure can retry decryption. A known encrypted-source-delete
failure can retry only that delete step, after checking that the restored output remains valid.
If deletion is uncertain, use `RECOVERY_REQUIRED`.

## Persistence rules

- An operation and all of its items are inserted in one Room transaction.
- Every item references its parent operation with a cascading foreign key.
- Each item has its own status; a batch can contain successful and failed items independently.
- State changes use compare-and-set SQL updates so stale workers cannot silently overwrite a
  newer state.
- Retry states are stage-specific. A failed delete must never restart encryption/decryption.
- `RECOVERY_REQUIRED` is terminal in this first slice. A future reconciliation coordinator
  must inspect real files and verify their contents before reopening the state.
- Persist URI strings, not filesystem paths. SAF and MediaStore grants must be revalidated when
  work resumes; a persisted URI does not guarantee that permission still exists.
- Passwords, derived keys, plaintext buffers, and decrypted temporary content must never be
  stored in Room.

This layer defines durable metadata and legal state transitions only. It does not yet execute
encryption, delete files, schedule WorkManager jobs, or claim crash recovery is complete.
