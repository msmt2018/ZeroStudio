# Editor Flow Streams and Backpressure

Status: partially implemented. The bounded ordered delta stream now reserves consumers before collection attachment and records an explicit gap if the stream head advances during that handoff. Other stream families and concrete consumer adapters remain production work. No Editor test source or test plan is introduced in this phase.

## Stream families

| Family | Semantics | Strategy | Loss |
|---|---|---|---|
| Committed document changes | ordered atomic deltas | per-document bounded ordered stream; suspend/reject + recovery | Never silently |
| Transaction outcomes | ordered operation facts | correlated ordered stream | Preserve committed outcome |
| Journal replay | cursor-addressable history | bounded pages | Explicit cursor expiry |
| Cursor/selection/composition | latest instance state | StateFlow / immutable state | Intermediate values may conflate |
| Viewport/scroll/visible range | latest instance state | StateFlow / conflate | Intermediate values may conflate |
| Layout/render invalidation | latest desired generation | coalesced invalidation + revision gate | Superseded invalidations may coalesce |
| Render result | generation-specific | bounded result stream + cancellation | Stale generation rejected |
| Lexer/parser/highlight | latest versioned computation | cancellable request flow | Stale result rejected |
| Completion/hover/search | replaceable query | flatMapLatest + request cancellation | Older query may cancel |
| Save/replace/format/undo | state-changing operation | operation-owned Job | Never blindly latest-cancel |
| Progress/diagnostics | current snapshot | StateFlow / bounded batches | Intermediate progress may coalesce |

## Backpressure contract

Core SharedFlow partitions share one bounded buffer among their collectors; they are not private queues per consumer. The Editor delta processor must therefore own its producer admission and consumer consistency semantics. Choose one architecture explicitly: one sequencer/dispatcher with consumer cursors and resync; journal-backed cursor consumers; or hybrid hot stream plus journal recovery. All choices must be bounded.

- SUSPEND: only after commit and outside the document mutation lock.
- REJECT: explicit admission failure at non-suspending callback boundaries; mark consumer behind and recover. The document commit remains committed.
- RESYNC: recovery protocol after a known gap or expired cursor; not a Flow overflow constant.
- CONFLATE: latest-state streams only.
- DROP_OLDEST / DROP_LATEST: prohibited for committed deltas and terminal operation results. Lossy telemetry must account for drops.

Never use Channel.UNLIMITED or one unbounded queue per subscriber.

## Scheduling and cancellation

Do not force dispatcher switches in generic APIs. Document commits run on the document owner context; snapshot/file IO on IO owner; parser/index/layout on their service executors; Android rendering only at the UI boundary. Avoid double dispatch and unbounded reads/parse work in publisher callbacks.

Every processor/stream is owned by a Document or EditorInstance scope under Runtime. Instance close cancels local render/query/state collectors. Document close stops new admission, waits for in-flight publishers/operations, closes payload leases and journal according to policy, then releases Core scope metadata. A managed collector must not join itself during teardown.

## Revision gates and memory budgets

Every async result carries document identity, stream generation, consumed revision and request generation. Stale parser/highlight/LSP/search/render results are rejected before state mutation.

No full-document payload in ordinary events. Buffer budgets include event count and estimated payload bytes. Journal retention has byte/entry/checkpoint budgets. Render work is bounded to visible range and overscan. Diagnostics never capture document text.

Ordering is per document stream generation; no global total order across documents is promised. Core EventSequence is not DocumentSequence or DocumentRevision. Performance gains require later measured baselines; this specification is not benchmark evidence.


## Consumer registration and attachment race fencing — 2026-12-15

A consumer registration is now reserved in the stream registry before its Flow collector starts. This closes the handoff window between reading the current stream cursor and the collector's `onSubscription` callback:

- `registerConsumer` atomically inserts a pending registration under the stream state lock.
- `DocumentStreamState.pendingSubscriberCount` distinguishes reserved registrations from attached collectors; `activeSubscriberCount` counts attached collectors only.
- If a producer commits while a registration is pending, the stream advances its authoritative head, marks `requiresSnapshotForAllConsumers`, and returns `ConsumersRequireSnapshot` rather than emitting into a SharedFlow with no attached collector.
- Attachment accepts a now-stale reserved cursor only when the stream has explicitly recorded that recovery is required. The state signal then drives Journal replay or snapshot recovery; the missed delta is never silently treated as delivered.
- A pending registration can be explicitly unregistered if its collector is cancelled before it starts. Attached registrations detach through Flow completion.
- DRAIN waits for both attached and pending registrations to leave.

The consumer Runtime owns this reservation cleanup through `EditorDocumentConsumerSession.closeAndJoin()`. No Editor test source or test plan was added; exact-head compilation remains unverified.
