# Editor API

This module contains production, platform-independent editor domain APIs and validated models. It is not a demo/sample module. Public contracts must remain versioned, bounded, and independent from Compose widgets, Sora View hierarchy, and document storage internals.

[Full Editor API development plan](../../docs/Development-Plan/editor/EDITOR_API_COMPREHENSIVE_PLAN.md) · [Editor Core source map](../../docs/Development-Plan/editor/EDITOR_SOURCE_FILE_MAP.md)

## Edit delta and selection boundary semantics

The production EditDeltaTransformer maps offsets from a transaction's pre-edit coordinate space into its post-edit coordinate space. It uses canonical UTF-8 byte offsets, checked arithmetic for replacement-size accumulation, and endpoint affinity for deterministic insertion/replacement mapping. Cursor-set transformation preserves stable cursor IDs, primary identity, selection direction and each endpoint's affinity.

mapRange exposes independent startAffinity and endAffinity. Its defaults (BEFORE_INSERTION for the start and AFTER_INSERTION for the end) include insertions occurring exactly at either selection boundary. Callers may choose the opposite affinities to keep boundary insertions outside the range. This policy applies to coordinate transformation only; the range owner must still validate that mapped offsets are valid scalar boundaries in the resulting document snapshot.

This API is production coordinate-rebasing logic, not a demonstration implementation. The document owner must invoke it with the actual committed transaction delta and publish transformed cursor state only after the transaction succeeds. Storage atomicity, history replay integration and IME behavior remain responsibilities of their owning runtime modules and are not implied by this API alone.
