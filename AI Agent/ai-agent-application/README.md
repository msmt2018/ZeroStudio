# AI Agent Application Composition

This module is the Android application composition boundary for the native Agent runtime. It
assembles the provider-neutral `ChatModelGateway`, permission policy, tool registry, runtime,
and durable Room stores without binding the platform to one provider or one feature.

## Ownership

- The host supplies a configured `ChatModelGateway`. Provider credentials stay inside the
  provider/credential implementation.
- The host may supply permission profiles and an audit sink. When either is omitted,
  `AgentRuntimeComponent` opens durable Room-backed permission storage.
- Feature modules supply concrete `AgentTool` adapters. The registry validates descriptors and
  enforces unique tool IDs.
- `AgentRuntimeComponent` owns `DefaultAgentRuntime`, `AgentRunStorage`,
  `AgentRecoveryStorage`, and any internally opened permission storage for the lifetime of the
  host component.

## Startup order

1. Build the configured model gateway and permission-profile/audit implementations.
2. Construct host adapters for the active project, editor, terminal, Gradle, Git, and other
   capabilities that are actually available.
3. For the IDE host, call `IdeAgentRuntimeFactory.create(...)`. It adds the project-model
   workspace tools and uses the same `IdeAgentWorkspaceBindings` for editor document resolution.
   Additional feature tools remain supplied through `AgentApplicationDependencies.tools`.
4. Register any remaining feature tools, then call `recoverAfterToolRegistration()` only after
   the complete tool registry is ready.
5. Keep the component alive for the application/session owner and call `close()` on teardown.

Recovery is intentionally not triggered from `IDEApplication.onCreate()`: that lifecycle point
does not necessarily own the configured provider gateway or all feature tool adapters. The host
must provide those bindings before startup recovery is enabled.

## Storage

The run history database stores snapshots and ordered events. The recovery database stores
checkpoints, tool invocation ledger entries, and recovery leases. Permission storage persists
permission profiles and audit records when the host does not inject its own stores. Databases are
opened once per component and closed with that component. Database names can be overridden by
the host for tests or isolated profiles.

## Security and lifecycle

Tool side effects remain behind `AgentPermissionGate`; this module does not bypass approval,
expose provider secrets, or execute tools itself. Close is idempotent and releases the runtime
before closing its backing databases. The host must not close the component while runs are
expected to continue.

## Project/workspace tools

Project and file access must use ZeroStudio's existing `core/projects` model and services. The
IDE adapter is
`core/app/src/main/java/com/zerostudio/idea/ai/agent/ProjectModelWorkspaceAgentTools.kt`,
created by `IdeAgentWorkspaceBindings.workspaceTools()`. It adapts `IProjectManager`,
`IWorkspace`, `ModuleProject`, and `FileManager`; it does not create a parallel workspace
model, filesystem service, directory walker, or independent index.

The currently implemented read-only tools are:

- `workspace.list`: lists root/subproject model entries and module source directories; within a
  module it derives child entries from that module's existing source index. The result is bounded
  to 100 entries.
- `workspace.read_file`: reads an existing Gradle build script or source-indexed file through
  `FileManager.getInputStream`, so an active unsaved editor buffer remains authoritative. The
  maximum content size is 256 KiB.
- `workspace.search`: searches files already exposed by
  `ModuleProject.compileJavaSourceClasses.allSources()`. It does not walk the filesystem or
  build another project index. Limits are applied to file count, per-file bytes, aggregate bytes,
  result count, and preview length.

All three tools require `workspace.read`, validate the exact active workspace identity, resolve
relative paths within the canonical project root, and return bounded structured results. They
are registered by `IdeAgentRuntimeFactory`; hosts must not supply replacement tools with the
same reserved IDs. They are not injected through a `WorkspaceRootResolver` or
`WorkspaceContentReader` API; those are not part of the current application dependency contract.

The current `core/projects` APIs do not expose a general SAF document-tree search contract.
SAF-backed project access must be added through the project model/service boundary before an
Agent adapter can support it; a document URI must not be coerced into a filesystem path.

## Editor document tools

When the host can resolve open editor documents, it can provide
`EditorDocumentResolver` through `AgentApplicationDependencies.editorDocumentResolver`.
The Agent application defines a host-neutral SPI rather than depending on a concrete editor
widget implementation:

- `editor.list_open_documents`: returns at most 100 open-document metadata records
  (workspace-relative ID, display name, version, and last-modified timestamp), requires
  `editor.read`, and does not expose file content.
- `editor.read_document`: reads a bounded UTF-8 byte range from an immutable host snapshot
  (64 KiB maximum per call); the snapshot is always closed after the read.
- `editor.apply_edits`: submits at most 32 non-overlapping byte-range edits and 64 KiB of
  replacement UTF-8 data using an expected document version. It requires `editor.write`, is
  classified as a local mutation, and requires approval.

The host implementation of `AgentEditorDocument.applyEdits` must atomically validate the
expected version and UTF-8 boundaries before committing all edits or none. The resolver must
enforce exact workspace membership and return only already-open documents. The Agent layer
never opens arbitrary paths, directly mutates editor widgets, or saves files implicitly. A
successful edit changes the host's in-memory document; persistence remains the host editor's
normal save responsibility.

The initial IDE host adapter is
`core/app/src/main/java/com/zerostudio/idea/ai/agent/IdeAgentWorkspaceBindings.kt`.
It resolves the active project through `IProjectManager`, reads active editor content from
`FileManager`, and exposes immutable UTF-8 snapshots. It intentionally marks current editor
documents read-only: the legacy Sora host does not yet expose an atomic, version-checked
multi-edit transaction. The `editor.apply_edits` tool therefore rejects edits from this host
adapter rather than mutating a widget or risking partial writes.

For custom composition, pass one `IdeAgentWorkspaceBindings` instance as
`AgentApplicationDependencies.editorDocumentResolver`, and pass its `workspaceTools()` result
through `AgentApplicationDependencies.tools`. The standard IDE path should use
`IdeAgentRuntimeFactory.create(...)` so the workspace and editor adapters share one binding
instance and workspace tool IDs cannot be accidentally registered twice.
