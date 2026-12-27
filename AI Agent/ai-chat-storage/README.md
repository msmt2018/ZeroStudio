# AI Chat Storage

Defines the coroutine-based ChatRepository contract and a mutex-protected in-memory implementation for deterministic tests and previews. Supports observable conversation/message snapshots, message upsert, incremental assistant text persistence, cursor paging, attachment metadata and text search.

The in-memory implementation is process-local, not production persistence. The Android Room adapter is a separate follow-up so Android database/runtime dependencies do not leak into the pure Kotlin/JVM chat domain. Streaming deltas should be persisted in bounded batches by the runtime; process recovery must finalize unfinished assistant messages as INTERRUPTED.
