# Google OAuth and ADC Credentials

This is a host-JVM integration module. It is deliberately separate from the Android Keystore vault.

## Google OAuth

`GoogleOAuthTokenClient` implements `OAuthTokenRefresher` and supports:

- Google OAuth 2.0 authorization-code exchange with PKCE S256.
- Authorization URL creation with state, requested scopes and offline access.
- Refresh-token grant and optional refresh-token rotation.
- Token revocation through Google's OAuth revocation endpoint.
- `GoogleOAuthCredentialManager` to persist only the returned refresh token in the encrypted vault, expose a `ProviderCredentialResolver`, and revoke before deleting the stored credential.
- Bounded HTTP calls and redacted OAuth failures.

Use `GoogleOAuthCredentialManager.persistAuthorizationResult()` to persist only the refresh token using `:ai-agent:credential`; then inject its `providerCredentialResolver()` into the provider transport. `revokeAndDelete()` revokes remotely before deleting the encrypted record. Do not persist access tokens as durable credentials.

A confidential client secret must only be configured in a trusted backend. Installed/native application client IDs are public identifiers; do not pretend an embedded client secret is confidential.

## Application Default Credentials

`GoogleAdcAccessTokenSource` delegates ADC discovery and credential refresh to Google Auth Library for Java 1.61.0. It supports the library's environment-dependent ADC chain, including local gcloud ADC, configured credential files, attached service accounts and supported external-account/workload-identity configurations.

ADC is for host/workload identity. It is not an Android application login mechanism and must not be assumed to exist on the Android device.

## Android security boundary

Google's Android authorization guidance recommends sending the authorization code to a backend and retaining long-lived refresh tokens server-side. The Android app should use Google's supported Android authorization APIs, request only required scopes, and avoid embedding confidential client secrets or keeping long-lived refresh tokens on-device.

Service-account private keys must not be bundled in the APK. Prefer attached workload identity or Workload Identity Federation over downloaded long-lived keys.
