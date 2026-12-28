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
- `workspace.read_file`: reads UTF-8 content through the IDE `FileManager`, so an open editor
  buffer is preferred over stale disk contents; maximum 256 KiB.
- `workspace.search`: case-insensitive literal search with depth, file-count, per-file byte,
  aggregate byte, and result limits.

All tools require `workspace.read`, validate the exact workspace identity, reject absolute and
escaping paths, canonicalize existing targets, and skip symbolic links. They are read-only:
write/patch operations are not registered because the current project/file APIs do not expose a
verified document transaction contract. SAF-backed workspace resolution must be supplied by a
future provider adapter rather than coercing a document URI into a filesystem path.
