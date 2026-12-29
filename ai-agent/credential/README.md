# Credential Vault Core

The JVM module provides the platform-neutral credential contract and AES-GCM vault.

## Contracts

- `CredentialId`: random UUID reference; never contains secret material.
- `CredentialStore`: create/update, read, list metadata and delete operations.
- `CredentialBlobBackend`: persistence boundary for encrypted blobs.
- `CredentialKeyProvider`: platform key-management boundary.
- `CredentialStoreProviderResolver`: adapts static secrets to the existing ProviderCredentialResolver contract.\n- `RefreshingCredentialResolver`: single-flight OAuth refresh coordinator with an in-memory access-token cache and refresh-token rotation persistence.

## Encryption format

Each credential is independently encrypted with AES/GCM/NoPadding, a fresh 96-bit nonce, a 128-bit authentication tag and the UUID as authenticated additional data. Format version, nonce and ciphertext are stored in a binary envelope. Labels, kind, timestamps, expiry and secret are all inside the ciphertext; backend filenames/keys expose only the random UUID.

The vault serializes operations with a coroutine Mutex, performs persistence and crypto on Dispatchers.IO, rejects expired credentials, bounds decoded payload sizes and clears mutable plaintext/ciphertext buffers where possible.

## Platform integration

Use `:ai-agent:credential-android` on Android. It supplies an Android Keystore AES-256 key provider and an AtomicFile-backed encrypted blob backend in `noBackupFilesDir`.

## Security limitations

The ProviderCredentialResolver contract returns an immutable String, so a resolved provider secret cannot be reliably zeroized after conversion. Keep the resolution scope narrow and never log, cache, serialize or expose the returned value. The vault's String-based write/read contract also cannot guarantee zeroization of all JVM copies. A future byte-oriented provider transport can reduce that exposure.

Key deletion permanently makes existing ciphertext unreadable. Key rotation must use an explicit re-encryption migration and must not silently regenerate a missing key when ciphertext already exists.
