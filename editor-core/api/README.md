# ZeroEditor API

`ZeroEditor` is the product-facing Android editor View and directly subclasses
Sora's `CodeEditor`. It does not wrap or delegate to another editor instance.

## Scope

- Product settings and per-instance Material 3 color-scheme mapping.
- Optional Sora `Language` installation supplied by the host.
- Selection-toolbar extension using Sora's native popup component.
- Local hexadecimal color-literal inlay previews.
- URI-aware word selection, font application, and explicit lifecycle cleanup.

## Language integration boundary

This module does not implement or depend on ZeroStudio TextMate or LSP language
adapters. A host may provide any Sora `Language` instance through
`configureLanguage`. EditorConfig values are applied to editor-level settings;
optional language-specific indentation is exposed only through the small
`ZeroEditorConfigurableLanguage` contract.

## Lifecycle

Call `release()` when the View is permanently discarded. This cancels
ZeroEditor-owned coroutine work, unregisters its local color-preview provider,
clears custom selection actions, and then delegates resource release to Sora.
