# AI Agent Application Composition

This module is the Android application composition boundary for the native Agent runtime. It
assembles the provider-neutral `ChatModelGateway`, permission policy, tool registry, runtime,
and the two durable Room stores without binding the platform to one provider or one feature.

## Ownership

- The host supplies a configured `ChatModelGateway`. Provider credentials stay inside the
  provider/credential implementation.
- The host supplies permission profiles and a durable audit sink. The default permission gate
  fails closed when a profile is missing or audit recording fails.
- Feature modules supply concrete `AgentTool` adapters. The registry validates descriptors and
  enforces unique tool IDs.
- `AgentRuntimeComponent` owns `DefaultAgentRuntime`, `AgentRunStorage`, and
  `AgentRecoveryStorage` for the lifetime of the host component.

## Startup order

1. Build the configured model gateway and permission-profile/audit implementations.
2. Create the component with any tools already available.
3. Register remaining feature tools (workspace, editor, terminal, Gradle, Git, and so on).
4. Call `recoverAfterToolRegistration()` after the complete registry is ready.
5. Keep the component alive for the application/session owner and call `close()` on teardown.

Recovery is intentionally not triggered from `IDEApplication.onCreate()`: that lifecycle point
does not currently own the provider gateway or all feature tool adapters. The host integration
must provide those real bindings before startup recovery is enabled.

## Storage

The run history database stores snapshots and ordered events. The recovery database stores
checkpoints, tool invocation ledger entries, and recovery leases. They are opened once per
component and closed together. Database names can be overridden by the host for tests or
isolated profiles.

## Security and lifecycle

Tool side effects remain behind `AgentPermissionGate`; this module does not bypass approval,
expose provider secrets, or run tools itself. Close is idempotent and releases the runtime before
closing its backing databases. The host must not close the component while runs are expected to
continue.

## Workspace read tools

When the host has an active workspace identity, it can provide
`WorkspaceRootResolver` through `AgentApplicationDependencies.workspaceRootResolver`.
The component then registers three read-only tools before runtime recovery:

- `workspace.list`: bounded directory listing (maximum 100 entries).
- `workspace.read_file`: reads UTF-8 content through the injected `WorkspaceContentReader`; hosts can prioritize an
  unsaved editor buffer, while the default reader uses bounded disk I/O; maximum 256 KiB.
- `workspace.search`: case-insensitive literal search with depth, file-count, per-file byte,
  aggregate byte, and result limits.

All tools require `workspace.read`, validate the exact workspace identity, reject absolute and
escaping paths, canonicalize existing targets, and skip symbolic links. They are read-only and do not mutate project files. Open-document edits are exposed separately
through the transactional Editor tools below. SAF-backed workspace resolution must be supplied by
a provider adapter rather than coercing a document URI into a filesystem path.

## Editor document tools

When the host can resolve open editor documents, it can provide
`EditorDocumentResolver` through `AgentApplicationDependencies.editorDocumentResolver`.
The component registers two tools:

- `editor.read_document`: reads a bounded UTF-8 byte range from an immutable document snapshot
  (64 KiB maximum per call); the snapshot is always closed after the read.
- `editor.apply_edits`: submits at most 32 non-overlapping edits and 64 KiB of replacement
  UTF-8 data through `EditorDocument.apply(EditTransaction)`. The caller must supply the exact
  expected document version. The tool requires `editor.write`, is classified as a local mutation,
  and requires approval. Version conflicts are returned without retrying or overwriting newer
  user edits.

The resolver must enforce exact workspace membership and return only already-open documents.
The tools never open arbitrary paths, directly mutate editor buffers, or save files implicitly.
A successful edit is an in-memory document transaction; persistence remains the editor host's
normal save responsibility.
