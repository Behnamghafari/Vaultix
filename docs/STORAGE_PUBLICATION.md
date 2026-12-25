# Storage publication transactions

## MediaStore (Android 10+)

`MediaStorePendingOutputPublisher` implements a staged publication for encrypted VLT1
outputs:

1. Validate the encrypted source, final display name, MIME type, and relative path.
2. Perform a destination-name preflight check.
3. Insert a new MediaStore row with `IS_PENDING=1`.
4. Copy the already encrypted VLT1 bytes into that row and close the output stream.
5. Reopen the exact row URI and authenticate the complete container through
   `StorageOutputVerifier`.
6. Set `IS_PENDING=0` only after successful verification.
7. On any failure before publication, attempt to delete the pending row. The original
   encrypted source is never deleted by this publisher.

A pending row is not exposed to ordinary media consumers before publication. The row
is newly inserted and is never opened in replacement mode for an existing item.
MediaStore does not provide a portable unique constraint on display name plus relative
path; the preflight check rejects existing collisions, but a concurrent creator can still
create a second row with the same name. The publisher must fail closed if the provider
cannot preserve and verify the exact requested name.

The journaled publisher closes the insert-before-journal recovery gap without exposing an
internal filename to the user. The operation-item journal row must exist before
publication begins. The publisher derives a deterministic staging name from that item ID,
inserts the MediaStore row under that name, and persists the exact content URI before
writing bytes. If the process dies between insert and URI persistence, startup recovery
can find the exact staging name and relative path, then verify package ownership and
`IS_PENDING=1` before deletion.

After the URI is durably journaled, the publisher copies and authenticates the complete
encrypted container. It then renames that same URI to the requested user-facing display
name while the row is still pending, verifies the exact name/path, and only then clears
`IS_PENDING`. A crash after URI journaling (including after the rename) is recoverable
through the exact journaled URI. A crash before URI journaling leaves the deterministic
staging name available to orphan recovery. Ambiguous marker matches, failed ownership
checks, failed rename verification, and provider errors all fail closed.

All publishers, URI recorders, and recovery entry points share
`MediaStoreInputPolicy`: names, MIME values, relative paths, and content URIs are
validated consistently before provider or journal access. Relative paths reject traversal,
empty interior segments, control characters, and backslashes. Journaled content URIs
must be bounded, have a content scheme and authority, and contain no user-info, query,
or fragment decoration.

The journaled publisher is a storage primitive; it is not yet connected to the batch
queue or UI. Its recovery path must be integrated into startup reconciliation before
the feature is enabled end-to-end. The publisher accepts an already encrypted temporary
File and does not delete the user's source.

## SAF document providers

There is no universal SAF transaction that guarantees both atomic visibility and
no-replace semantics across every DocumentsProvider. Provider support for rename,
rename collision handling, rollback, and durability differs. `DocumentsContract.renameDocument`
alone is not proof of atomic no-replace publication.

Therefore Vaultix must not silently implement SAF publication as a direct write to the
final document, a copy-overwrite, or an assumed-atomic rename. A future SAF adapter must
be provider-specific and explicitly establish all of these properties:

- Create a staging document in the selected parent without touching an existing target.
- Write and close the complete encrypted container.
- Reopen and authenticate the exact staged URI.
- Publish with a provider operation whose documented behavior is atomic and does not
  replace an existing document.
- Verify the final URI and exact display name after publication.
- If any guarantee is unavailable or a permission is revoked, fail closed and retain the
  original source and any verified encrypted copy.

Until a selected provider can satisfy that contract, SAF output publication remains
unsupported rather than falling back to an unsafe write. SAF read/inspection and VLT1
stream verification remain separate supported capabilities.

## Required integration tests

- MediaStore row remains pending until full VLT1 verification succeeds.
- Failed copy, failed authentication, failed final rename, failed visibility update, and
  provider exceptions attempt pending-row cleanup.
- Existing display-name collision is rejected before row creation.
- Process death before URI journaling leaves only a marker-named pending row that startup
  cleanup can identify without deleting a published row.
- Process death after URI journaling is recoverable by the exact persisted URI, even after
  the pending row has been renamed to its user-facing name.
- Real-device tests cover Android 10 through current supported Android versions.
- SAF adapters are tested per provider for collision races, rename semantics, revocation,
  and process death before being enabled.


## Private working-space preflight

Vaultix checks private app storage before staging a source when the provider reports
its size, and checks free space again before each write for providers with unknown or
changing sizes. Encryption estimates the peak encrypted-container plus verification
plaintext footprint using the VLT1 maximum metadata and record overhead; decryption
checks the authenticated plaintext size before creating its output file. A 64 MiB
reserve is retained for app/database/recovery work. If the check fails, the operation
stops with an explicit insufficient-storage status, removes only its own partial
private temp file, and leaves the selected source unchanged. Free-space checks are
preflight safeguards, not a guarantee against another process consuming storage
concurrently; all write and cleanup errors remain handled.


## SAF source deletion preflight

SAF source deletion is separate from output publication. A source is eligible only when a fresh inspection confirms an exact document URI (not a tree URI or arbitrary content URI), an existing regular file, persisted read and write grants, and the provider's delete capability flag. The app must recheck immediately before calling DocumentsContract.deleteDocument and handle provider rejection, permission revocation, missing documents, and provider failures. Eligibility is not proof of successful deletion. The encrypted output must already have been fully reopened and authenticated before a caller is allowed to request deletion; this preflight/deleter primitive is not yet wired to the operation coordinator, so current encryption continues to preserve the original source.
