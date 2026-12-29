# Vertex AI ADC Bridge

Host-JVM-only adapter that connects `:ai-agent:credential-google` ADC credentials to the `:ai-agent:provider-vertex` access-token SPI.

Use `GoogleAdcVertexAccessTokenProvider` for local developer tooling, server processes and supported workload identity environments. It requests the Cloud Platform scope by default and rejects non-Vertex provider profiles.

This module must not be added to Android application dependency graphs. Android authorization belongs to Google's Android authorization APIs; the native Vertex transport module remains independent of the Google Auth Library.
