# Startup recovery planner and executors

The recovery planner remains a pure, read-only decision layer. It combines durable Room
state with fresh storage evidence and returns a conservative action. It does not itself
open, write, rename, delete, or decrypt files.

## Required evidence

For each journal item, a storage adapter must inspect the exact persisted source and output
URIs and report:
- whether the source currently exists;
- whether the output currently exists;
- whether the exact output has been reopened and fully cryptographically verified.

A file's existence, filename, size, timestamp, or URI is never sufficient proof of integrity.
For locked outputs, verification means parsing the VLT header and authenticating all metadata,
records, final record, and EOF. For restored outputs, verification must compare the complete
restored content against authenticated source metadata and expected digest.

## Implemented startup recovery scope

The app currently executes a deliberately narrow recovery path for interrupted LOCK and
UNLOCK operations whose single item has an exact journaled MediaStore output URI:

- ENCRYPTING + PROCESSING and DECRYPTING + PROCESSING;
- RECOVERY_REQUIRED operation + RECOVERY_REQUIRED item;
- exact pending output inspection with four outcomes: owned pending, missing,
  visible/unowned, and unknown;
- deletion only after the provider confirms that the exact URI is pending and owned;
- an already-missing exact URI may be reconciled as absent;
- visible, unowned, or unknown outputs are preserved and remain blocked for review;
- Room clears the exact URI and changes operation/item retry states in one transaction,
  guarded by operation type, both statuses, item ownership, and exact URI equality.

This is not yet a general recovery engine. Operations with multiple items, missing journal
URIs, SAF outputs, source deletion checkpoints, verified-but-visible outputs, or any
ambiguous state are not automatically resumed. They must remain conservative until a
specific recovery rule and tests exist.

## Safety decisions

- Retry encryption/decryption only if the original source still exists and no output from the
  failed attempt remains. Current startup cleanup only establishes safe removal/absence for
  its exact pending MediaStore output; it does not yet revalidate the source or resume work.
- If an output exists but has not been cryptographically verified, do not delete either file
  and require explicit recovery handling.
- Retry a deletion only if the output is still present and verified.
- If the journal says deletion was requested and the source is now absent while the output
  remains verified, reconciliation may advance the journal to the corresponding removed state.
- Complete an operation only when the required verified output and source-deletion policy are
  both satisfied.
- Any contradictory or ambiguous evidence maps to RECOVERY_REQUIRED.
- Completed operations are never replayed.

## Remaining execution protocol

1. Read an incomplete operation and all of its items from Room.
2. Revalidate persisted SAF URI permissions and inspect both source and output locations.
3. Reopen candidate outputs and verify them fully; never trust cached flags.
4. Ask the pure planner for a decision.
5. Persist the exact next checkpoint with a compare-and-set update. When reconciliation
   discovers skipped checkpoints, persist legal transitions in order.
6. Perform only the returned idempotent action through the storage transaction coordinator.
7. Reinspect actual files and persist the resulting state.
8. Keep both copies whenever permission, verification, or deletion outcome is uncertain.

## Test coverage

The recovery orchestration has unit tests with fake journals and storage gateways. Room
recovery transactions are additionally exercised against an in-memory Room database under
Robolectric, including exact-URI mismatch and invalid-state cases. These tests validate
transactional journal behavior; they do not simulate Android process death or real MediaStore
provider behavior. Those still require instrumentation/device tests.
