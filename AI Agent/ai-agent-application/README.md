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
