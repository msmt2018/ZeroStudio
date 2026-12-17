# ZeroStudio Keyboard Shortcuts

This is an independent keyboard infrastructure layer. It does not depend on Actions, ActionId, ActionRegistry, Compose execution handlers, or feature modules.

## Gradle modules

| Module | Responsibility |
|---|---|
| :core:shortcuts:core | Platform-neutral shortcut contracts, scopes, registry, chord resolver, conflict audit, keymap profiles, JSON codec and persistence contract |
| :core:shortcuts:android | Android KeyEvent mapping, USB HID physical-key layout and Preferences DataStore persistence |
| :core:shortcuts:desktop | AWT/Swing KeyEvent adapter for desktop JVM hosts |
| :core:shortcuts:compose | Generic Compose key-sequence handler, contextual Keymap HUD and ShortcutRecorder |

## Core model

- ShortcutCommandId is the stable command identity. A feature can map its own action id to this value without making the shortcut module depend on the feature.
- ShortcutKey is a logical key. ShortcutKeyLocation preserves left/right/numpad distinctions where the platform exposes them.
- PhysicalKeyCode stores USB HID page and usage; PhysicalKeyboardLayout resolves physical positions into logical keys. KeyboardLayoutProfile supports custom physical key, left/right modifier and virtual text translation tables, with a revisioned KeyboardLayoutRegistry.
- VirtualKeyboardMapper translates logical and text/IME-originated keys into ShortcutStroke values; ShortcutInputEvent records whether input came from hardware, virtual, accessibility or programmatic sources. StandardVirtualKeyboardMapper covers common ASCII keys.
- KeyboardLayoutProfileJsonCodec and KeyboardLayoutProfileStore persist custom physical/virtual layouts and the active layout id; Android provides a DataStore adapter.
- ShortcutScope models Global, Application, Project, Editor, Dialog and Component ownership. Ancestor bindings are visible in descendant scopes; sibling scopes remain isolated.
- ShortcutRegistry publishes immutable snapshots and rejects exact collisions atomically. Successful registrations include non-fatal prefix-shadow warnings; auditConflicts() reports the current full audit. Registration handles are idempotent and generation-safe.
- ShortcutSequenceResolver supports up to four strokes and deferred exact-match fallback when a shorter binding shares a prefix with a chord.
- ShortcutConflictDetector reports both exact collisions and prefix shadowing across overlapping scopes.

## Keymap profiles

KeymapProfiles supplies Default, VS Code and Vim presets. A custom KeymapProfile can inherit another profile and override command bindings. An empty shortcut list is an explicit unbind. KeymapProfileResolver resolves inheritance and rejects missing parents and cycles.

KeymapProfileJsonCodec exports and imports schema-versioned JSON. The KeymapProfileStore interface is the persistence boundary. InMemoryKeymapProfileStore is intended for tests/previews; Android hosts can use DataStoreKeymapProfileStore with an application-owned Preferences DataStore.

## Compose components

- ShortcutSequenceHandler emits generic ShortcutCommandId values and never invokes feature code.
- ShortcutKeymapHudHost displays the currently applicable bindings in a two-column translucent bottom panel while Ctrl/Cmd is held, groups by host-provided category, and accepts a bindingFilter for disabled/unavailable commands; ShortcutBadge is the reusable feature-neutral shortcut pill.
- ShortcutRecorder captures one-to-four-stroke hardware shortcuts; Enter can be recorded as a key and the Apply button commits the sequence.

## Actions integration

Actions depends on shortcuts-core and shortcuts-compose. ActionCommandPaletteShortcut is an Actions-owned adapter that registers the palette command id. ActionShortcutHandler adapts generic ShortcutCommandId values back to ActionId at the Actions boundary. No Action-specific source is moved into this module.
