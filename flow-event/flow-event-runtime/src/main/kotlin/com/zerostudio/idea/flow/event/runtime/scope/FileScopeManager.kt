package com.zerostudio.idea.flow.event.runtime.scope

import com.zerostudio.idea.flow.event.core.scope.EventScopeType
import com.zerostudio.idea.flow.event.runtime.domain.EventDomain

/** Owns file scopes without treating file identity as a document identity. */
public class FileScopeManager(parent: EventDomain) :
  ScopeLifecycleManager(parent, EventScopeType.FILE)
