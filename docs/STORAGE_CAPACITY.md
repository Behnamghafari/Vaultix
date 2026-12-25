# Storage capacity checks

Vaultix estimates peak private-storage usage before VLT1 encryption. The estimate includes the encrypted container upper bound and the plaintext verification copy. Both destination directories are checked independently against that combined peak requirement and the configured free-space reserve.

The independent checks are intentionally conservative when both directories share a filesystem. They avoid treating filesystem name/type strings as a reliable mount identity, which could undercount required capacity when separate mounts happen to expose identical labels.

Decryption checks the authenticated metadata size against the private destination before writing plaintext. Source staging checks reported size up front when available and checks free space again before each streamed write when provider size is unknown.

Free-space checks are advisory rather than reservations: Android or another process may consume storage after a check. Every write path must still handle I/O failure and remove its own incomplete private temporary output. User-selected source files and already-published outputs are never removed by capacity handling.
