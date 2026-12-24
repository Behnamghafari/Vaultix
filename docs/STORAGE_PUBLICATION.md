# Storage publication transactions

## MediaStore (Android 10+)

`MediaStorePendingOutputPublisher` implements a staged publication for encrypted VLT1
outputs:

1. Validate the source, display name, MIME type, and relative path.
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
create a second row with the same name. This is a naming ambiguity, not replacement of
the existing row. A future coordinator must surface that limitation.

The publisher is currently a storage primitive; it is not yet connected to the batch
queue or UI. The journaled publisher persists the exact URI after row insertion, but a
process can still die between insertion and that journal write.

To make that narrow gap recoverable, a coordinator must create the operation-item journal
row before insertion and use
`MediaStoreRecoveryMarker.forOperationItem(itemId)` as the pending row's exact
`DISPLAY_NAME`. Startup recovery may then call
`PendingMediaStoreRecovery.cleanupUnjournaledPendingOutput(itemId, relativePath)`
only for a journal item whose `outputUri` is still null. The Android gateway searches
the exact marker and relative path and returns a candidate only when
`IS_PENDING=1` and `OWNER_PACKAGE_NAME` matches this application. Recovery rechecks
the exact URI's pending ownership before attempting deletion. It never searches by a
user-facing filename. The coordinator integration that guarantees every MediaStore
insert uses this marker is still pending; until that is wired and tested end-to-end,
orphan recovery is a tested primitive, not a complete crash-recovery guarantee.

The publisher accepts an already encrypted temporary File and does not delete the
user's source.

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
- If any guarantee is unavailable or a permission is revoked, fail closed and retain
  the original source and any verified encrypted copy.

Until a selected provider can satisfy that contract, SAF output publication remains
unsupported rather than falling back to an unsafe write. SAF read/inspection and VLT1
stream verification remain separate supported capabilities.

## Required integration tests

- MediaStore row remains pending until full VLT1 verification succeeds.
- Failed copy, failed authentication, failed visibility update, and provider exceptions
  attempt pending-row cleanup.
- Existing display-name collision is rejected before row creation.
- Process death leaves only a pending row, which startup cleanup can identify without
  deleting a published row.
- Real-device tests cover Android 10 through current supported Android versions.
- SAF adapters are tested per provider for collision races, rename semantics, revocation,
  and process death before being enabled.
