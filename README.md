# Vaultix

**Your Files. Your Privacy.**

Vaultix is an offline-first Android application for securely encrypting and decrypting files of any type. The current supported Android baseline is Android 10 (API 29) and newer, because safe output publication relies on MediaStore pending-item transactions.

## Product principles

- Fully offline: no backend, cloud service, analytics, or network permission required.
- Multi-file from day one: batch selection, per-file status, queue, and progress.
- Safety first: never delete the only verified copy of a user's data.
- Independent files: a failure affecting one file must not compromise others.
- Android-native storage access through the Storage Access Framework and MediaStore where appropriate.
- Locked files remain encrypted on shared storage; previews use private memory/cache or authenticated streaming.
- Unlocked files are restored to their original names, extensions, and locations when Android grants the required access.

## Technology direction

- Kotlin and Jetpack Compose
- Android Storage Access Framework / MediaStore
- Room for operation journal and file metadata
- WorkManager or an appropriately scoped foreground execution strategy for long-running work
- Media3 for video playback
- Authenticated chunked encryption using reviewed, maintained cryptographic implementations

## Security and data-integrity rules

1. Never remove an original until the encrypted output is complete and cryptographically verified.
2. Never remove an encrypted source until the restored output is complete and verified.
3. If Android denies a required write/delete permission, preserve the available source and report the exact outcome.
4. Authenticate file metadata and every encrypted chunk; detect truncation, reordering, and tampering.
5. Do not store plaintext passwords or derived encryption keys persistently.
6. Keep an operation journal so interrupted operations can be safely inspected and recovered.

## Initial development sequence

1. Define and document the versioned Vaultix file format.
2. Implement the cryptographic core and extensive automated tests.
3. Implement safe file-storage transactions and crash recovery.
4. Add batch queueing, progress reporting, and operation history.
5. Integrate Android document/media providers.
6. Add secure previews and explicit temporary sharing/opening.
7. Polish the UI and visual identity.

## Android identity

- Application name: Vaultix
- Suggested application ID: `ir.behnamghafari.vaultix`
- UI direction: deep navy, electric blue, and silver; modern safe-and-shield visual language.

The application ID and technical choices remain subject to validation before the first Android release.
