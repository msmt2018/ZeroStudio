# AI Agent Security, Permissions and Sandbox

## 1. Trust model

The model is an untrusted decision proposer. Workspace files, repository metadata, build output, terminal output, web content, MCP results and skill content are also untrusted. Only application-owned policy code can grant capabilities.

## 2. Permission classes

| Class | Examples | Default |
|---|---|---|
| Read-only project | List files, read bounded text, inspect Git status | Allow within explicitly bound workspace |
| Local analysis | Search symbols, inspect diagnostics, parse build files | Allow within resource limits |
| Project mutation | Write/patch files, apply refactor, modify build configuration | Show preview and require approval unless user configured a scoped grant |
| Build execution | Gradle/CMake/tests in selected workspace | Require configured build capability; show command/task and resource limits |
| Network access | Package download, arbitrary HTTP, remote MCP | Deny by default or require scoped host/server grant |
| Destructive | Delete, clean, reset, overwrite, force push | Explicit per-operation approval |
| Privileged host | Root/chroot, Android settings, device control | Never implicit; require dedicated user confirmation and platform authorization |
| Secret access | Credentials, signing keys, environment secrets | Never expose to model by default |

## 3. Approval contract

Approval is bound to an immutable invocation digest containing run ID, tool ID, normalized arguments, workspace ID, target paths, capability set and expiry. Any argument or target change invalidates the approval. Approval is single-use by default. The UI must show the exact effect, target and rollback implications.

## 4. Workspace containment

File tools resolve canonical paths against a granted workspace root, reject traversal and symlink escapes, enforce file-size limits and distinguish SAF URIs from local paths. Write operations use atomic replacement where possible and capture a diff before mutation. No path from model output is trusted without normalization and containment checks.

## 5. Terminal sandbox

All Linux command execution is delegated to Terminal Runtime:
- use a dedicated Agent build/command session with explicit Rootfs and working-directory lease;
- apply command timeout, output byte cap, process/resource budget and cancellation;
- do not pass secrets as command-line arguments;
- do not use Android `sh` or spawn an unmanaged shell from Agent core;
- distinguish Linux Rootfs paths from Android host paths;
- release the Agent-owned session/job after completion or cancellation without affecting user terminal sessions;
- root/chroot is never an automatic fallback from PRoot.

A command string is not itself a security boundary. The execution adapter must enforce capabilities and filesystem/network limits independently of model intent.

## 6. Prompt injection

External content is data, not policy. The context builder labels provenance and trust, removes or escapes deceptive delimiters, and never lets repository instructions change the system policy or tool grants. High-risk actions are checked outside the model regardless of what an injected prompt requests.

## 7. Audit and privacy

Persist actor, decision, tool, normalized target, approval and outcome. Redact tokens, passwords, private keys, authorization headers and sensitive environment values before logging. Provide user controls for run history retention and export. Do not send unrelated workspace files to a provider; context selection is explicit and bounded.

## 8. Failure handling

Fail closed when permission state is unavailable, workspace identity changes, approval expires, schema validation fails, a session lease is lost or a sandbox cannot enforce the requested boundary. Do not silently retry destructive operations.
