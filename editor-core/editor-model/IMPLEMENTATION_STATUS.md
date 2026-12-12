# editor-model implementation status

> Branch: `feat/editor-model-p1-revision-state-dirty-tracker`
> State: no production runtime source added in this increment.

The comprehensive source map assigns document identity/version, transaction coordination, dirty/savepoint tracking and Piece Tree coordinate bridging to `:editor-core:document-model`.

The initial revision/savepoint files were moved into that planned owner module before integration work continued. `:editor-core:editor-model` remains the runtime owner for editor-session state, cursor/selection state, pane state and presenter-independent configuration. No demo/example source or duplicate document model is added here.

BUILD / UNIT_TEST status for the document-model increment is tracked in `editor-core/document-model/IMPLEMENTATION_STATUS.md`.
