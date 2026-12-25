# Vaultix v1 Security and Conformance Test Plan

These tests are release blockers for the cryptographic core. Unit tests must run without Android UI or storage permissions.

## Format and parser
- Exact fixed-header length, magic, version, IDs, and byte order.
- Truncated header, metadata length, metadata ciphertext, record header, ciphertext, tag, and final record.
- Oversized metadata, chunk sizes, KDF parameters, lengths, and arithmetic-overflow attempts.
- Unknown versions/algorithm IDs and invalid flags.
- Extra trailing bytes after final record.
- Empty file, one-byte file, exact chunk, chunk+1, and multi-chunk files.

## Cryptographic correctness
- Deterministic test vectors for Argon2id parameters and derived key.
- Deterministic test vectors for nonce and AAD construction, including big-endian payload indices and the reserved metadata nonce.
- Reject every negative payload record index; only the all-ones 32-bit value is reserved for metadata.
- Enforce plaintext chunk bounds before encryption and ciphertext-plus-tag bounds before decryption.
- Correct password decrypts byte-for-byte.
- Wrong password fails authentication.
- Single-bit mutation in fixed header, metadata ciphertext, every payload region, record header, and tag fails.
- Reordered, duplicated, missing, or repeated-index records fail.
- Truncation before and after the final record fails.
- Appended bytes after the final record fail.
- Two encryptions of identical input with the same password produce different salts, nonce prefixes, and ciphertext.
- Metadata tampering and unsafe display names are rejected.

## Streaming and resource behavior
- Large synthetic files are processed with bounded memory.
- Cancellation closes streams and leaves source intact.
- Read/write errors and disk-full simulation leave source intact and remove only unverified temporary output.
- Progress is monotonic and does not report completion before final verification.
- Repeated operations do not leak file descriptors or temporary files.

## Storage transaction safety
- Source deletion is never requested before encrypted output verification.
- Encrypted source deletion is never requested before restored output verification.
- Permission denial preserves the source and reports cleanup failure.
- Process-death simulation at every journal transition preserves at least one verified copy.
- Reconciliation handles source-only, output-only, both-present, missing-both, and mismatched-output states conservatively.

## Android integration
- SAF source deletion requires a fresh exact-document inspection, persisted read/write grants, a regular-file MIME classification, and provider delete support.
- SAF deletion rejection, permission revocation, provider failure, and missing-source races preserve the verified encrypted output and report cleanup as incomplete.
- Never treat a write grant alone as proof that a document can be deleted.
- SAF providers with and without rename/delete support.
- Persistable URI permission revoked before and during an operation.
- MediaStore item deletion consent flow.
- Scoped-storage behavior across supported Android API levels.
- No plaintext temporary file is created in shared storage.
- No INTERNET permission or network dependency is introduced.

## Release gate
No destructive file operation may be enabled until all cryptographic tests and storage transaction tests pass on real Android devices.


## Streaming digest and zero-progress providers

All SHA-256 file verification uses the shared VLT1 streaming digest helper. It handles
providers that return zero from a non-empty bulk read by falling back to a single-byte
read, counts the exact bytes hashed, propagates I/O failures instead of accepting a
partial digest, and wipes its reusable buffer on every exit path. Callers must wipe the
returned digest bytes after comparison. Tests cover zero-progress reads, empty inputs,
exact byte counts, invalid buffer sizes, and provider I/O failures.
