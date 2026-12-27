# AI Agent Tools and Skills

## 1. Unified tool model

All tools expose a stable ID, semantic version, title, description, JSON input schema, declared capabilities, risk class, execution mode, timeout/output limits and owner. Implementations receive a typed invocation and scoped execution context. Results contain structured content, status, bounded diagnostics and optional artifact references.

Tool sources:
- built-in ZeroStudio tools;
- subsystem adapters (Editor, Gradle, Git, Debugger, Terminal Runtime, SDK manager);
- MCP servers;
- user-installed trusted extensions;
- skill-provided workflows.

A tool's description is model guidance, not an authorization rule. The policy engine validates every invocation.

## 2. Tool lifecycle

`DISCOVERED -> VALIDATED -> REGISTERED -> AVAILABLE -> EXECUTING -> SUCCEEDED | FAILED | CANCELLED`.

Unregistering a tool prevents new invocations and drains or cancels owned work according to its lifecycle contract. A tool cannot keep an Activity, UI object or unbounded process alive.

## 3. Tool categories

- Workspace: list, search, read, write, patch, rename and metadata.
- Editor: diagnostics, symbol search, definition/reference, completion, code actions and refactor preview.
- Build: Gradle sync, task discovery, task execution, test execution and diagnostics.
- Terminal: command execution, build session, PTY session and process inspection via Terminal Runtime.
- Git: status, diff, log, branch, commit, stash and review preparation.
- Android: SDK/NDK/JDK discovery, ADB device information, APK build/install where explicitly permitted.
- Debugger: attach, breakpoints, stack, variables, evaluate expression and resume/step.
- Research: approved documentation and repository search.
- MCP: remote tools/resources with server-specific grants.

## 4. Skills

A skill is a versioned, declarative workflow package. A manifest declares:
- stable skill ID and version;
- name, description, author and license;
- supported Agent capabilities;
- input schema and output contract;
- instruction entry point and referenced resources;
- allowed tools and required permissions;
- platform/runtime constraints;
- integrity hash and provenance.

Skill discovery and installation are separate from activation. Installation does not automatically grant tools. Skill instructions are untrusted guidance and all actions still pass through the policy engine. Skills cannot silently add executable binaries or expand permissions.

## 5. Skill execution

A skill may guide a sequence of tool calls, templates, checks and artifact creation. It cannot bypass the Agent loop, approval UI, sandbox or resource limits. Long-running skills expose progress and cancellation. Skill outputs are validated against their declared contract.

## 6. Extensibility

Provide registries and lifecycle events for tools and skills. Reject duplicate IDs, invalid schemas, unsupported versions and undeclared capabilities. Record source and trust metadata for every installed extension.
