# Safe batch recovery

Vaultix persists batch metadata and document access references so an interrupted batch can be inspected after the app restarts. Passwords and derived keys are never persisted.

## Resume a paused batch

A batch marked `PAUSED_NEEDS_PASSWORD` can be resumed only when every remaining item is `QUEUED` and every queued item still has its original persisted Android read grant. Completed items are skipped. The user must enter the password again; the app never saves it.

## Restore document access

If an item is marked `NEEDS_PERMISSION`, use **RESELECT THE SAME FILE** and choose the exact original document in Android's document picker. A different URI cannot replace the saved source. If Android cannot persist the read grant, the item remains blocked.

## Items requiring manual review

An item marked `NEEDS_REVIEW` is not replayed automatically. Its operation journal contains partial or ambiguous progress, or does not match the saved queue identity. Review the corresponding operation in history and verify any output before starting a new operation manually.

Items marked `FAILED` are also not silently retried by resume. A new user-initiated operation should be started only after checking whether a valid output already exists.

## Safety guarantees

- The batch queue stores no password or encryption key.
- Completed items are not processed again when a safe paused batch resumes.
- Journaled or ambiguous work is not automatically replayed.
- Regranting access never changes the original source URI.
- Recovery does not delete a visible or unverified user file.
