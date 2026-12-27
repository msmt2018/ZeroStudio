# Vertex AI Gemini Provider

This module implements the Google Cloud Vertex AI publisher-model GenerateContent endpoint. It is separate from the Gemini Developer API adapter.

## Endpoint

The default request URL is:

`POST https://{location}-aiplatform.googleapis.com/v1/projects/{project}/locations/{location}/publishers/{publisher}/models/{model}:generateContent`

Streaming uses `streamGenerateContent` and requests SSE with `alt=sse`.

Required `ProviderProfile.protocolOptions`:

- `projectId`
- `location`

Optional values:

- `apiVersion` (default `v1`)
- `publisher` (default `google`)
- `streamQueryParameter` (default `alt`)
- `streamQueryValue` (default `sse`)

Set the endpoint base URL to the Vertex regional host, for example `https://us-central1-aiplatform.googleapis.com`. The configured base URL is honored; the adapter does not silently rewrite the selected region.

## Authentication boundary

The adapter requires an injected `VertexAccessTokenProvider`. The provider supplies a short-lived OAuth 2.0 access token and may implement Application Default Credentials, service-account authorization, workload identity, or user OAuth. This keeps Google private keys and refresh-token handling out of `ProviderProfile` and the HTTP adapter.

The adapter adds `Authorization: Bearer <access token>` and rejects a custom Authorization header. `GoogleAdcVertexAccessTokenProvider` connects the host-JVM `GoogleAdcAccessTokenSource` to Vertex requests with the Cloud Platform scope. `CredentialResolverVertexAccessTokenProvider` remains available for encrypted-vault credentials. The host-only `:ai-agent:provider-vertex-adc` module provides `GoogleAdcVertexAccessTokenProvider` without adding Google Auth Library to this native provider module's dependency graph. `CredentialResolverVertexAccessTokenProvider` can resolve an opaque vault reference through `ProviderCredentialResolver`. It does not accept Gemini Developer API API keys as Vertex credentials. OAuth issuance, refresh and revocation are separate flows; storing an access token does not itself renew it.

## GenerateContent contract

The adapter accepts the native Gemini `contents`, `parts`, system instruction, generation config, safety settings, tools, tool config, cached content, and labels request shape. Gemini candidate, function-call, safety and usage value objects are reused as data contracts; the HTTP endpoint, authentication and streaming transport are implemented independently.

## Streaming

The adapter consumes SSE chunks, emits candidate, text-delta, function-call, usage and completed events, and cancels the underlying OkHttp call when its coroutine is cancelled. It does not execute tools or request user approval; those are Agent runtime responsibilities.

## Scope

This module currently implements Vertex publisher-model `generateContent` and `streamGenerateContent`. It does not yet implement Vertex model discovery, embeddings, tuning, batch prediction, or the Vertex AI Live API.
