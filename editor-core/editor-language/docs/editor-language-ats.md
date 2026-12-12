# editor-language-ats

Windbell TSH / ATS integration for ZeroStudio's editor language pipeline.

## Responsibility

This module is the editor-facing adapter for the Android Windbell Tree-sitter TSH engine. It owns the integration boundary for:

- TSH profile discovery and loading for a selected language.
- ATS AST-selector and embedded Tree-sitter Query highlight execution.
- Optional, independently configured Oniguruma Regex rules.
- Normalization of Tree-sitter and Regex results into versioned document-range captures.
- TSH semantic-style and color-scheme resolution for editor presentation.
- Capture invalidation, cancellation and reuse keyed by document, grammar, profile and source versions.
- Adapting bounded document windows and viewport requests to the TSH runtime.
- Converting captures into editor-language highlight results without owning final pixel rendering.

## Explicit boundaries

| Module | Owns |
| --- | --- |
| `editor-language` | Language identity, capabilities, profile selection contracts and editor-facing language abstractions |
| `editor-treesitter` | Tree-sitter runtime, grammar loading, parser lifecycle, syntax trees and native query primitives |
| `editor-language-ats` | Windbell TSH profile/compiler/runtime integration, ATS + optional Regex capture orchestration and style adaptation |
| `editor-analysis` | Diagnostics, symbols, references and semantic analysis orchestration |
| `editor-rendering` | Visible-range rendering and supported text paint properties |

ATS is not a replacement for the Tree-sitter parser. It evaluates language highlighting rules against parser output. Regex remains an optional independent text-matching backend; it must not be folded into the ATS selector or Tree-sitter Query executor.

The module must not own the canonical document buffer, Piece Tree, page cache, editor View, Canvas renderer, LSP transport or project-wide language server lifecycle.

## Large-document requirements

- Consume stable document snapshots and bounded text-window readers; never request a hidden full-file String or ByteArray.
- Use the TSH runtime's documented UTF-16LE byte coordinate contract explicitly. Convert to/from editor document coordinates at one boundary and reject odd byte offsets or lengths.
- Preserve global document ranges across page boundaries. A page is not an independent syntax document.
- Carry document/profile/grammar versions with asynchronous captures and reject stale results.
- Cancel superseded parse/capture work and bound retained syntax/capture caches.
- Do not assume every Regex expression is safe for fixed-window execution. Respect the engine's streaming-safety analysis and conservative fallback behavior.
- Keep theme/scheme changes in the presentation path; do not reparse the document when only colors change.

## Dependency policy

This module is initially an Android Library scaffold. Dependency edges and runtime sources are intentionally deferred until the public contracts in `editor-language` and `editor-treesitter` are stable and the Windbell TSH source/API migration is audited.

The intended integration is with the published `io.github.msmt2018:android-tree-sitter` artifact (which contains the TSH engine) and the selected Grammar artifacts from Android-Windbell-TreeSitter. Do not add a second Tree-sitter JNI binding. Keep Regex support optional and avoid making the Regex native backend mandatory for ATS-only profiles.

## Source and behavior references

- [Android Windbell Tree-sitter](https://github.com/msmt2018/Android-Windbell-TreeSitter)
- [Windbell TSH configuration and engine documentation](https://github.com/msmt2018/Android-Windbell-TreeSitter/blob/main/README_CN.md)
- [TSH DSL v2 specification](https://github.com/msmt2018/Android-Windbell-TreeSitter/blob/main/docs/TSH_DSL_V2_SPEC.md)

This scaffold does not claim that TSH has already been migrated into ZeroStudio or wired into the active editor UI.
