# Startup recovery planner

The recovery planner is deliberately read-only. It combines the durable Room status with
fresh evidence from the storage adapter and returns one conservative action. It does not
open, write, rename, delete, or decrypt files itself.

## Required evidence

For each journal item, the future storage adapter must inspect the exact persisted source and
output URIs and report:
- whether the source currently exists;
- whether the output currently exists;
- whether the exact output has been reopened and fully cryptographically verified.

A file's existence, filename, size, timestamp, or URI is never sufficient proof of integrity.
For locked outputs, verification means parsing the VLT header and authenticating all metadata,
records, final record, and EOF. For restored outputs, verification must compare the complete
restored content against authenticated source metadata and expected digest.

## Safety decisions

- Retry encryption/decryption only if the original source still exists and no output has
  been published. If a failed-stage journal unexpectedly has an output, require recovery
  rather than guessing whether the output belongs to the failed attempt.
- If an output exists but has not been cryptographically verified, do not delete either file
  and require manual/explicit recovery handling.
- Retry a deletion only if the output is still present and verified.
- If the journal says deletion was requested and the source is now absent while the output
  remains verified, reconciliation may advance the journal to the corresponding removed state.
- Complete an operation only when the source is absent and the verified output remains present.
- Any contradictory or ambiguous evidence maps to `RECOVERY_REQUIRED`.
- Completed operations are never replayed.

## Execution protocol still to implement

1. Read an incomplete operation and its items from Room.
2. Revalidate persisted SAF URI permissions and inspect both locations.
3. For any candidate output, reopen and verify it fully; do not trust cached flags.
4. Ask this planner for a decision.
5. Persist the exact next checkpoint with a compare-and-set update. When a running crypto
   stage discovers a verified output, persist its verified checkpoint before requesting deletion.
   If reconciliation discovers that a source is already absent at an earlier checkpoint, persist
   any skipped journal checkpoints in legal order using compare-and-set; do not bypass the state machine.
6. Perform only the returned idempotent action through the storage transaction coordinator.
7. Reinspect actual files and persist the resulting state.
8. Keep both copies whenever permission, verification, or deletion outcome is uncertain.

This commit adds the pure decision layer and unit tests only. It does not yet claim automatic
startup recovery or perform destructive file operations.
