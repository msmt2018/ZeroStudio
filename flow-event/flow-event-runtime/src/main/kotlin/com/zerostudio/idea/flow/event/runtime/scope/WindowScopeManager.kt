package com.zerostudio.idea.flow.event.runtime.scope

import com.zerostudio.idea.flow.event.core.scope.EventScopeType
import com.zerostudio.idea.flow.event.runtime.domain.EventDomain

/** Owns independent window scopes beneath the application domain. */
public class WindowScopeManager(parent: EventDomain) :
  ScopeLifecycleManager(parent, EventScopeType.WINDOW)
