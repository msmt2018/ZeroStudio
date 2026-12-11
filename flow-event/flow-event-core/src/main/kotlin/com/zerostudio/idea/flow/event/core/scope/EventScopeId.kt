package com.zerostudio.idea.flow.event.core.scope

import com.zerostudio.idea.flow.event.core.model.ScopeId

/**
 * Scope identifier exposed by the scope API.
 *
 * The alias preserves the single canonical value type used by event metadata while giving
 * scope-oriented APIs a name that matches the core source map.
 */
public typealias EventScopeId = ScopeId
