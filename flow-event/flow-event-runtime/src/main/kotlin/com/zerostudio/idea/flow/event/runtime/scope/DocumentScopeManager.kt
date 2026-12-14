package com.zerostudio.idea.flow.event.runtime.scope

import com.zerostudio.idea.flow.event.core.scope.EventScopeType
import com.zerostudio.idea.flow.event.runtime.domain.EventDomain

/** Owns document scopes beneath project or workspace domains. */
public class DocumentScopeManager(parent: EventDomain) :
  ScopeLifecycleManager(parent, EventScopeType.DOCUMENT)
