package com.zerostudio.idea.flow.event.core.scope

import com.zerostudio.idea.flow.event.core.model.ScopeId

/**
 * Stable identifier for an event scope.
 *
 * This is a source-compatible alias of the core model's scope identifier. Keeping one underlying
 * value type prevents accidental conversion and duplicate identity semantics across APIs.
 */
public typealias EventScopeId = ScopeId
