# Android Credential Vault

This Android library provides the production storage backend for `:ai-agent:credential`.

- AES-256 key material is generated and retained by Android Keystore.
- Credentials are encrypted with AES/GCM/NoPadding and a fresh 96-bit nonce per write.
- Credential UUID is authenticated as GCM additional authenticated data.
- Ciphertext is stored in the app's `noBackupFilesDir`, excluded from Android backup.
- AtomicFile protects writes against process interruption.
- Metadata and secret values are encrypted together; filenames contain only random UUIDs.
- `AndroidCredentialVault.create(context)` creates the encrypted store.

The key alias is stable across app launches. Deleting the key makes existing encrypted credentials unreadable; key rotation therefore requires an explicit migration flow and must not be performed as a routine cleanup.

This module does not implement Google OAuth consent, ADC discovery, service-account JSON parsing, or token refresh. Those credential issuers should be separate, permission-scoped providers that write short-lived tokens into the vault.
