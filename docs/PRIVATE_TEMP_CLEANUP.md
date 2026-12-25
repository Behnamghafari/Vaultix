# Private temporary-file cleanup

Vaultix uses app-private temporary folders for source staging, encrypted staging,
verification plaintext, and restored plaintext. A process kill or device shutdown can
interrupt normal handle cleanup and leave one of these files behind.

At app startup, `PrivateTempRecovery` scans only these direct child folders beneath
`filesDir/vaultix/`:

- `source-staging/`: `vaultix-source-<UUID>.tmp`
- `encrypted-staging/`: `vaultix-<UUID>.vltx.tmp`
- `verification/`: `vaultix-<UUID>.tmp`
- `restored-staging/`: `vaultix-<UUID>.tmp`

Only regular files matching the exact Vaultix-generated naming patterns and older
than one hour are eligible. The cleaner does not recurse, follow symbolic links, inspect
other folders, or delete user-selected source files or published MediaStore documents.
The age threshold avoids racing an active operation.

The cleanup report distinguishes deleted files from files or directories that could not
be inspected or removed. A failed cleanup is surfaced in the startup recovery notice;
it is not silently described as complete.

Deletion removes the app-private directory entry but is not a guaranteed physical
overwrite on flash storage. Vaultix therefore keeps plaintext staging private, minimizes
its lifetime, and cleans stale leftovers on the next launch.
