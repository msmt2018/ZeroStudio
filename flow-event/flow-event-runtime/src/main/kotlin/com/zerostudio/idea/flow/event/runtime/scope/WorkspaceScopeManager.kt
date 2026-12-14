package com.zerostudio.idea.flow.event.runtime.scope

import com.zerostudio.idea.flow.event.core.scope.EventScopeType
import com.zerostudio.idea.flow.event.runtime.domain.EventDomain

/** Owns workspace scopes beneath an application or account domain. */
public class WorkspaceScopeManager(parent: EventDomain) :
  ScopeLifecycleManager(parent, EventScopeType.WORKSPACE)
