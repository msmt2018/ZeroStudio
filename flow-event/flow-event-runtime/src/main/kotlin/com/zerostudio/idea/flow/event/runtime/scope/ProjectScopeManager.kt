package com.zerostudio.idea.flow.event.runtime.scope

import com.zerostudio.idea.flow.event.core.scope.EventScopeType
import com.zerostudio.idea.flow.event.runtime.domain.EventDomain

/** Owns project scopes beneath a workspace domain. */
public class ProjectScopeManager(parent: EventDomain) :
  ScopeLifecycleManager(parent, EventScopeType.PROJECT)
