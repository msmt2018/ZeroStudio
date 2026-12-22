# ZeroStudio PSI Replacement Runtime Architecture

## 1. Purpose

This subsystem implements PSI-like structural and semantic services inside ZeroStudio. IntelliJ source is a behavioral/API reference only. The runtime is not an IntelliJ Platform fork and must not require IDEA jars, plugins, extension containers, services, read actions, VFS, or PSI implementation classes.

## 2. Source-set layout

```text
editor-core/editor-language/
  src/main/java/
    com/intellij/psi/                 # compatibility surface, independently authored
    com/intellij/openapi/util/        # only locally-owned value types needed by that surface
    com/zerostudio/idea/editor/language/psi/
      runtime/                        # project context, registries, lifecycle, schedulers
      document/                       # Document snapshot/edit adapters
      files/                          # file identity and provider implementation
      navigation/                     # navigation dispatch
      diagnostics/                    # parse/inspection diagnostics
      storage/                        # persistent property storage
  src/test/java/
    com/zerostudio/idea/editor/language/psi/
```

Existing Kotlin implementation remains under `src/main/kotlin/com/zerostudio`; Java compatibility classes compile in the normal Java source set. No source is added to `reference/`.

## 3. Core ownership

| Concern | Owner |
|---|---|
| Text, edit transactions, document identity/version, snapshots | `:editor-core:editor-api` + document engine |
| File identity, SAF access, NIO access, metadata | ZeroStudio file access abstraction |
| AST/PSI generation and invalidation | editor-language PSI runtime |
| Language identity and provider selection | editor-language language catalog |
| Persistent file properties | ZeroStudio property store |
| Navigation request dispatch | host navigation adapter |
| Parser diagnostics | ZeroStudio diagnostic sink |
| UI and editor drawing | editor-presentation / app |
| LSP protocol and transport | editor-lsp |

## 4. File identity and storage

A file identity is an opaque stable identifier, not a `java.io.File`. A file access object can expose either a local NIO capability or a SAF/content-provider capability. The PSI layer may ask for names, parent/child enumeration, metadata, and stable identity; it must not assume every file has a local filesystem path.

## 5. Document binding

A document binding owns:
- stable document ID;
- immutable snapshot acquisition;
- monotonically increasing document version;
- edit submission through a transaction adapter;
- lifecycle subscription.

The PSI layer stores only source version, language view identity, node ranges, and structural metadata. A parse result is publishable only if the binding still reports the exact version captured by the parse request.

## 6. Multi-language provider

One physical file can have multiple language roots. The provider holds one document/file snapshot identity and a deterministic ordered set of roots. Root creation is lazy. `findElementAt` and `findReferenceAt` must resolve against a single version. Provider copies must use a detached immutable snapshot and must not emit physical-file events.

## 7. Extension model

All extension points are ZeroStudio registries:
- deterministic registration order;
- immutable snapshots for readers;
- typed registration handles;
- explicit unregister/dispose;
- project-scoped and global scope;
- no reflection-based plugin XML loading;
- no mutable extension list exposure.

Language substitution uses an ordered registry. A substitution change schedules a version-tagged reparse; the previous PSI remains readable until an atomic replacement is ready. Stale results are discarded.

## 8. Editing and manipulator model

Manipulators validate ranges against the element's current source range and captured version. They submit a document edit request and return the corresponding new-generation element only after the transaction is accepted. A failed or stale transaction produces an explicit operation failure. Manipulators never mutate AST text buffers directly.

## 9. Resolution and scope

Resolve results are immutable values. Search scopes are predicates over stable file identities and project context, not direct dependencies on IntelliJ project indexes. A scope must expose deterministic containment and composition; actual enumeration is delegated to a ZeroStudio file/index query source.

## 10. Persistent properties

A property key has a stable schema identifier and codec/version. Storage keys are `(fileIdentity, propertyKeyId, schemaVersion)`. Updates are atomic and return whether the persisted value changed. Null file identity never triggers storage access.

## 11. Threading, cancellation, and memory

- Parsing and reparse work runs on injected background dispatchers/executors.
- Event callbacks are dispatched through explicit host-provided executors.
- Cancellation is never converted into a normal parse failure.
- No blocking waits on the UI thread.
- Snapshot leases and provider registrations are released deterministically.
- PSI roots and page/range caches are bounded; large documents use lazy range materialization.
- Old parse generations cannot overwrite newer document versions.

## 12. Prohibited dependency checks

Production code must not import or call:
- IntelliJ application/project/component/service/extension APIs;
- IntelliJ VFS, PSI impl, AST impl, read/write actions, modality, message bus;
- IntelliJ navigation support or Swing UI classes;
- IntelliJ XMLB/plugin descriptor runtime;
- IntelliJ test framework.

The package name `com.intellij.psi` is a compatibility namespace only. The implementation must be repository-owned and compile with the Android library's declared dependencies alone.
