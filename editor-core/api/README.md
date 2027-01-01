# ZeroEditor API

`ZeroEditor` is the product-facing Android editor View and directly subclasses
Sora's `CodeEditor`. It does not wrap or delegate to another editor instance.

## Scope

- Product settings and per-instance Material 3 color-scheme mapping.
- Native Sora editing capabilities remain available through inheritance:
  text editing, cursor and selection, undo/redo, search, formatting,
  completion, snippets, bracket matching, indentation, folding, diagnostics,
  inlay hints, minimap, soft wrapping, scrolling and rendering controls.
- ZeroEditor settings expose common Sora rendering and interaction controls,
  including ligatures, font features, current-line/block highlighting,
  bracket-pair highlighting, sticky selection, scrollbar visibility,
  line-number panel, cursor blink timing and viewport extra space.
- Optional Sora `Language` installation supplied by the host.
- Selection-toolbar extension using Sora's native popup component.
- Local CSS-style hexadecimal color-literal inlay previews, with bounded
  document scanning and correct RGBA-to-ARGB conversion.
- Asynchronous, bounded-cache font loading from application assets or local
  files, plus URI-aware word selection and explicit lifecycle cleanup.
- Editor-local line duplication/deletion, indentation, selected-line sorting,
  one-based go-to-line navigation and selected-text transforms through Sora
  Content so undo history and document listeners remain integrated.
- A search/replace facade over Sora's asynchronous EditorSearcher, including
  case-insensitive, whole-word, regular-expression, next/previous and replacement APIs.

## Language integration boundary

This module does not implement or depend on ZeroStudio TextMate or LSP language
adapters. A host may provide any Sora `Language` instance through
`configureLanguage`. EditorConfig values are applied to editor-level settings;
optional language-specific indentation is exposed only through the small
`ZeroEditorConfigurableLanguage` contract.

## Responsibility boundary

`ZeroEditor` owns the editor View and editor-local interaction behavior.
Project-wide file operations, document persistence, command palette,
application-wide keybinding dispatch, Git actions, terminal/runner actions,
extension marketplace and AI workflows belong to their respective IDE
application/service layers. They may target a `ZeroEditor` instance through
stable editor commands or action contracts; they should not become View-owned
global services.

## Lifecycle

Call `release()` when the View is permanently discarded. This cancels
ZeroEditor-owned coroutine work, unregisters its local color-preview provider,
clears custom selection actions, and then delegates resource release to Sora.
Font cache entries are process-wide and bounded; they do not retain editor
instances or Views. Search and editing facades are lazy per-editor helpers; the
search worker is stopped during release.


## Markdown, snippets and line editing

- `ZeroEditor.markdownEditing` enables Markdown continuation for nested unordered/ordered lists, task lists and nested blockquotes (including lists inside blockquotes). It posts edits after Sora's content-change dispatch, and its subscription is closed by `ZeroEditor.release()`.
- `ZeroEditor.snippets` delegates placeholder tracking and tab-stop navigation to Sora's native `SnippetController`. It can replace the current selection before inserting a `CodeSnippet`.
- `ZeroEditor.lineActions` provides line splitting and joining through Sora `Content` mutations.
- `ZeroEditor.editingActions` retains duplicate/delete/indent/unindent and selected-text transformations.

These APIs do not introduce a TextMate or LSP dependency. Language-specific behavior remains injectable through Sora's generic `Language` contract.


## Intelligent editing

- `ZeroEditor.intelligentFeatures` owns editor-scoped intelligent features and closes registered features during `release()`.
- HTML/XML opening-tag completion is enabled by default through `ZeroEditor.htmlTagAutoCloser`. It handles a newly typed `>` after a bounded, simple opening tag; closing tags, declarations, self-closing tags and standard HTML void elements are ignored.
- Markdown list continuation is registered as a built-in feature and can be enabled or disabled through `ZeroEditor.markdownEditing.isEnabled`.
- The registry supports explicit feature registration and unregistration. Each feature owns and releases its event subscriptions.
- `ZeroEditor.lineActions` additionally supports moving the current line up or down. It declines to move a multi-line selection.

## Editor-local commands and shortcuts

- `ZeroEditor.commandRegistry` provides editor-instance command registration, invocation, availability checks, keybinding conflict rejection and deterministic cleanup.
- `ZeroEditorKeyBinding` represents an exact key chord. The host controls Android key-event routing and may call `dispatchKey` only after reserving Sora-native editing shortcuts.
- The registry does not install a key listener, override `CodeEditor.onKeyDown`, persist shortcuts or own application-wide commands. It is closed by `ZeroEditor.release()`.
