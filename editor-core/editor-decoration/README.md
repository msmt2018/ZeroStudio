# Editor Decoration

Versioned, range-based visual decorations for editor presentation.

## Responsibilities

- Model visual overlays anchored to document-global ranges.
- Support independent decoration layers such as diagnostics, search matches, diff ranges, bracket matches, inline annotations and external tool markers.
- Carry style identifiers, severity, priority, stickiness/affinity and source document version.
- Map decorations through edits or invalidate stale ranges deterministically.
- Provide viewport-filterable decoration batches for rendering.

## Boundaries

- Decorations do not own document text or mutate the document.
- Keep ranges in 64-bit document coordinates; convert to visual coordinates in the layout/rendering boundary.
- Avoid per-character objects and unbounded whole-document presentation caches.
- Android Canvas/View drawing and Compose drawing remain presentation adapters.
