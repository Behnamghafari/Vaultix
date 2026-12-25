# Cryptographic Dependency Evaluation

Status: selected candidate; device validation is still required before release.

## Argon2id

Candidate: `com.lambdapioneer.argon2kt:argon2kt:1.6.0`

Why this candidate:
- Built specifically for Android/Kotlin and uses the reference Argon2 native implementation through JNI.
- Exposes Argon2id mode (`Argon2Mode.ARGON2_ID`) and Argon2 v1.3.
- Supports direct-allocated ByteBuffers so password material can be wiped deterministically after use.
- MIT licensed and includes library-level tests and a sample Android application.

Integration requirements:
- Initialize the native library off the main thread.
- Use Argon2id v1.3, not Argon2i or Argon2d.
- Pass password bytes and salt using direct ByteBuffers; wipe buffers in finally blocks.
- Use the exact KDF parameters stored in the authenticated VLT1 header.
- Limit concurrent KDF jobs to avoid multiplying the memory cost.
- Validate native ABI coverage and loading on real ARM64 Android devices before release.
- Benchmark memory and latency on the minimum supported device. The VLT1 default is a target, not permission to crash low-memory devices; any parameter change requires a format/version decision.

Official project documentation: https://github.com/lambdapioneer/argon2kt

## AES-256-GCM

Use the Android/JVM JCA implementation with `AES/GCM/NoPadding` and a 128-bit authentication tag. Do not register or replace global security providers. Verify provider availability and streaming behavior on the minimum supported Android API.

## Release gate

The dependency is not considered production-validated until:
1. Argon2id RFC test vectors pass through the selected library.
2. The derived key is stable across supported Android ABIs and app versions.
3. Native loading and memory behavior pass on the actual target devices.
4. VLT1 round-trip and tamper tests pass.
5. Dependency license and transitive artifacts are reviewed for the release build.
