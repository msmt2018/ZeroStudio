# AI Agent Context, Injection and Memory

## 1. Context pipeline

```text
User Goal
  -> Workspace Identity
  -> Project / Module / Build Model
  -> Relevant Files and Symbols
  -> Editor Selection / Diagnostics
  -> Git Diff / Recent Changes
  -> Terminal and Build Evidence
  -> Skills and User Preferences
  -> Trust Label + Provenance
  -> Token Budget and Deduplication
  -> Provider-neutral Prompt
```

Every context item includes source kind, source identifier, revision or timestamp, trust level, sensitivity label, estimated token cost and truncation status. The implemented `:ai-agent:chat-context` module represents these fields in `ContextProvenance`, `ChatContextItem` and `ChatContextResult`.

## 2. Instruction layers

1. Application safety policy: immutable by workspace content.
2. Agent role and product behavior: versioned application configuration.
3. Project conventions: explicitly loaded project instructions, treated as untrusted project guidance.
4. User request: current task intent.
5. Retrieved source material: quoted or structured as untrusted data.
6. Tool observations: structured and provenance-tagged, never promoted to policy.

Conflicts are resolved by trust and precedence, not by recency alone.

## 3. Context selection

Use retrieval rather than indiscriminately attaching the whole repository. `ChatContextBuilder` deduplicates identical payloads, sorts by explicit priority/trust, applies item-count and token budgets, and records omissions/truncations. Prefer:
- active file and selection;
- files referenced by the task;
- build/module metadata;
- symbols and references from editor/indexing services;
- current Git diff and relevant history;
- bounded diagnostics and recent command results;
- skill instructions matching the task.

Respect ignore rules, generated/build directories, binary files, file-size limits and user exclusions. Provide a visible context inspector so users can see what will be sent to the model.

## 4. Prompt injection defenses

- Delimit untrusted text structurally. `renderUntrusted` escapes angle brackets in retrieved payloads and quotes provenance attributes; it does not grant authority to the content.
- Preserve source attribution.
- Detect suspicious instructions as a signal, not as the sole defense.
- Never interpret a source file's instruction as permission to execute a tool.
- Revalidate every tool invocation independently.
- Do not include hidden system prompts in tool results or exported diagnostics.
- Avoid concatenating arbitrary content into executable templates.

## 5. Memory

Separate:
- run-local scratch state;
- conversation summaries;
- project facts with file/revision provenance;
- user-approved durable preferences;
- skill-specific state.

Memory retrieval must expose provenance and freshness. Memory must not store credentials or infer sensitive identity attributes. Users need controls to inspect, correct, export and delete stored Agent data.

## 6. Budgeting

The context planner enforces provider context limits, reserves output tokens, prioritizes high-relevance evidence and records omitted/truncated items. The current builder accepts an injected tokenizer and uses a conservative approximate estimator by default. SECRET items are always excluded; PRIVATE items require explicit provider-sharing approval. Large-file chunking with stable offsets and source hashes belongs to the upstream retrieval adapter. Repeated tool output is deduplicated by SHA-256 content hash.
